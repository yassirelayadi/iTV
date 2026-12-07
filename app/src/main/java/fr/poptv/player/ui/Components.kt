package fr.poptv.player.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.composed
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.request.ImageRequest
import androidx.compose.ui.zIndex

/**
 * Élément focusable pour la télécommande, dans l'esprit Apple TV : il s'agrandit
 * légèrement et s'éclaircit quand il a le focus. OK = clic, OK long = onLongClick.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusItem(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.M),
    focusScale: Float = 1.04f,
    idleColor: Color = GlassFill,
    focusedColor: Color = GlassFocus,
    focusRing: Boolean = false,
    ringColor: Color = Color(0xE6FFFFFF),
    onLongClick: (() -> Unit)? = null,
    idleBrush: Brush? = null,
    glow: Boolean = false,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        if (focused) focusScale else 1f,
        spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "focusScale",
    )
    val color by animateColorAsState(if (focused) focusedColor else idleColor, tween(Dur.Normal, easing = AppleEase), label = "focusColor")
    val elevation by animateDpAsState(if (focused) 10.dp else if (glow) 5.dp else 0.dp, tween(Dur.Normal, easing = AppleEase), label = "focusShadow")

    Box(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(elevation, shape, clip = false, ambientColor = if (glow && !focused) Accent else Color.Black, spotColor = if (glow && !focused) Accent else Color.Black)
            .clip(shape)
            .then(if (idleBrush != null && !focused) Modifier.background(idleBrush) else Modifier.background(color))
            .then(if (focusRing && focused) Modifier.border(2.dp, ringColor, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .then(if (onLongClick != null) Modifier.dpadLongPress(onClick, onLongClick) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        content(focused)
    }
}

/** Onglet / bouton discret : texte gris au repos, pastille blanche au focus. */
@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    icon: ImageVector? = null,
) {
    FocusItem(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(Radius.M),
        focusScale = 1.04f,
        idleColor = if (selected) Accent else Color.Transparent,
        focusedColor = Color.White,
    ) { focused ->
        val color = when {
            focused -> Color.Black
            selected -> Color.White
            else -> TextSecondary
        }
        Row(
            modifier = Modifier.height(36.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Text(
                text,
                color = color,
                fontSize = TypeSize.Body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Bouton rond avec une icône seule (roue crantée des réglages, par exemple). */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FocusItem(
        onClick = onClick,
        modifier = modifier.size(44.dp),
        shape = RoundedCornerShape(50),
        focusScale = 1.12f,
        idleColor = Color.Transparent,
        focusedColor = Color.White,
    ) { focused ->
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = if (focused) Color.Black else TextSecondary,
            modifier = Modifier.align(Alignment.Center).size(26.dp),
        )
    }
}

/** Bouton principal : pastille blanche, texte noir. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    FocusItem(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(Radius.M),
        focusScale = 1.04f,
        idleColor = Color(0xFFE8EEF5),
        focusedColor = Color.White,
    ) {
        Row(
            modifier = Modifier.height(36.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
            Text(text, color = Color.Black, fontSize = TypeSize.Body, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Champ de saisie sans bordure, avec simple texte d'indication. */

/** Bouton secondaire translucide (à côté du bouton principal). */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    FocusItem(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(Radius.M),
        focusScale = 1.04f,
        idleColor = Color(0x33FFFFFF),
        focusedColor = Color.White,
    ) { focused ->
        val tint = if (focused) Color.Black else Color.White
        Row(
            modifier = Modifier.height(36.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Text(text, color = tint, fontSize = TypeSize.Body, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun MinimalField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    shape: Shape = RoundedCornerShape(Radius.L),
    leadingIcon: ImageVector? = null,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(placeholder) },
        leadingIcon = if (leadingIcon != null) {
            { Icon(leadingIcon, contentDescription = null, tint = TextSecondary) }
        } else {
            null
        },
        singleLine = true,
        shape = shape,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color(0x3396CDFF),
            unfocusedContainerColor = GlassFill,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
            cursorColor = Color.White,
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedPlaceholderColor = TextSecondary,
            unfocusedPlaceholderColor = TextSecondary,
        ),
        modifier = modifier.border(1.dp, GlassBorder, shape),
    )
}

/**
 * Requête d'image décodée à la taille d'affichage (et non en pleine résolution) : beaucoup moins
 * de mémoire et un défilement plus fluide sur les grands catalogues.
 */
@Composable
fun rememberImage(url: String?, width: Int, height: Int): ImageRequest {
    val context = LocalContext.current
    return remember(url, width, height) {
        ImageRequest.Builder(context)
            .data(url)
            .size(width, height)
            .crossfade(200)
            .build()
    }
}

/** Pastille rouge « EN DIRECT » des chaînes. */
@Composable
fun LiveBadge(modifier: Modifier = Modifier, fontSize: androidx.compose.ui.unit.TextUnit = TypeSize.Label) {
    Row(
        modifier = modifier
            .background(Color(0xFFFF3B30), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(modifier = Modifier.size(5.dp).background(Color.White, CircleShape))
        Text(
            "EN DIRECT",
            color = Color.White,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
            maxLines = 1,
        )
    }
}

private val PlaceholderTones = listOf(0xFF1E2A3A, 0xFF2A2236, 0xFF22302B, 0xFF33292A, 0xFF2B2E3A, 0xFF30302A).map { Color(it) }
private val langPrefix = Regex("^\\s*[A-Za-z]{2,3}\\s*[|:\\-]\\s+")

/**
 * Affiche absente ou qui ne se charge pas : un aplat discret (une teinte stable par titre) avec le titre,
 * au lieu d'un carré vide. L'image, quand elle arrive, apparaît en fondu par-dessus.
 */
@Composable
fun PosterPlaceholder(title: String, modifier: Modifier = Modifier) {
    val tone = remember(title) { PlaceholderTones[(title.hashCode() and 0x7fffffff) % PlaceholderTones.size] }
    val label = remember(title) { title.replace(langPrefix, "") }
    Box(modifier = modifier.background(tone), contentAlignment = Alignment.Center) {
        Text(
            label,
            color = Color(0xB3FFFFFF),
            fontSize = TypeSize.Caption,
            fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(10.dp),
        )
    }
}

/**
 * Appui long avec la télécommande : combinedClickable ne le gère qu'au toucher. OK maintenu 500 ms = appui long,
 * relâché avant = clic. Fonctionne que la télécommande répète la touche ou non.
 */
private fun Modifier.dpadLongPress(onClick: () -> Unit, onLongClick: () -> Unit): Modifier = composed {
    var downAt by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var longFired by remember { mutableStateOf(false) }
    onPreviewKeyEvent { event ->
        val key = event.nativeKeyEvent.keyCode
        val isOk = key == android.view.KeyEvent.KEYCODE_DPAD_CENTER || key == android.view.KeyEvent.KEYCODE_ENTER ||
            key == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER || key == android.view.KeyEvent.KEYCODE_BUTTON_A
        if (!isOk) return@onPreviewKeyEvent false
        val now = android.os.SystemClock.uptimeMillis()
        when (event.nativeKeyEvent.action) {
            android.view.KeyEvent.ACTION_DOWN -> {
                if (event.nativeKeyEvent.repeatCount == 0) {
                    downAt = now
                    longFired = false
                } else if (!longFired && now - downAt >= LONG_PRESS_MS) {
                    longFired = true
                    onLongClick()
                }
                true
            }
            android.view.KeyEvent.ACTION_UP -> {
                if (!longFired) {
                    if (downAt > 0 && now - downAt >= LONG_PRESS_MS) onLongClick() else onClick()
                }
                downAt = 0
                longFired = false
                true
            }
            else -> false
        }
    }
}

private const val LONG_PRESS_MS = 500L

/** Vert du « Compte à rebours : Avengers Doomsday ». */
val DoomGreen = Color(0xFF2BE36B)

/**
 * Halo vert lumineux autour d'une affiche (titres à voir avant Avengers Doomsday).
 * Au focus, il remplace le liseré blanc : plus épais et plus lumineux.
 */
fun Modifier.doomsdayHalo(radius: androidx.compose.ui.unit.Dp = Radius.M, focused: Boolean = false): Modifier = this
    .drawBehind {
        val r = radius.toPx()
        val layers = if (focused) 6 else 4
        val step = (if (focused) 2.2.dp else 1.8.dp).toPx()
        val base = if (focused) 0.75f else 0.55f
        for (i in 1..layers) {
            val spread = i * step
            drawRoundRect(
                color = DoomGreen.copy(alpha = base * (1f - (i - 1f) / layers)),
                topLeft = androidx.compose.ui.geometry.Offset(-spread, -spread),
                size = androidx.compose.ui.geometry.Size(size.width + spread * 2, size.height + spread * 2),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r + spread),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = step * 1.2f),
            )
        }
    }
    .border(if (focused) 3.dp else 2.dp, DoomGreen, RoundedCornerShape(radius))
