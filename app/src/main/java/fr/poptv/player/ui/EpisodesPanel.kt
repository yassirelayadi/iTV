package fr.poptv.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import fr.poptv.player.EpisodeChoice
import kotlinx.coroutines.delay

/**
 * Panneau « Épisodes » du lecteur : saisons en haut, épisodes avec miniature dessous.
 * Il s'ouvre sur la saison et l'épisode en cours ; Haut depuis le premier épisode remonte aux saisons.
 */
@Composable
internal fun EpisodesPanel(episodes: List<EpisodeChoice>, current: Int, onPick: (Int) -> Unit) {
    val seasons = remember(episodes) { episodes.map { it.season }.distinct().sorted() }
    val currentSeason = episodes.getOrNull(current)?.season ?: seasons.firstOrNull() ?: 1
    var season by remember(episodes) { mutableIntStateOf(currentSeason) }
    // Index dans la file complète des épisodes de la saison affichée.
    val shown = remember(episodes, season) { episodes.indices.filter { episodes[it].season == season } }

    val listState = rememberLazyListState()
    val currentFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    val seasonFocus = remember { FocusRequester() }

    // À l'ouverture : focus sur l'épisode en cours.
    LaunchedEffect(Unit) {
        val at = shown.indexOf(current).coerceAtLeast(0)
        listState.scrollToItem(at)
        delay(60)
        if (runCatching { currentFocus.requestFocus() }.isFailure) runCatching { firstFocus.requestFocus() }
    }
    // Nouvelle saison : retour en haut de la liste.
    LaunchedEffect(season) { listState.scrollToItem(0) }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(500.dp)
            .background(Brush.horizontalGradient(0f to Color.Transparent, 0.18f to Color(0xF005080D), 1f to Color(0xF505080D)))
            .padding(start = 64.dp, end = 24.dp, top = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Épisodes", color = TextPrimary, fontSize = TypeSize.Title3, fontWeight = FontWeight.SemiBold)
        if (seasons.size > 1) {
            val seasonState = rememberLazyListState(initialFirstVisibleItemIndex = seasons.indexOf(season).coerceAtLeast(0))
            LazyRow(state = seasonState, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(seasons) { _, s ->
                    Pill(
                        text = if (s == 0) "Spéciaux" else "Saison $s",
                        onClick = { season = s },
                        selected = s == season,
                        modifier = if (s == season) Modifier.focusRequester(seasonFocus) else Modifier,
                    )
                }
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(shown, key = { _, i -> i }) { position, i ->
                val ep = episodes[i]
                val isCurrent = i == current
                var mod = Modifier.fillMaxWidth()
                if (position == 0) {
                    mod = mod.focusRequester(firstFocus)
                    if (seasons.size > 1) mod = mod.focusProperties { up = seasonFocus }
                }
                if (isCurrent) mod = mod.focusRequester(currentFocus)
                FocusItem(
                    onClick = { onPick(i) },
                    modifier = mod,
                    shape = RoundedCornerShape(Radius.M),
                    focusScale = 1.02f,
                    focusRing = true,
                    idleColor = if (isCurrent) Color(0x1FFFFFFF) else Color.Transparent,
                ) {
                    Row(
                        modifier = Modifier.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier.width(144.dp).aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(Radius.S)).background(Surface1),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${ep.number}", color = TextSecondary, fontSize = TypeSize.Title2, fontWeight = FontWeight.SemiBold)
                            if (ep.image != null) {
                                AsyncImage(
                                    model = rememberImage(ep.image, 320, 180),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            if (isCurrent) {
                                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Accent))
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                "${ep.number}. ${ep.title}",
                                color = TextPrimary,
                                fontSize = TypeSize.Body,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val meta = listOfNotNull(if (isCurrent) "En cours" else null, prettyDuration(ep.duration)).joinToString("  ·  ")
                            if (meta.isNotEmpty()) {
                                Text(meta, color = if (isCurrent) Accent else TextSecondary, fontSize = TypeSize.Caption, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
