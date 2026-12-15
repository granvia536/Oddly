package com.granvia536.oddly

import androidx.compose.animation.core.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

@Composable
fun LivingGradientBackground(darken: Float = 0f): Brush {
    val transition = rememberInfiniteTransition(label = "livingBackground")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6667, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "gradientCycle"
    )

    // Six high-contrast palettes with much brighter highlights and deep,
    // near-black shadows. Slate, teal, olive and amber tones stay related
    // while the larger tonal range makes the movement more noticeable.
    val palettes = listOf(
        listOf(
            Color(0xFF9ABBC8), Color(0xFF83B5AE), Color(0xFFA8B978),
            Color(0xFF77845C), Color(0xFF514C3D), Color(0xFF29251F),
            Color(0xFF090D12)
        ),
        listOf(
            Color(0xFFB1C6D8), Color(0xFF8CBCC8), Color(0xFF9FC58D),
            Color(0xFF7C9368), Color(0xFF554B3C), Color(0xFF30271F),
            Color(0xFF0B0B0D)
        ),
        listOf(
            Color(0xFF9DB6D0), Color(0xFF85AFC0), Color(0xFFB2C58A),
            Color(0xFF858D68), Color(0xFF55483B), Color(0xFF28221D),
            Color(0xFF080B10)
        ),
        listOf(
            Color(0xFFA9C5C1), Color(0xFF91C0A5), Color(0xFFB8C78A),
            Color(0xFF92956A), Color(0xFF62503B), Color(0xFF30251C),
            Color(0xFF0B0A09)
        ),
        listOf(
            Color(0xFF9BBEDB), Color(0xFF83B9C9), Color(0xFFAAC49A),
            Color(0xFF788B70), Color(0xFF51483F), Color(0xFF292522),
            Color(0xFF080B0F)
        ),
        listOf(
            Color(0xFFB6C7CF), Color(0xFF94BBAF), Color(0xFFB8C18B),
            Color(0xFF8A8B69), Color(0xFF62503F), Color(0xFF30251F),
            Color(0xFF090908)
        )
    )
    val darknessTransition = rememberInfiniteTransition(label = "gradientDarkness")
    val darkness by darknessTransition.animateFloat(
        initialValue = 0.04f,
        targetValue = 0.58f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "gradientDarkening"
    )

    val segment = phase.toInt().coerceIn(0, palettes.lastIndex)
    val fraction = phase - segment
    val next = (segment + 1) % palettes.size
    val stops = listOf(0.0f, 0.16f, 0.32f, 0.5f, 0.68f, 0.84f, 1.0f)
    val colorStops = stops.mapIndexed { index, position ->
        position to lerp(lerp(palettes[segment][index], palettes[next][index], fraction), Color.Black, darkness)
    }.toTypedArray()

    val adjustedStops = colorStops.map { (position, color) ->
        position to lerp(color, Color.Black, darken.coerceIn(0f, 1f))
    }.toTypedArray()
    return Brush.verticalGradient(colorStops = adjustedStops)
}

