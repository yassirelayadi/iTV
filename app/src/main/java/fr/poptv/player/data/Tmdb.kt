package fr.poptv.player.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.text.Normalizer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Un titre renvoyé par TMDB (tendances, à l'affiche). */
@Serializable
data class TmdbTitle(
    val title: String,
    val originalTitle: String,
    val year: String?,
    val backdrop: String?,
    val overview: String?,
    val rating: Double?,
)

@Serializable
class TmdbTrends(
    val moviesWeek: List<TmdbTitle>,
    val moviesNow: List<TmdbTitle>,
    val seriesWeek: List<TmdbTitle>,
    val fetchedAt: Long,
)

/** Un titre de TMDB retrouvé dans le catalogue du fournisseur. */
@Serializable
data class TmdbPick(val item: VodItem, val backdrop: String?, val overview: String?)

@Serializable
data class TmdbPicks(
    val topMovies: List<TmdbPick> = emptyList(),
    val topSeries: List<TmdbPick> = emptyList(),
    /** Films « à l'affiche » avec une grande image, pour le bandeau. */
    val featured: List<TmdbPick> = emptyList(),
    /** Séries tendance avec une grande image, pour le bandeau de l'écran Séries. */
    val featuredSeries: List<TmdbPick> = emptyList(),
)

/**
 * Client TMDB (https uniquement). La clé est envoyée dans l'en-tête Authorization (jeton « eyJ… »)
 * ou en paramètre api_key (clé courte) ; elle n'est jamais écrite dans les journaux ni dans les messages d'erreur.
 */
object TmdbClient {
    private const val BASE = "https://api.themoviedb.org/3/"
    const val IMAGE_BASE = "https://image.tmdb.org/t/p/w1280"
    private val json = Json { ignoreUnknownKeys = true }

    private fun get(key: String, path: String, params: Map<String, String>): JsonArray {
        val url = (BASE + path).toHttpUrl().newBuilder()
            .apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }
            .apply { if (!key.startsWith("eyJ")) addQueryParameter("api_key", key) }
            .build()
        val request = Request.Builder().url(url)
            .header("Accept", "application/json")
            .apply { if (key.startsWith("eyJ")) header("Authorization", "Bearer $key") }
            .build()
        return Http.client.newCall(request).execute().use { response ->
            when {
                response.code == 401 -> error("Clé TMDB refusée. Vérifie qu'elle est correcte.")
                !response.isSuccessful -> error("TMDB est indisponible pour le moment.")
            }
            val body = response.body?.string() ?: error("Réponse vide de TMDB")
            val root = json.parseToJsonElement(body) as? JsonObject ?: error("Réponse TMDB illisible")
            root["results"] as? JsonArray ?: JsonArray(emptyList())
        }
    }

    private fun titles(array: JsonArray, tv: Boolean): List<TmdbTitle> = array.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val title = o.text(if (tv) "name" else "title") ?: return@mapNotNull null
        TmdbTitle(
            title = title,
            originalTitle = o.text(if (tv) "original_name" else "original_title") ?: title,
            year = o.text(if (tv) "first_air_date" else "release_date")?.take(4),
            backdrop = o.text("backdrop_path"),
            overview = o.text("overview"),
            rating = o.str("vote_average")?.toDoubleOrNull()?.takeIf { it > 0 },
        )
    }

    /** Plusieurs pages d'une même liste : TMDB n'en donne que 20 par page, et le catalogue n'en contient qu'une partie. */
    private fun pages(key: String, path: String, params: Map<String, String>, tv: Boolean, from: Int, to: Int): List<TmdbTitle> =
        (from..to).flatMap { page ->
            runCatching { titles(get(key, path, params + ("page" to page.toString())), tv) }.getOrDefault(emptyList())
        }

    /** Identifiant TMDB d'un titre du catalogue (recherche par titre et année), ou null. */
    fun findId(key: String, title: String, year: String?, tv: Boolean): Int? {
        val params = buildMap {
            put("query", title)
            put("language", "fr-FR")
            if (year != null) put(if (tv) "first_air_date_year" else "year", year)
        }
        val first = get(key, if (tv) "search/tv" else "search/movie", params).firstOrNull() as? JsonObject
        return first?.str("id")?.toIntOrNull()
    }

    /** Titres que TMDB recommande à partir d'un titre (« si vous avez aimé… »). */
    fun recommendations(key: String, id: Int, tv: Boolean): List<TmdbTitle> =
        titles(get(key, "${if (tv) "tv" else "movie"}/$id/recommendations", mapOf("language" to "fr-FR")), tv)

    fun trends(key: String): TmdbTrends {
        val lang = mapOf("language" to "fr-FR")
        // La première requête valide la clé : si elle échoue, l'erreur remonte telle quelle.
        val firstMovies = titles(get(key, "trending/movie/week", lang), tv = false)
        val firstSeries = titles(get(key, "trending/tv/week", lang), tv = true)
        val moviesWeek = (firstMovies + pages(key, "trending/movie/week", lang, false, 2, 3) +
            pages(key, "movie/popular", lang, false, 1, 2)).distinctBy { it.title + it.year }
        val seriesWeek = (firstSeries + pages(key, "trending/tv/week", lang, true, 2, 3) +
            pages(key, "tv/popular", lang, true, 1, 3)).distinctBy { it.title + it.year }
        return TmdbTrends(
            moviesWeek = moviesWeek,
            moviesNow = titles(get(key, "movie/now_playing", lang + ("region" to "FR")), tv = false),
            seriesWeek = seriesWeek,
            fetchedAt = System.currentTimeMillis(),
        )
    }
}

/** Rapproche les titres TMDB des films et séries du catalogue (par titre normalisé et année). */
object TmdbMatcher {
    private val tagRegex = Regex("""\[[^\]]*\]|\{[^\}]*\}""")
    private val yearRegex = Regex("""\(?\b((?:19|20)\d{2})\b\)?""")
    // Préfixes des fournisseurs IPTV : « FR -4KL Titre », « |EN| Titre », « [FR] Titre », « 4K-FR Titre »…
    // Seuls des codes connus (langue, qualité) sont retirés, pour ne pas abîmer un vrai titre (« Ali-Baba »).
    private const val CODES = "FR|EN|VF|VFF|VFQ|VO|VOST|VOSTFR|AR|ES|DE|UK|US|TR|PT|NL|BE|QC|MULTI|4K[A-Z]*|UHD|FHD|HD|SD|HDR"
    private val bracketPrefix = Regex("""^\s*[|\[(]\s*(?:$CODES|IT)\s*[|\])]\s*[:\-–]?\s*""", RegexOption.IGNORE_CASE)
    private val dashPrefix = Regex("""^\s*(?:$CODES)\s*[|:\-–]\s*""", RegexOption.IGNORE_CASE)
    private val leadCode = Regex("""^\s*(?:$CODES)\s+(?=\S)""", RegexOption.IGNORE_CASE)
    private val marksRegex = Regex("\\p{M}+")
    private val nonAlnumRegex = Regex("[^a-z0-9]+")
    private val qualityRegex = Regex("""\b(multi|vf|vff|vo|vost|vostfr|truefrench|french|4k[a-z]*|uhd|fhd|hd|sd|hdr|bluray|webrip|web-dl|x264|x265|hevc)\b""")

    /** Retire jusqu'à 3 préfixes enchaînés (« FR -4KL ») ; après un premier, un code seul suivi d'un espace part aussi. */
    private fun stripPrefixes(raw: String): String {
        var s = raw
        var stripped = false
        repeat(3) {
            var n = bracketPrefix.replaceFirst(s, "")
            n = dashPrefix.replaceFirst(n, "")
            if (stripped) n = leadCode.replaceFirst(n, "")
            if (n == s) return s
            s = n
            stripped = true
        }
        return s
    }

    /** Version de [norm] : à augmenter quand la normalisation change (la base recalcule alors ses titres). */
    const val NORM_VERSION = 2L

    fun norm(raw: String): String {
        // Les regex ne passent que si le titre contient de quoi les déclencher (100 000 titres à traiter).
        var s = raw
        if (s.indexOf('[') >= 0 || s.indexOf('{') >= 0) s = s.replace(tagRegex, " ")
        s = stripPrefixes(s)
        if (s.any { it.isDigit() }) s = yearRegex.replace(s, " ")
        s = if (s.all { it.code < 128 }) s.lowercase()
        else Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marksRegex, "")
        s = qualityRegex.replace(s, " ")
        s = s.replace(nonAlnumRegex, " ").trim()
        return s
    }

    private fun yearOf(raw: String, fallback: String?): String? =
        fallback?.takeIf { it.length == 4 } ?: yearRegex.find(raw)?.groupValues?.get(1)

    // Index du catalogue gardé tant que le catalogue ne change pas (2 entrées : films et séries) :
    // le Top 10 et « Pour vous » ne le reconstruisent pas à chaque fois.
    private val indexCache = ArrayList<Pair<List<VodItem>, Map<String, List<VodItem>>>>()

    @Synchronized
    fun indexCached(items: List<VodItem>): Map<String, List<VodItem>> {
        indexCache.firstOrNull { it.first === items }?.let { return it.second }
        val built = index(items)
        indexCache.add(items to built)
        while (indexCache.size > 2) indexCache.removeAt(0)
        return built
    }

    @Synchronized
    fun clearCache() = indexCache.clear()

    fun index(items: List<VodItem>): Map<String, List<VodItem>> {
        val map = HashMap<String, MutableList<VodItem>>(items.size * 2)
        for (item in items) {
            val k = norm(item.name)
            if (k.isNotEmpty()) map.getOrPut(k) { ArrayList(1) }.add(item)
        }
        return map
    }

    /** Noms normalisés à chercher dans le catalogue pour un titre TMDB. */
    fun normsOf(t: TmdbTitle): List<String> =
        listOf(t.title, t.originalTitle).map { norm(it) }.filter { it.isNotEmpty() }.distinct()

    /** Retrouve les titres TMDB dans la base du catalogue : une seule requête pour tous les noms. */
    fun lookupIn(section: Section, titles: Collection<TmdbTitle>, hidden: Set<String>): (String) -> List<VodItem>? {
        val found = CatalogDb.byNorms(section, titles.flatMap { normsOf(it) })
        return { key -> found[key]?.filter { it.categoryId !in hidden }?.takeIf { it.isNotEmpty() } }
    }

    fun find(index: Map<String, List<VodItem>>, t: TmdbTitle): VodItem? = find(index::get, t)

    fun find(index: (String) -> List<VodItem>?, t: TmdbTitle): VodItem? {
        val candidates = normsOf(t)
        for (c in candidates) {
            val found = index(c) ?: continue
            val withYear = t.year?.toIntOrNull()?.let { y ->
                found.firstOrNull { f -> yearOf(f.name, f.year)?.toIntOrNull()?.let { kotlin.math.abs(it - y) <= 1 } == true }
            }
            return withYear ?: found.firstOrNull { it.poster != null } ?: found.first()
        }
        return null
    }

    private fun picks(list: List<TmdbTitle>, index: (String) -> List<VodItem>?, limit: Int): List<TmdbPick> {
        val used = HashSet<String>()
        val out = ArrayList<TmdbPick>()
        for (t in list) {
            val item = find(index, t) ?: continue
            if (!used.add(item.id)) continue
            out.add(TmdbPick(item, t.backdrop?.let { TmdbClient.IMAGE_BASE + it }, t.overview))
            if (out.size >= limit) break
        }
        return out
    }

    fun match(trends: TmdbTrends, movies: List<VodItem>, series: List<VodItem>): TmdbPicks =
        match(trends, indexCached(movies)::get, indexCached(series)::get)

    fun match(trends: TmdbTrends, movieIndex: (String) -> List<VodItem>?, seriesIndex: (String) -> List<VodItem>?): TmdbPicks {
        val featured = picks(trends.moviesNow + trends.moviesWeek, movieIndex, 12)
            .filter { it.backdrop != null }
            .take(5)
        return TmdbPicks(
            topMovies = picks(trends.moviesWeek, movieIndex, 10),
            topSeries = picks(trends.seriesWeek, seriesIndex, 10),
            featured = featured,
            featuredSeries = picks(trends.seriesWeek, seriesIndex, 12).filter { it.backdrop != null }.take(5),
        )
    }
}
