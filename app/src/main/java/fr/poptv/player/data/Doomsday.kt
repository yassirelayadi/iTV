package fr.poptv.player.data

/**
 * « Compte à rebours : Avengers Doomsday » : les 15 titres que Disney+ recommande de voir avant le film
 * (sortie en salles le 18 décembre 2026), dans l'ordre de visionnage conseillé.
 * Ils sont signalés par un halo vert jusqu'à fin janvier 2027, puis tout disparaît.
 */
object Doomsday {
    /** Fin de l'opération : 1er février 2027 (heure de Paris). */
    private const val END_MS = 1_801_436_400_000L

    fun active(now: Long = System.currentTimeMillis()) = now < END_MS

    private class Entry(val order: Int, val year: Int, val series: Boolean, vararg val names: String)

    // Noms normalisés (TmdbMatcher.norm) : titre français et titre original.
    private val entries = listOf(
        Entry(1, 2000, false, "x men"),
        Entry(2, 2003, false, "x2", "x men 2", "x2 x men united"),
        Entry(3, 2011, false, "captain america first avenger", "captain america the first avenger"),
        Entry(4, 2012, false, "avengers", "the avengers", "marvel s the avengers"),
        Entry(5, 2018, false, "avengers infinity war"),
        Entry(6, 2019, false, "avengers endgame"),
        Entry(7, 2021, true, "loki"),
        Entry(8, 2021, false, "shang chi et la legende des dix anneaux", "shang chi and the legend of the ten rings", "shang chi"),
        Entry(9, 2021, false, "spider man no way home"),
        Entry(10, 2022, false, "black panther wakanda forever"),
        Entry(11, 2025, false, "captain america brave new world"),
        Entry(12, 2024, false, "deadpool wolverine", "deadpool et wolverine", "deadpool and wolverine"),
        Entry(13, 2022, false, "doctor strange in the multiverse of madness", "doctor strange 2"),
        Entry(14, 2025, false, "thunderbolts", "thunderbolts nouveaux avengers"),
        Entry(
            15, 2025, false,
            "les 4 fantastiques premiers pas", "les quatre fantastiques premiers pas",
            "the fantastic four first steps", "fantastic four first steps",
        ),
    )

    private val byNorm: Map<String, Entry> = entries.flatMap { e -> e.names.map { it to e } }.toMap()
    private val yearRegex = Regex("""\b(19|20)\d{2}\b""")

    /** Rang dans l'ordre de visionnage (1 à 15) si ce titre fait partie de la sélection, sinon null. */
    fun rank(rawName: String, year: String? = null, series: Boolean? = null): Int? {
        if (!active()) return null
        val e = byNorm[TmdbMatcher.norm(rawName)] ?: return null
        if (series != null && series != e.series) return null
        // Même nom mais autre année (ex. « Avengers » de 1998) : écarté.
        val y = year?.take(4)?.toIntOrNull() ?: yearRegex.find(rawName)?.value?.toIntOrNull()
        if (y != null && kotlin.math.abs(y - e.year) > 1) return null
        return e.order
    }

    /** Titres de la sélection présents dans le catalogue, un par titre, dans l'ordre de visionnage. */
    fun inCatalog(section: Section): List<VodItem> {
        if (!active()) return emptyList()
        val series = section == Section.SERIES
        val found = CatalogDb.byNorms(section, byNorm.keys)
        return found.values.flatten()
            .mapNotNull { item -> rank(item.name, item.year, series)?.let { it to item } }
            .groupBy({ it.first }, { it.second })
            .toSortedMap()
            .map { (_, versions) -> versions.first() }
    }
}
