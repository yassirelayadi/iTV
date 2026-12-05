package fr.poptv.player.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import okhttp3.Request
import java.io.File

/** Au-delà de ce nombre de catégories affichées, on télécharge tout d'un bloc. */
private const val PER_CATEGORY_LIMIT = 30

@OptIn(ExperimentalSerializationApi::class)
class Repository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val cacheFile: File get() = File(context.cacheDir, "playlist.json")

    suspend fun fetch(creds: Credentials): Playlist = withContext(Dispatchers.IO) {
        if (creds.type == "m3u") fetchM3u(creds.m3uUrl) else XtreamClient.fetch(creds)
    }

    private fun fetchM3u(rawUrl: String): Playlist {
        var url = rawUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://$url"
        val request = Request.Builder().url(url).header("User-Agent", UA).header("Accept", "*/*").build()
        return Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Le serveur a répondu HTTP ${response.code}")
            val source = response.body?.source() ?: error("Réponse vide du serveur")
            val playlist = source.inputStream().bufferedReader().use { reader ->
                M3uParser.parse(reader.lineSequence())
            }
            if (playlist.channels.isEmpty()) error("Aucune chaîne trouvée dans la playlist")
            playlist
        }
    }

    /** Lit un cache en flux ; un cache illisible (ou trop gros) est supprimé. */
    private fun <T> readCache(file: File, read: (java.io.InputStream) -> T): T? {
        if (!file.exists()) return null
        return try {
            file.inputStream().buffered().use(read)
        } catch (e: Throwable) {
            file.delete()
            null
        }
    }

    /** Écrit en flux dans un fichier temporaire, puis le renomme : jamais de cache à moitié écrit. */
    private fun writeCache(file: File, write: (java.io.OutputStream) -> Unit) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        try {
            tmp.outputStream().buffered().use(write)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (e: Throwable) {
            tmp.delete()
        }
    }

    suspend fun loadCached(): Playlist? = withContext(Dispatchers.IO) {
        readCache(cacheFile) { json.decodeFromStream(Playlist.serializer(), it) }
    }

    suspend fun saveCache(playlist: Playlist) = withContext(Dispatchers.IO) {
        writeCache(cacheFile) { json.encodeToStream(Playlist.serializer(), playlist, it) }
    }

    // ---- Films et séries ----

    private fun mediaFile(section: Section): File =
        File(context.cacheDir, if (section == Section.MOVIES) "movies.json" else "series.json")

    /**
     * Télécharge un catalogue dans la base (CatalogDb) en ignorant les catégories masquées, puis
     * renvoie ses catégories et ses effectifs. Peu de catégories affichées : une requête par
     * catégorie (4 en parallèle) ; sinon un seul téléchargement dont on écarte les catégories
     * masquées au fil de la lecture. Les titres sont écrits au fil de l'eau, jamais gardés en entier.
     */
    suspend fun fetchMedia(creds: Credentials, section: Section, hidden: Set<String>): VodCatalog =
        withContext(Dispatchers.IO) {
            val movies = section == Section.MOVIES
            val categories = if (movies) XtreamClient.movieCategories(creds) else XtreamClient.seriesCategories(creds)
            val visible = categories.filter { it.id !in hidden }
            // Certains serveurs coupent la connexion (« connection reset ») sur le gros téléchargement
            // d'un seul bloc : on retente alors catégorie par catégorie, en douceur.
            var failure: Throwable? = null
            val started = System.currentTimeMillis()
            XtreamClient.multiCategory.set(0)
            val modes = listOf(0, 2, 1) // 0 = un seul bloc, sinon nombre de requêtes en parallèle par catégorie
            for ((attempt, mode) in modes.withIndex()) {
                val gen = CatalogDb.beginLoad(section)
                val writer = CatalogDb.writer(section, gen)
                try {
                    fun load(categoryId: String?, skip: Set<String>) {
                        if (movies) XtreamClient.fetchMovies(creds, categoryId, skip, writer::add)
                        else XtreamClient.fetchSeries(creds, categoryId, skip, writer::add)
                    }
                    val perCategory = mode > 0 || (hidden.isNotEmpty() && visible.size <= PER_CATEGORY_LIMIT)
                    if (!perCategory) {
                        load(null, hidden)
                    } else {
                        val gate = Semaphore(if (mode > 0) mode else 4)
                        coroutineScope {
                            visible.map { category ->
                                async { gate.withPermit { load(category.id, emptySet()) } }
                            }.awaitAll()
                        }
                    }
                    writer.close()
                    CatalogDb.commit(section, gen, categories, categories.map { it.id }.filter { it in hidden })
                    RemoteLog.log(
                        "catalog", "catalog_loaded",
                        "section" to section.name, "mode" to mode, "attempt" to attempt,
                        "categories" to categories.size, "hidden" to hidden.size, "visible" to visible.size,
                        "received" to writer.received.get(), "duplicates" to writer.duplicates.get(),
                        "multi_category" to XtreamClient.multiCategory.get(),
                        "stored" to CatalogDb.meta(section).counts.values.sum(), "ms" to (System.currentTimeMillis() - started),
                    )
                    RemoteLog.flushSoon()
                    failure = null
                    break
                } catch (e: Throwable) {
                    runCatching { writer.close() }
                    CatalogDb.abort(section, gen)
                    RemoteLog.log(
                        "catalog", "catalog_error",
                        "section" to section.name, "mode" to mode, "attempt" to attempt,
                        "received" to writer.received.get(), "type" to e.javaClass.simpleName, "msg" to e.message,
                    )
                    RemoteLog.flushSoon()
                    if (e is kotlinx.coroutines.CancellationException || e !is java.io.IOException || attempt == modes.lastIndex) throw e
                    failure = e
                    kotlinx.coroutines.delay(1_500)
                }
            }
            failure?.let { throw it }
            CatalogDb.meta(section)
        }

    fun clearCache() {
        cacheFile.delete()
        mediaFile(Section.MOVIES).delete()
        mediaFile(Section.SERIES).delete()
        CatalogDb.clear()
    }

    suspend fun vodInfo(creds: Credentials, id: String): DetailInfo = withContext(Dispatchers.IO) {
        XtreamClient.vodInfo(creds, id)
    }

    suspend fun seriesInfo(creds: Credentials, id: String): Pair<DetailInfo, List<Season>> =
        withContext(Dispatchers.IO) { XtreamClient.seriesInfo(creds, id) }

    suspend fun account(creds: Credentials): AccountInfo = withContext(Dispatchers.IO) {
        XtreamClient.accountInfo(creds)
    }

    suspend fun epg(creds: Credentials, channelId: String): List<Program> = withContext(Dispatchers.IO) {
        XtreamClient.shortEpg(creds, channelId)
    }
}
