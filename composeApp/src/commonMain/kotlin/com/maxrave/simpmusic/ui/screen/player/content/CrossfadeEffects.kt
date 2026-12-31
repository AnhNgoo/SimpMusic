/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file). In short:
 * - Do not use this code in closed-source or non-GPL software. Any software
 *   that includes it and is distributed must be released, with its full
 *   source code, under the GPL v3.
 * - Keep this notice intact and show "Based on SimpMusic by maxrave-dev"
 *   in the app's About or Credits screen.
 * - Give modified versions a different name, application ID and icon, and do
 *   not use the SimpMusic name or logo.
 * - Do not use this code to train, fine-tune or evaluate AI models.
 *
 * Violations will be reported, including DMCA takedown notices to the
 * hosting service or app store.
 */

package com.maxrave.simpmusic.ui.screen.player.content

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.offset
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.maxrave.simpmusic.ui.theme.ArtworkShape
import org.jetbrains.compose.resources.stringResource
import simpmusic.composeapp.generated.resources.Res
import simpmusic.composeapp.generated.resources.crossfading
import kotlin.math.exp

// What a crossfade looks like in the player: the two covers keep changing places beside the word
// "Crossfading", and a light runs through the word, after the "Mixing" of Apple Music's AutoMix. What the
// slider does is SliderHandover's.
//
// Nothing here may run while no crossfade does, and what moves is read where it is drawn. The effects this
// replaced looped for as long as the player was open, and one of them was read in the body of the screen:
// the whole screen recomposed on every frame, paused or playing, which is what heated phones up.

/** The light's colour, from [coverColor], the cover's palette colour. Passed on unread: only the word draws it. */
@Composable
internal fun rememberCrossfadeLight(coverColor: () -> Color): State<Color> {
    val latestCoverColor by rememberUpdatedState(coverColor)
    return remember { derivedStateOf { latestCoverColor().toLight() } }
}

/** The palette gives a cover's dark swatch. As light it keeps the hue, at full brightness and paler. */
private fun Color.toLight(): Color {
    val peak = maxOf(red, green, blue)
    if (peak < 0.02f) return Color.White
    return lerp(Color(red / peak, green / peak, blue / peak), Color.White, LIGHT_PALENESS)
}

/**
 * The "Crossfading" label, there while [crossfading] and faded in and out of it. For as long as it shows, the
 * two covers change places like cards being shuffled, the incoming one coming to the front first, and at each
 * change a [light] runs through the word from its start to its end, its glow trailing behind it.
 */
@Composable
internal fun CrossfadeLabel(
    crossfading: Boolean,
    outgoingCover: String?,
    incomingCover: String?,
    style: TextStyle,
    light: State<Color>,
    modifier: Modifier = Modifier,
) {
    val presence = animateFloatAsState(if (crossfading) 1f else 0f, lineSwapSpec(entering = crossfading), label = "crossfadeLabelPresence")
    val shows by remember { derivedStateOf { presence.value > 0f } }
    if (!shows) return
    // Two changes, after which the covers are back where they began.
    val changes =
        rememberInfiniteTransition(label = "crossfadeLabel").animateFloat(
            initialValue = 0f,
            targetValue = 2f,
            animationSpec = infiniteRepeatable(tween(2 * CHANGE_MS, easing = LinearEasing)),
            label = "crossfadeChanges",
        )
    Row(
        modifier = modifier.roomy(Modifier.graphicsLayer { alpha = presence.value }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CrossfadeCovers(outgoing = outgoingCover, incoming = incomingCover, changes = changes)
        Spacer(Modifier.width(WORD_GAP))
        CrossfadeWord(style = style, light = light, changes = changes)
    }
}

/** For two lines that take one place in turn: the one leaving is nearly gone before the one [entering] shows. */
internal fun lineSwapSpec(entering: Boolean): FiniteAnimationSpec<Float> =
    tween(durationMillis = if (entering) 450 else 300, delayMillis = if (entering) 150 else 0)

/**
 * [layer] with room round the content. A layer cuts off whatever leaves it, so it has to reach past the
 * letters, where their glow falls and the covers stand, without the content taking any more place: cut while
 * it fades and whole once it has, the glow would jump out at the end.
 */
private fun Modifier.roomy(layer: Modifier): Modifier =
    this
        .layout { measurable, constraints ->
            val room = LAYER_ROOM.roundToPx()
            val content = measurable.measure(constraints.offset(2 * room, 2 * room))
            layout(content.width - 2 * room, content.height - 2 * room) { content.place(-room, -room) }
        }.then(layer)
        .padding(LAYER_ROOM)

/** The word at rest, and over it the same word lit and glowing, of which only what [passingLight] reaches shows. */
@Composable
private fun CrossfadeWord(
    style: TextStyle,
    light: State<Color>,
    changes: State<Float>,
) {
    val word = stringResource(Res.string.crossfading)
    // Close to white, with a hint of the light's colour.
    val lit = lerp(Color.White, light.value, LIT_TINT)
    val glowRadius = with(LocalDensity.current) { style.fontSize.toPx() * WORD_GLOW_EM }
    Box {
        Text(text = word, style = style, color = lit.copy(alpha = WORD_DIM_ALPHA), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            text = word,
            style = style.copy(shadow = Shadow(color = lit, blurRadius = glowRadius)),
            color = lit,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clearAndSetSemantics {}.passingLight(changes),
        )
    }
}

/**
 * Shows its content only where a light passing from its start to past its end falls, once per change. Shaped
 * like the light on the word being sung in the lyrics: it comes up shortly before the light's head and dies
 * away slowly behind it, so the glow trails the head. Read while drawing: a frame recomposes nothing.
 */
private fun Modifier.passingLight(changes: State<Float>): Modifier =
    roomy(
        Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                // Twice: round letters this thin, one shadow is too faint to read as a light.
                drawContent()
                drawContent()
                val room = LAYER_ROOM.toPx()
                val word = size.width - 2 * room
                val head = room + word * (changes.value % 1f * (LIGHT_AHEAD + 1f + LIGHT_WAKE) - LIGHT_AHEAD)
                drawRect(
                    brush =
                        Brush.horizontalGradient(
                            *PassingLightStops,
                            startX = head - word * LIGHT_WAKE,
                            endX = head + word * LIGHT_AHEAD,
                        ),
                    blendMode = BlendMode.DstIn,
                )
            },
    )

@Composable
private fun CrossfadeCovers(
    outgoing: String?,
    incoming: String?,
    changes: State<Float>,
) {
    Layout(
        content = {
            CrossfadeCover(outgoing)
            CrossfadeCover(incoming)
        },
        modifier =
            Modifier
                // No height of their own: the covers stand centred on the line of text and never make it taller.
                .layout { measurable, _ ->
                    val covers = measurable.measure(Constraints())
                    layout(covers.width, 0) { covers.place(0, -covers.height / 2) }
                }
                // A layer of its own, so that the gap round the front cover cuts through the other cover and not the page.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) { measurables, _ ->
        val covers = measurables.map { it.measure(Constraints()) }
        layout(COVERS_WIDTH.roundToPx(), COVER_SIZE.roundToPx() + 2 * COVER_GAP.roundToPx()) {
            // Read here, so that a frame only places the two covers again.
            val (outgoingCover, incomingCover) = covers
            val change = changes.value % 1f
            // Outgoing in front first; every other change puts them back.
            val (rising, sinking) =
                if (changes.value % 2f < 1f) incomingCover to outgoingCover else outgoingCover to incomingCover
            val places = coverPlaces(change)
            val top = COVER_GAP.roundToPx()
            rising.place(places.rising.roundToPx(), top, zIndex = if (places.swapped) 1f else 0f)
            sinking.place(places.sinking.roundToPx(), top, zIndex = if (places.swapped) 0f else 1f)
        }
    }
}

private class CoverPlaces(
    val rising: Dp,
    val sinking: Dp,
    val swapped: Boolean,
)

/**
 * Where the covers stand at [change], 0 to 1, of one change of places: they part until neither lies on the
 * other, which is when front and back swap unseen, then cross over, and rest.
 */
private fun coverPlaces(change: Float): CoverPlaces {
    val move = (change / CHANGE_MOVING).coerceAtMost(1f)
    return if (move < CHANGE_PARTING) {
        val part = FastOutSlowInEasing.transform(move / CHANGE_PARTING)
        CoverPlaces(lerp(BACK_X, 0.dp, part), lerp(FRONT_X, PARTED_X, part), swapped = false)
    } else {
        val cross = FastOutSlowInEasing.transform((move - CHANGE_PARTING) / (1f - CHANGE_PARTING))
        CoverPlaces(lerp(0.dp, FRONT_X, cross), lerp(PARTED_X, BACK_X, cross), swapped = true)
    }
}

@Composable
private fun CrossfadeCover(url: String?) {
    AsyncImage(
        // The key the player's own artwork is cached under, so neither cover is downloaded again.
        model =
            ImageRequest
                .Builder(LocalPlatformContext.current)
                .data(url)
                .diskCachePolicy(CachePolicy.ENABLED)
                .diskCacheKey(url + "BIGGER")
                .crossfade(true)
                .build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier =
            Modifier
                .size(COVER_SIZE)
                .drawBehind {
                    val gap = COVER_GAP.toPx()
                    val corner = COVER_CORNER.toPx() + gap
                    drawRoundRect(
                        color = Color.Black,
                        topLeft = Offset(-gap, -gap),
                        size = Size(size.width + gap * 2, size.height + gap * 2),
                        cornerRadius = CornerRadius(corner, corner),
                        blendMode = BlendMode.Clear,
                    )
                }.clip(ArtworkShape),
    )
}

/**
 * The two covers of a crossfade, outgoing and incoming, held from its announcement to its end.
 *
 * A crossfade is announced while the outgoing song is still on screen and the song changes a moment later, so
 * what is incoming is at first the song after the one on screen and then the one on screen. Taken off the
 * screen alone, both covers would be swapped for others in the middle of the label.
 *
 * [cover] gives the cover of the song that many places from the one on screen.
 */
@Composable
internal fun rememberCrossfadeCovers(
    crossfading: Boolean,
    videoId: String?,
    cover: (offset: Int) -> String?,
): Pair<String?, String?> {
    val latestCover by rememberUpdatedState(cover)
    var covers by remember { mutableStateOf<Pair<String?, String?>>(null to null) }
    // The song on screen before the crossfade, with its cover; null for a player opened during one.
    var settled by remember { mutableStateOf<Pair<String?, String?>?>(null) }
    var announced by remember { mutableStateOf(false) }
    LaunchedEffect(crossfading, videoId) {
        if (crossfading) {
            covers =
                when {
                    settled?.first == videoId -> latestCover(0) to latestCover(1)
                    announced -> covers.first to latestCover(0)
                    else -> (settled?.second ?: latestCover(-1)) to latestCover(0)
                }
        } else {
            settled = videoId to latestCover(0)
        }
        announced = crossfading
    }
    return covers
}

private const val LIT_TINT = 0.2f
private const val LIGHT_PALENESS = 0.5f

private const val CHANGE_MS = 2_000
private const val CHANGE_MOVING = 0.5f // the rest of a change is a pause
private const val CHANGE_PARTING = 0.4f

// How far the light reaches before and behind its head, in lengths of the word, and how fast the wake fades:
// the lyrics' 3.5 and 2.5 characters, on a word of eleven.
private const val LIGHT_AHEAD = 0.3f
private const val LIGHT_WAKE = 0.7f
private const val LIGHT_WAKE_FADE = 0.23f

/** The light from the end of its wake, at 0, to its furthest reach ahead, at 1: an exponential up to the head, then a ramp. */
private val PassingLightStops: Array<Pair<Float, Color>> =
    Array(WAKE_STOPS + 2) { i ->
        if (i > WAKE_STOPS) {
            1f to Color.Transparent
        } else {
            val behind = LIGHT_WAKE * (1f - i.toFloat() / WAKE_STOPS)
            val end = exp(-LIGHT_WAKE / LIGHT_WAKE_FADE)
            val alpha = (exp(-behind / LIGHT_WAKE_FADE) - end) / (1f - end)
            (LIGHT_WAKE - behind) / (LIGHT_WAKE + LIGHT_AHEAD) to Color.Black.copy(alpha = alpha)
        }
    }
private const val WAKE_STOPS = 8

private const val WORD_DIM_ALPHA = 0.5f
private const val WORD_GLOW_EM = 0.35f
private val LAYER_ROOM = 14.dp
private val WORD_GAP = 3.dp

private val COVER_SIZE = 18.dp
private val COVER_CORNER = 4.dp // ArtworkShape's
private val COVER_GAP = 1.5.dp
private val BACK_X = 4.dp
private val FRONT_X = 16.dp
private val PARTED_X = COVER_SIZE + 2.dp
private val COVERS_WIDTH = PARTED_X + COVER_SIZE

/**
 * Full-size side-by-side dual-cover crossfade stage inspired by Nhac Nheo (baotrq/project-2b) and
 * Apple Music AutoMix. Driven by the real audio blend [progress] (0f..1f) so the two covers split
 * apart, exchange glowing colour sparks, and zoom the incoming cover smoothly back to full size.
 */
@Composable
internal fun CrossfadeHeroOverlay(
    enabled: Boolean,
    crossfading: Boolean,
    progress: Float,
    outgoingCover: String?,
    incomingCover: String?,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    if (!enabled || !crossfading || outgoingCover.isNullOrBlank() || incomingCover.isNullOrBlank()) return
    // Smoothly interpolate discrete player progress updates into continuous 60-120fps motion.
    val smoothProgress by
        animateFloatAsState(
            targetValue = progress.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 150, easing = LinearEasing),
            label = "crossfadeHeroSmooth",
        )
    // Continuous wall-clock phase drives light ribbon & bokeh particles so they never stutter.
    val flowPhase by
        rememberInfiniteTransition(label = "crossfadeHeroFlow").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 2400, easing = LinearEasing)),
            label = "crossfadeHeroFlowPhase",
        )
    val p = smoothProgress.coerceIn(0f, 1f)
    // Continuous choreography: smooth open (0..0.24), hold/blend (0.24..0.72), settle to full cover (0.72..1.0).
    val split =
        when {
            p < 0.24f -> FastOutSlowInEasing.transform(p / 0.24f)
            p > 0.72f -> FastOutSlowInEasing.transform(((1f - p) / 0.28f).coerceIn(0f, 1f))
            else -> 1f
        }
    val settle = if (p > 0.72f) FastOutSlowInEasing.transform(((p - 0.72f) / 0.28f).coerceIn(0f, 1f)) else 0f
    val scrimAlpha =
        when {
            p < 0.10f -> FastOutSlowInEasing.transform(p / 0.10f)
            p > 0.90f -> FastOutSlowInEasing.transform(((1f - p) / 0.10f).coerceIn(0f, 1f))
            else -> 1f
        }
    val outgoingAlpha = (1f - ((p - 0.42f) / 0.42f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
    val incomingAlpha = (0.35f + 0.65f * FastOutSlowInEasing.transform((p / 0.72f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
    val glowAlpha = (split * 0.92f).coerceIn(0f, 0.92f)
    val light = remember(accentColor) { accentColor.toLight() }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)

    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier =
            modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                .graphicsLayer { alpha = scrimAlpha },
        contentAlignment = Alignment.Center,
    ) {
        val heroW = maxWidth
        val heroSize = minOf(maxWidth, maxHeight)
        val outScale = androidx.compose.ui.util.lerp(0.98f, 0.56f, split) * androidx.compose.ui.util.lerp(1f, 0.88f, settle)
        val inScale = androidx.compose.ui.util.lerp(0.56f, 0.98f, settle)
        val spreadX = heroW * 0.23f * split

        // Seamless ambient backdrop blending outgoing tint into dark glass (no hard box pop).
        androidx.compose.foundation.Canvas(modifier = Modifier.matchParentSize()) {
            drawRect(color = Color(0xFF0A0A10).copy(alpha = 0.94f))
            drawRect(
                brush =
                    Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.42f * split), Color.Transparent),
                        center = Offset(size.width * 0.28f, size.height * 0.5f),
                        radius = size.maxDimension * 0.60f,
                    ),
            )
            drawRect(
                brush =
                    Brush.radialGradient(
                        colors = listOf(light.copy(alpha = 0.34f * split), Color.Transparent),
                        center = Offset(size.width * 0.72f, size.height * 0.5f),
                        radius = size.maxDimension * 0.60f,
                    ),
            )
        }

        // Silky energy ribbon + 8 continuously flowing bokeh sparks connecting both covers.
        androidx.compose.foundation.Canvas(
            modifier =
                Modifier
                    .size(width = heroW, height = heroSize * 0.72f)
                    .graphicsLayer { alpha = glowAlpha },
        ) {
            val cy = size.height / 2f
            val leftX = size.width * 0.26f
            val rightX = size.width * 0.74f
            // Wide soft aura.
            drawRect(
                brush =
                    Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, accentColor.copy(alpha = 0.38f), light.copy(alpha = 0.60f), accentColor.copy(alpha = 0.32f), Color.Transparent),
                        startX = leftX - 48f,
                        endX = rightX + 48f,
                    ),
                topLeft = Offset(0f, cy - size.height * 0.22f),
                size = Size(size.width, size.height * 0.44f),
            )
            // Bright flowing core streak.
            drawRect(
                brush =
                    Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, light.copy(alpha = 0.55f), Color.White.copy(alpha = 0.75f), light.copy(alpha = 0.45f), Color.Transparent),
                        startX = leftX,
                        endX = rightX,
                    ),
                topLeft = Offset(0f, cy - 3.5f * density),
                size = Size(size.width, 7f * density),
            )
            for (i in 0 until 8) {
                val phase = (flowPhase + i * 0.125f) % 1f
                val sx = leftX + (rightX - leftX) * phase
                val wave = kotlin.math.sin((phase * kotlin.math.PI).toFloat())
                val sy = cy + kotlin.math.sin(((phase * 2.2f + i * 0.7f) * kotlin.math.PI).toFloat()) * (size.height * 0.16f)
                val radius = (3f + 7f * wave) * density
                drawCircle(
                    color = lerp(accentColor, Color.White, 0.35f + 0.55f * wave).copy(alpha = (0.28f + 0.68f * wave) * glowAlpha),
                    radius = radius,
                    center = Offset(sx, sy),
                )
            }
        }

        // Outgoing cover (glides smoothly left & shrinks gently).
        AsyncImage(
            model =
                ImageRequest
                    .Builder(LocalPlatformContext.current)
                    .data(outgoingCover)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .diskCacheKey(outgoingCover + "BIGGER")
                    .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .size(heroSize)
                    .graphicsLayer {
                        scaleX = outScale
                        scaleY = outScale
                        translationX = -spreadX.toPx()
                        alpha = outgoingAlpha
                        rotationZ = -5f * split
                    }.clip(shape),
        )

        // Incoming cover (glides from right & zooms smoothly to full centre).
        AsyncImage(
            model =
                ImageRequest
                    .Builder(LocalPlatformContext.current)
                    .data(incomingCover)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .diskCacheKey(incomingCover + "BIGGER")
                    .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .size(heroSize)
                    .graphicsLayer {
                        scaleX = inScale
                        scaleY = inScale
                        translationX = spreadX.toPx()
                        alpha = incomingAlpha
                        rotationZ = 5f * split * (1f - settle)
                    }.clip(shape),
        )
    }
}
