package fr.poptv.player.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import fr.poptv.player.data.TmdbPick
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Row
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.shape.RoundedCornerShape
import java.util.Locale
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import fr.poptv.player.CAT_ALL
import fr.poptv.player.UiState
import fr.poptv.player.data.CatalogDb
import fr.poptv.player.data.Category
import fr.poptv.player.data.ResumeEntry
import fr.poptv.player.data.Section
import fr.poptv.player.data.VodCatalog
import fr.poptv.player.data.VodItem
import androidx.compose.foundation.lazy.LazyListState

private const val SHELF_LIMIT = 30

private const val SHELF_RECENT = "__recent"
private const val SHELF_TOP = "__top"
private const val SHELF_FAV = "__fav"
private const val SHELF_DOOM = "__doomsday"
private const val SHELF_DOOM_SERIES = "__doomsday_series"
private const val SHELF_FORYOU = "__foryou"

/** Ma liste : clés enregistrées (« m:id » / « s:id »), préfixe de la section affichée, et bascule. */
private class VodFavs(val keys: Set<String>, val prefix: String, val toggle: (String) -> Unit)

private val LocalVodFavs = androidx.compose.runtime.compositionLocalOf { VodFavs(emptySet(), "m:") { } }

private data class VodShelf(val id: String, val title: String, val items: List<VodItem>)

/** Contenu du bandeau du haut : l'élément sélectionné (titre, infos, résumé). */
private data class HeroInfo(
    val title: String,
    val meta: String,
    val plot: String?,
    val poster: String?,
    /** Ligne au-dessus du titre (catégorie, « À L'AFFICHE », « REPRENDRE »). */
    val tag: String? = null,
    val item: VodItem? = null,
    val resume: ResumeEntry? = null,
)

private var moviesShelves: Pair<VodCatalog, List<VodShelf>>? = null
private var seriesShelves: Pair<VodCatalog, List<VodShelf>>? = null

/**
 * Les rangées sont lues dans la base (CatalogDb) une seule fois par catalogue et gardées en mémoire :
 * en revenant d'une fiche, l'écran se reconstruit sans refaire ces requêtes. Chaque rangée ne contient
 * que ses premiers titres, jamais le catalogue entier.
 */
private val shelvesLock = Any()

private fun cachedShelves(catalog: VodCatalog, isMovies: Boolean): List<VodShelf>? = synchronized(shelvesLock) {
    (if (isMovies) moviesShelves else seriesShelves)?.takeIf { it.first === catalog }?.second
}

private fun shelvesFor(catalog: VodCatalog, hidden: Set<String>, isMovies: Boolean): List<VodShelf> {
    synchronized(shelvesLock) {
        cachedShelves(catalog, isMovies)?.let { return it }
        val built = buildShelves(catalog, hidden, if (isMovies) Section.MOVIES else Section.SERIES)
        if (isMovies) moviesShelves = catalog to built else seriesShelves = catalog to built
        return built
    }
}

/**
 * Calcule les rangées d'un catalogue en arrière-plan, avant l'ouverture de l'écran :
 * à l'ouverture, elles sont déjà prêtes (le résultat est gardé pour ce catalogue précis).
 */
fun precomputeShelves(catalog: VodCatalog, hidden: Set<String>, isMovies: Boolean) {
    if (catalog.size > 0) shelvesFor(catalog, hidden, isMovies)
}

private fun buildShelves(catalog: VodCatalog, hidden: Set<String>, section: Section): List<VodShelf> = buildList {
    val recent = CatalogDb.recent(section, hidden, SHELF_LIMIT)
    if (recent.size >= 5) add(VodShelf(SHELF_RECENT, "Ajouts récents", recent))
    val top = CatalogDb.top(section, hidden, SHELF_LIMIT)
    if (top.size >= 5) add(VodShelf(SHELF_TOP, "Les mieux notés", top))
    catalog.categories.forEach { category ->
        // Un titre de plus que la limite : sert à savoir s'il faut proposer « Tout voir ».
        val items = CatalogDb.inCategory(section, category.id, SHELF_LIMIT + 1)
        if (items.isNotEmpty()) add(VodShelf(category.id, category.name, items))
    }
}

/** « 7.80000 » -> « 7,8 » ; null si la note est absente ou nulle. */
private fun ratingLabel(raw: String?): String? {
    val number = cleanRating(raw)?.replace(',', '.')?.toDoubleOrNull() ?: return null
    return if (number <= 0.0) null else String.format(Locale.FRANCE, "%.1f", number)
}

private fun VodItem.hero(categoryName: String?): HeroInfo = HeroInfo(
    title = name,
    meta = listOfNotNull(ratingLabel(rating)?.let { "★ $it" }, year).joinToString("   "),
    plot = plot,
    poster = poster,
    tag = categoryName?.uppercase(Locale.FRANCE),
    item = this,
)

/** Écran des films ou des séries : rangées d'affiches, ou grille si on choisit une catégorie. */
@Composable
fun MediaScreen(
    state: UiState,
    onSection: (Section) -> Unit,
    onSelectCategory: (String) -> Unit,
    onQuery: (String) -> Unit,
    onSettings: () -> Unit,
    onOpen: (VodItem) -> Unit,
    onResume: (ResumeEntry) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRetry: () -> Unit,
    listState: LazyListState,
    onResumeAction: (ResumeEntry, ResumeAction) -> Unit = { _, _ -> },
) {
    // Menu de l'appui long sur une vignette de « Reprendre ».
    var resumeMenu by remember { mutableStateOf<ResumeEntry?>(null) }
    resumeMenu?.let { entry ->
        ResumeMenu(
            entry = entry,
            onAction = { action ->
                resumeMenu = null
                onResumeAction(entry, action)
            },
            onDismiss = { resumeMenu = null },
        )
    }
    val isMovies = state.section == Section.MOVIES
    val catalog = if (isMovies) state.movies else state.series
    val loading = if (isMovies) state.moviesLoading else state.seriesLoading
    val kind = if (isMovies) "movie" else "episode"

    val resume = remember(state.resume, kind) { state.resume.filter { it.kind == kind } }

    val categoryNames = remember(catalog) { catalog.categories.associate { it.id to it.name } }

    // Sélection « à voir avant Avengers Doomsday » présente dans le catalogue.
    val doomsday = androidx.compose.runtime.produceState(emptyList<VodItem>(), catalog, isMovies) {
        value = if (!isMovies || catalog.size == 0) emptyList() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { fr.poptv.player.data.Doomsday.inCatalog(Section.MOVIES) }.getOrDefault(emptyList())
        }
    }.value

    // Accueil : « Ajouts récents » et « Les mieux notés », puis une rangée par catégorie.
    val hidden = if (isMovies) state.hiddenMovies else state.hiddenSeries
    val section = if (isMovies) Section.MOVIES else Section.SERIES
    val shelvesState = androidx.compose.runtime.produceState<List<VodShelf>?>(cachedShelves(catalog, isMovies), catalog) {
        if (value == null && catalog.size > 0) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { shelvesFor(catalog, hidden, isMovies) }
        }
    }
    val shelvesReady = shelvesState.value != null || catalog.size == 0
    val shelves = shelvesState.value ?: emptyList()
    // Préchargement des affiches des premières rangées : elles sont déjà en cache quand on défile.
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(shelves) {
        val loader = coil.Coil.imageLoader(context)
        shelves.take(5).flatMap { it.items.take(12) }.mapNotNull { it.poster }.distinct().forEach { url ->
            loader.enqueue(
                coil.request.ImageRequest.Builder(context).data(url).size(300, 450).build(),
            )
        }
    }

    // Tendances TMDB retrouvées dans le catalogue : bandeau « À l'affiche » (films) et Top 10.
    val featured = if (isMovies) state.picks.featured else state.picks.featuredSeries
    val top = if (isMovies) state.picks.topMovies else state.picks.topSeries

    val favPrefix = if (isMovies) "m:" else "s:"
    val favItemsState = androidx.compose.runtime.produceState<List<VodItem>>(emptyList(), catalog, state.favVod, favPrefix) {
        val ids = state.favVod.filter { it.startsWith(favPrefix) }.map { it.removePrefix(favPrefix) }
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            CatalogDb.byIds(section, ids).filter { it.categoryId !in hidden }
        }
    }
    val favItems = favItemsState.value
    val vodFavs = remember(state.favVod, favPrefix, onToggleFavorite) { VodFavs(state.favVod, favPrefix, onToggleFavorite) }

    val query = state.query.trim()
    val gridMode = query.isNotEmpty() || state.selectedCategory != CAT_ALL || (shelvesReady && shelves.isEmpty())

    // Grille : requête dans la base, après une courte pause pendant la frappe (pas une requête par lettre).
    val gridState = androidx.compose.runtime.produceState<List<VodItem>?>(null, catalog, state.selectedCategory, query, gridMode) {
        if (!gridMode) return@produceState
        if (query.isNotEmpty()) delay(250)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            CatalogDb.grid(section, hidden, state.selectedCategory.takeIf { it != CAT_ALL }, query, 5000)
        }
    }
    val gridItems = gridState.value

    // Retour : quitte d'abord la catégorie ou la recherche, puis l'application.
    BackHandler(enabled = state.selectedCategory != CAT_ALL || state.query.isNotEmpty()) {
        onSelectCategory(CAT_ALL)
        onQuery("")
    }

    // Le fond prend la couleur de l'affiche sélectionnée.
    var focusedInfo by remember { mutableStateOf<HeroInfo?>(null) }
    // Le bandeau ne sert que le Top 10 : il suit ses affiches. Il fait partie de la page : il est tout en haut
    // et défile avec elle quand on descend (son image de fond s'efface au même rythme).
    val hasTop = top.size >= 3
    val onFocusInfo: (HeroInfo) -> Unit = { focusedInfo = it }
    val onOtherFocus: (HeroInfo) -> Unit = { }
    val heroHeight = run {
        val compactUi = LocalCompact.current
        val scale = if (compactUi) 1f else UiScale.value.floatValue
        (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp / scale * 0.47f).dp
    }
    val heroPx = with(androidx.compose.ui.platform.LocalDensity.current) { heroHeight.toPx() }
    val backdropAlpha by remember(listState, heroPx) {
        androidx.compose.runtime.derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 0f
            else (1f - listState.firstVisibleItemScrollOffset / heroPx).coerceIn(0f, 1f)
        }
    }
    val initialInfo = remember(top, categoryNames) {
        top.firstOrNull()?.let { it.item.hero(categoryNames[it.item.categoryId]) }
    }
    val hero = focusedInfo ?: initialInfo
    val tint = rememberPosterTint(hero?.poster)

    // Le titre se masque quand on descend dans la liste.
    val scope = rememberCoroutineScope()

    // Grandes images et résumés TMDB des titres tendance : le fond du bandeau s'en sert quand l'élément en a une.
    val tmdbInfo = remember(featured, top) {
        (featured + top).associate { it.item.id to it }
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalVodFavs provides vodFavs) {
    AppShell(
        state = state,
        onSection = onSection,
        onQuery = onQuery,
        onSettings = onSettings,
        modifier = Modifier.appBackground(tint),
        headerVisible = true,
        alwaysHeader = gridMode || catalog.size == 0,
        onSearchRequest = { scope.launch { listState.scrollToItem(0) } },
        backdrop = if (hero != null && hasTop && !gridMode && catalog.size > 0) {
            { HeroBackdrop(hero, tmdbInfo[hero.item?.id]?.backdrop, alpha = backdropAlpha) }
        } else {
            null
        },
    ) {

        when {
            catalog.size == 0 -> when {
                state.mediaError != null -> EmptyState(
                    icon = AppIcons.Warning,
                    title = "Impossible de charger le catalogue",
                    message = state.mediaError,
                    error = true,
                    actionLabel = if (loading) "Chargement…" else "Réessayer",
                    onAction = { if (!loading) onRetry() },
                )
                loading -> CatalogSkeleton()
                else -> EmptyState(
                    icon = if (isMovies) AppIcons.Movie else AppIcons.Library,
                    title = if (isMovies) "Aucun film pour l'instant" else "Aucune série pour l'instant",
                    message = "Le fournisseur n'en propose pas, ou toutes les catégories sont masquées " +
                        "(Réglages → Catégories). Actualise pour recharger le catalogue.",
                    actionLabel = "Actualiser",
                    onAction = onRetry,
                )
            }

            !shelvesReady && !gridMode -> CatalogSkeleton()

            gridMode -> if (gridItems == null) {
                Box(Modifier.fillMaxSize())
            } else if (gridItems.isEmpty()) {
                EmptyState(
                    icon = AppIcons.Search,
                    title = "Aucun résultat",
                    message = if (query.isNotEmpty()) "Rien ne correspond à « $query »." else "Cette catégorie ne contient aucun titre.",
                    actionLabel = if (query.isNotEmpty()) "Effacer la recherche" else "Retour à l'accueil",
                    onAction = { onQuery(""); onSelectCategory(CAT_ALL) },
                )
            } else {
                androidx.compose.runtime.CompositionLocalProvider(LocalRowId provides "__grid") {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = posterWidth()),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    items(gridItems, key = { it.id }) { item ->
                        PosterTile(
                            title = item.name,
                            poster = item.poster,
                            onClick = { onOpen(item) },
                            rating = ratingLabel(item.rating),
                            onFocus = { onFocusInfo(item.hero(categoryNames[item.categoryId])) },
                            favKey = item.id,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                }
            }

            else -> {
            // Bandeau (suit l'élément sélectionné) en haut, rangées dessous : une rangée visible, la suivante qui dépasse.
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (hasTop && hero != null) {
                    item(key = "hero") {
                        HeroText(
                            hero = hero,
                            overview = null,
                            modifier = Modifier.fillMaxWidth().height(heroHeight),
                            onOpen = onOpen,
                            onResume = onResume,
                            onFocusInfo = onFocusInfo,
                        )
                    }
                }
                if (top.size >= 3) {
                    item(key = "top10") {
                        TopRow(
                            title = if (isMovies) "Top 10 des films cette semaine" else "Top 10 des séries cette semaine",
                            picks = top,
                            categoryNames = categoryNames,
                            onOpen = onOpen,
                            // Sur le Top 10, la page remonte pour montrer le bandeau en entier.
                            onFocusInfo = { info ->
                                onFocusInfo(info)
                                if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                                    scope.launch { listState.animateScrollToItem(0) }
                                }
                            },
                        )
                    }
                }
                if (isMovies && doomsday.size >= 3) {
                    item(key = "doomsday") {
                        VodShelfRow(
                            shelf = VodShelf(SHELF_DOOM, "Compte à rebours : Avengers Doomsday · au cinéma le 18 décembre", doomsday),
                            categoryNames = categoryNames,
                            onOpen = onOpen,
                            onSeeAll = {},
                            onFocusInfo = onOtherFocus,
                            doneKeys = state.watched,
                        )
                    }
                }
                if (resume.isNotEmpty()) {
                    item(key = "resume") {
                        ResumeRow(resume, onResume, onOtherFocus, onLongPress = { resumeMenu = it })
                    }
                }
                if (favItems.isNotEmpty()) {
                    item(key = "favs") {
                        VodShelfRow(
                            shelf = VodShelf(SHELF_FAV, "Ma liste", favItems),
                            categoryNames = categoryNames,
                            onOpen = onOpen,
                            onSeeAll = {},
                            onFocusInfo = onOtherFocus,
                        )
                    }
                }
                val forYou = if (isMovies) state.forYouMovies else state.forYouSeries
                if (forYou.size >= 5) {
                    item(key = "foryou") {
                        VodShelfRow(
                            shelf = VodShelf(SHELF_FORYOU, "Pour vous", forYou),
                            categoryNames = categoryNames,
                            onOpen = onOpen,
                            onSeeAll = {},
                            onFocusInfo = onOtherFocus,
                        )
                    }
                }
                items(shelves, key = { it.id }) { shelf ->
                    VodShelfRow(
                        shelf = shelf,
                        categoryNames = categoryNames,
                        onOpen = onOpen,
                        onSeeAll = { onSelectCategory(shelf.id) },
                        onFocusInfo = onOtherFocus,
                    )
                }
            }
            }
        }
    }
    }
}

/** Image plein écran derrière le menu et le contenu : grande image TMDB si on l'a, sinon l'affiche, avec voiles de lisibilité. */
@Composable
private fun HeroBackdrop(hero: HeroInfo, backdrop: String?, alpha: Float = 1f) {
    val image = backdrop ?: hero.poster
    Box(modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
        Crossfade(targetState = image, animationSpec = tween(500), label = "heroImage") { url ->
            if (url != null) {
                AsyncImage(
                    model = rememberImage(url, 1280, 720),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = if (backdrop != null) Alignment.Center else androidx.compose.ui.BiasAlignment(0f, -0.45f),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        // Voile à gauche (zone du texte) puis fondu vers le bas (zone des rangées).
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to Color(0xF205080D), 0.4f to Color(0xB305080D), 0.72f to Color(0x2605080D), 1f to Color.Transparent),
            ),
        )
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color.Transparent, 0.38f to Color(0x3305080D), 0.62f to Color(0xE605080D), 1f to Color(0xFF05080D)),
            ),
        )
    }
}

/** Texte et boutons du bandeau : l'élément sélectionné (catégorie, titre, infos, résumé, boutons). */
@Composable
private fun HeroText(
    hero: HeroInfo?,
    overview: String?,
    modifier: Modifier,
    onOpen: (VodItem) -> Unit,
    onResume: (ResumeEntry) -> Unit,
    onFocusInfo: (HeroInfo) -> Unit,
) {
    val compact = LocalCompact.current
    val favs = LocalVodFavs.current
    Box(modifier = modifier.fillMaxWidth()) {
        if (hero == null) return@Box
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = ScreenPadding, end = ScreenPadding, top = if (compact) 0.dp else 24.dp, bottom = if (compact) 8.dp else 32.dp)
                .fillMaxWidth(if (compact) 0.9f else 1f),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 12.dp),
        ) {
            val longTitle = hero.title.length > (if (compact) 22 else 40)
            Text(
                hero.title,
                color = TextPrimary,
                fontSize = if (compact) (if (longTitle) TypeSize.Title3 else TypeSize.Title2) else (if (longTitle) TypeSize.Title2 else TypeSize.Title1),
                lineHeight = if (compact) LineHeight.Title3 else (if (longTitle) LineHeight.Title2 else LineHeight.Title1),
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1.5).sp,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            // Catégorie et note sur une seule ligne : un élément de moins, donc plus d'air.
            val infoLine = listOfNotNull(hero.meta.ifEmpty { null }, hero.tag?.takeIf { it.isNotBlank() }).joinToString("   ·   ")
            if (infoLine.isNotEmpty()) {
                Text(infoLine, color = Color(0xE6EDF1F7), fontSize = if (compact) TypeSize.Caption else TypeSize.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val heroFocus = remember { androidx.compose.ui.focus.FocusRequester() }
            val restoreTick = FocusMemory.tick.intValue
            LaunchedEffect(restoreTick) {
                if (FocusMemory.restore && FocusMemory.key == "__hero") {
                    runCatching { heroFocus.requestFocus() }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                PrimaryButton(
                    text = if (hero.resume != null) "Reprendre" else "Voir la fiche",
                    onClick = {
                        FocusMemory.key = "__hero"
                        val entry = hero.resume
                        val target = hero.item
                        if (entry != null) onResume(entry) else if (target != null) onOpen(target)
                    },
                    icon = AppIcons.Play,
                    modifier = Modifier.focusRequester(heroFocus),
                )
                val key = hero.item?.id?.let { favs.prefix + it }
                if (key != null && !compact) {
                    SecondaryButton(
                        text = if (key in favs.keys) "Dans ma liste" else "Ma liste",
                        onClick = { favs.toggle(key) },
                        icon = if (key in favs.keys) AppIcons.Check else AppIcons.Plus,
                    )
                }
            }
        }
    }
}

/** Rangée « Top 10 » façon Netflix : gros numéro contourné devant chaque affiche. */
@Composable
private fun TopRow(
    title: String,
    picks: List<TmdbPick>,
    categoryNames: Map<String, String>,
    onOpen: (VodItem) -> Unit,
    onFocusInfo: (HeroInfo) -> Unit,
) {
    val compact = LocalCompact.current
    androidx.compose.runtime.CompositionLocalProvider(LocalRowId provides "__top") {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ShelfTitle(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
        ) {
            itemsIndexed(picks, key = { _, p -> p.item.id }) { i, pick ->
                Box {
                    Text(
                        "${i + 1}",
                        style = TextStyle(
                            fontSize = if (compact) 64.sp else 120.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xB3FFFFFF),
                            drawStyle = Stroke(width = 5f),
                            letterSpacing = (-4).sp,
                        ),
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                    PosterTile(
                        title = pick.item.name,
                        poster = pick.item.poster,
                        onClick = { onOpen(pick.item) },
                        rating = ratingLabel(pick.item.rating),
                        onFocus = { onFocusInfo(pick.item.hero(categoryNames[pick.item.categoryId])) },
                        favKey = pick.item.id,
                        modifier = Modifier
                            .padding(start = if (i == 9) (if (compact) 56.dp else 104.dp) else (if (compact) 34.dp else 64.dp)),
                        width = posterWidth(),
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun MediaTabs(categories: List<Category>, selected: String, onSelect: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = CAT_ALL) {
            Pill("Accueil", onClick = { onSelect(CAT_ALL) }, selected = selected == CAT_ALL)
        }
        items(categories, key = { it.id }) { category ->
            Pill(category.name, onClick = { onSelect(category.id) }, selected = selected == category.id)
        }
    }
}

@Composable
private fun ShelfTitle(text: String) {
    Text(
        text,
        fontSize = TypeSize.Title3,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp,
        color = TextPrimary,
        modifier = Modifier.padding(horizontal = ScreenPadding),
    )
}

@Composable
private fun ResumeRow(
    entries: List<ResumeEntry>,
    onResume: (ResumeEntry) -> Unit,
    onFocusInfo: (HeroInfo) -> Unit,
    onLongPress: (ResumeEntry) -> Unit,
) {
    // Une seule vignette par série (l'épisode le plus récent), avec l'affiche de la série.
    val shown = remember(entries) {
        val seen = HashSet<String>()
        entries.filter { e -> seen.add(resumeGroup(e)) }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalRowId provides "__resume") {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ShelfTitle("Reprendre")
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            items(shown, key = { resumeGroup(it) }) { entry ->
                val isEpisode = entry.kind == "episode"
                val name = if (isEpisode) entry.title.substringBeforeLast(" · ", entry.title) else entry.title
                val episodeLabel = if (isEpisode) entry.title.substringAfterLast(" · ", "") else ""
                PosterTile(
                    title = name,
                    poster = entry.poster,
                    progress = if (entry.durationMs > 0) entry.positionMs.toFloat() / entry.durationMs else null,
                    onClick = { onResume(entry) },
                    onLongClick = { onLongPress(entry) },
                    onFocus = {
                        val at = if (entry.positionMs > 0) "Reprendre à ${formatTime(entry.positionMs)}" else "Épisode suivant"
                        onFocusInfo(HeroInfo(name, if (episodeLabel.isNotEmpty()) "$episodeLabel · $at" else at, null, entry.poster, "REPRENDRE", resume = entry))
                    },
                    aspect = 16f / 9f,
                    width = if (LocalCompact.current) 150.dp else 236.dp,
                )
            }
        }
    }
    }
}

/** Clé de regroupement de « Reprendre » : une série = une entrée, un film = lui-même. */
private fun resumeGroup(e: ResumeEntry): String =
    if (e.kind == "episode") "s:" + e.title.substringBeforeLast(" · ", e.title) else e.key

/** Largeur d'une affiche : réduite sur téléphone. */
@Composable
private fun posterWidth() = if (LocalCompact.current) 88.dp else 132.dp

@Composable
private fun VodShelfRow(
    shelf: VodShelf,
    categoryNames: Map<String, String>,
    onOpen: (VodItem) -> Unit,
    onSeeAll: () -> Unit,
    onFocusInfo: (HeroInfo) -> Unit,
    doneKeys: Set<String> = emptySet(),
) {
    val visible = remember(shelf.items) { if (shelf.id == SHELF_FAV || shelf.id == SHELF_DOOM) shelf.items else shelf.items.take(SHELF_LIMIT) }

    androidx.compose.runtime.CompositionLocalProvider(LocalRowId provides shelf.id) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ShelfTitle(shelf.title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScreenPadding, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            items(visible, key = { it.id }) { item ->
                PosterTile(
                    title = item.name,
                    poster = item.poster,
                    onClick = { onOpen(item) },
                    rating = ratingLabel(item.rating),
                    onFocus = { onFocusInfo(item.hero(categoryNames[item.categoryId])) },
                    favKey = item.id,
                    width = posterWidth(),
                    wideOnFocus = !LocalCompact.current,
                    subtitle = listOfNotNull(item.year, categoryNames[item.categoryId]).joinToString(" · "),
                    year = item.year,
                    done = ("${if (shelf.id == SHELF_DOOM_SERIES) "s" else "m"}:${item.id}") in doneKeys,
                )
            }
            if (shelf.items.size > SHELF_LIMIT && shelf.id != SHELF_DOOM && shelf.id != SHELF_RECENT && shelf.id != SHELF_TOP && shelf.id != SHELF_FAV && shelf.id != SHELF_FORYOU) {
                item(key = "see-all") {
                    FocusItem(
                        onClick = onSeeAll,
                        modifier = Modifier.width(posterWidth()).aspectRatio(2f / 3f),
                        focusScale = 1.08f,
                        focusRing = true,
                    ) {
                        Text(
                            "Tout voir",
                            color = TextPrimary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }
            }
        }
    }
    }
}

/**
 * Affiche (2:3 par défaut, 16:9 pour « Reprendre ») avec le titre dessous et, si fourni, une barre de progression.
 * Avec [width] et [wideOnFocus], la vignette s'élargit en format paysage quand elle a le focus
 * (titre et infos incrustés dans l'image) ; sa hauteur ne change pas.
 */
@Composable
private fun PosterTile(
    title: String,
    poster: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    rating: String? = null,
    aspect: Float = 2f / 3f,
    onFocus: () -> Unit = {},
    favKey: String? = null,
    width: androidx.compose.ui.unit.Dp? = null,
    wideOnFocus: Boolean = false,
    subtitle: String? = null,
    year: String? = null,
    done: Boolean = false,
) {
    // Titre à voir avant Avengers Doomsday : halo vert (jusqu'à fin janvier 2027).
    val doom = remember(title, year) { fr.poptv.player.data.Doomsday.rank(title, year) != null }
    val favs = LocalVodFavs.current
    val isFav = favKey != null && (favs.prefix + favKey) in favs.keys
    val memoryKey = LocalRowId.current + "|" + title + "|" + (poster ?: "")
    val tileFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val restoreTick = FocusMemory.tick.intValue
    LaunchedEffect(restoreTick) {
        if (FocusMemory.restore && FocusMemory.key == memoryKey) {
            runCatching { tileFocus.requestFocus() }
        }
    }
    var tileFocused by remember { mutableStateOf(false) }
    val titleColor by animateColorAsState(if (tileFocused) TextPrimary else TextSecondary, label = "titleColor")
    val wide = wideOnFocus && width != null
    val shownWidth = if (width == null) null else {
        val target = if (wide && tileFocused) width * 2.3f else width
        androidx.compose.animation.core.animateDpAsState(target, androidx.compose.animation.core.tween(Dur.Normal, easing = AppleEase), label = "tileWidth").value
    }
    val overlayAlpha by androidx.compose.animation.core.animateFloatAsState(if (wide && tileFocused) 1f else 0f, androidx.compose.animation.core.tween(Dur.Normal), label = "tileOverlay")

    Column(
        modifier = modifier
            .then(if (shownWidth != null) Modifier.width(shownWidth) else Modifier)
            .onFocusChanged {
                tileFocused = it.hasFocus
                if (it.hasFocus) onFocus()
            },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FocusItem(
            onClick = {
                FocusMemory.key = memoryKey
                onClick()
            },
            modifier = (if (width != null) Modifier.fillMaxWidth().height(width / aspect) else Modifier.fillMaxWidth().aspectRatio(aspect))
                .then(if (doom) Modifier.doomsdayHalo(focused = tileFocused) else Modifier)
                .focusRequester(tileFocus),
            focusScale = if (wide) 1.02f else 1.08f,
            focusRing = !doom,
            onLongClick = onLongClick ?: favKey?.let { k -> { favs.toggle(favs.prefix + k) } },
        ) {
            if (isFav) {
                Text(
                    "♥",
                    color = Color(0xFFFF3B30),
                    fontSize = TypeSize.Body,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(Color(0x99000000), RoundedCornerShape(Radius.S))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            PosterPlaceholder(title, Modifier.fillMaxSize())
            if (poster != null) {
                AsyncImage(
                    model = rememberImage(poster, if (wide) 520 else 300, if (wide) 780 else 450),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = if (aspect > 1f || (wide && tileFocused)) androidx.compose.ui.BiasAlignment(0f, -0.55f) else Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (doom && tileFocused) {
                Text(
                    "AVANT DOOMSDAY",
                    color = Color.Black,
                    fontSize = TypeSize.Label,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                        .background(DoomGreen, RoundedCornerShape(Radius.S)).padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
            if (done) {
                // Déjà vu (compte à rebours Doomsday) : coche verte.
                Box(
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp)
                        .background(DoomGreen, androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(AppIcons.Check, contentDescription = "Déjà vu", tint = Color.Black, modifier = Modifier.size(14.dp))
                }
            }
            if (overlayAlpha > 0.01f) {
                Box(
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = overlayAlpha }
                        .background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xE6000000))),
                ) {
                    Column(modifier = Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                        Text(title, color = Color.White, fontSize = TypeSize.Title3, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!subtitle.isNullOrBlank()) {
                            Text(subtitle, color = Color(0xCCFFFFFF), fontSize = TypeSize.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (rating != null && overlayAlpha < 0.5f) {
                Text(
                    "★ $rating",
                    color = Color.White,
                    fontSize = TypeSize.Caption,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(Color(0x99000000), RoundedCornerShape(Radius.S))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            if (progress != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0x66FFFFFF)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(Color.White),
                    )
                }
            }
        }
        Text(
            title,
            color = titleColor,
            fontSize = if (LocalCompact.current) TypeSize.Caption else TypeSize.Body,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp).graphicsLayer { alpha = 1f - overlayAlpha },
        )
    }
}

/** Actions du menu de « Reprendre ». */
enum class ResumeAction { Remove, Watched, Restart }

/** Menu de l'appui long sur une vignette de « Reprendre ». */
@Composable
private fun ResumeMenu(entry: ResumeEntry, onAction: (ResumeAction) -> Unit, onDismiss: () -> Unit) {
    val isEpisode = entry.kind == "episode"
    val name = if (isEpisode) entry.title.substringBeforeLast(" · ", entry.title) else entry.title
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(360.dp)
                .background(Color(0xF0141A22), RoundedCornerShape(Radius.L))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(name, color = TextPrimary, fontSize = TypeSize.Title3, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (isEpisode) Text(entry.title.substringAfterLast(" · ", ""), color = TextSecondary, fontSize = TypeSize.Caption)
            Spacer(Modifier.height(8.dp))
            MenuItem("Retirer de Reprendre", AppIcons.Close, Modifier.focusRequester(first)) { onAction(ResumeAction.Remove) }
            MenuItem(if (isEpisode) "Marquer l'épisode comme vu" else "Marquer comme vu", AppIcons.Check) { onAction(ResumeAction.Watched) }
            MenuItem("Reprendre depuis le début", AppIcons.Refresh) { onAction(ResumeAction.Restart) }
            MenuItem("Annuler", AppIcons.Back) { onDismiss() }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun MenuItem(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusItem(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.M),
        focusScale = 1.02f,
        idleColor = Color.Transparent,
    ) { focused ->
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            androidx.compose.material3.Icon(icon, contentDescription = null, tint = if (focused) Color.Black else TextPrimary, modifier = Modifier.size(18.dp))
            Text(text, color = if (focused) Color.Black else TextPrimary, fontSize = TypeSize.Body, fontWeight = FontWeight.SemiBold)
        }
    }
}
