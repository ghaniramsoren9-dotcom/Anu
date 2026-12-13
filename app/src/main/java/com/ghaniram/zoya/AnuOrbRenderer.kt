package com.ghaniram.zoya

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghaniram.zoya.ui.theme.AnuAccent
import com.ghaniram.zoya.ui.theme.AnuPrimary
import com.ghaniram.zoya.ui.theme.AnuSecondary

data class AnuOrbPalette(
    val primary: Color,
    val secondary: Color,
    val coreLight: Color,
    val coreDark: Color
)

fun anuOrbPalette(colorName: String, themePrimary: Color = AnuPrimary, themeSecondary: Color = AnuSecondary): AnuOrbPalette {
    return when (colorName) {
        "Jarvis Orange" -> AnuOrbPalette(Color(0xFFF97316), Color(0xFFFB923C), Color(0xFFFDBA74), Color(0xFF9A3412))
        "Ultron Cyan" -> AnuOrbPalette(Color(0xFF06B6D4), Color(0xFF22D3EE), Color(0xFF67E8F9), Color(0xFF155E75))
        "Neon Pink" -> AnuOrbPalette(Color(0xFFEC4899), Color(0xFFF472B6), Color(0xFFF9A8D4), Color(0xFF831843))
        "Toxic Green" -> AnuOrbPalette(Color(0xFF10B981), Color(0xFF34D399), Color(0xFF6EE7B7), Color(0xFF064E3B))
        else -> AnuOrbPalette(
            primary = themePrimary,
            secondary = themeSecondary,
            coreLight = Color(0xFF9D5CFF).takeIf { themePrimary == Color(0xFF6C38FF) || themePrimary == Color(0xFF9D5CFF) } ?: themeSecondary,
            coreDark = Color(0xFF4C1D95).takeIf { themePrimary == Color(0xFF6C38FF) || themePrimary == Color(0xFF9D5CFF) } ?: themePrimary
        )
    }
}

/** Shared holographic orb visual used by Home and Appearance preview. */
@Composable
fun AnuStyledOrbVisual(
    orbStyle: String,
    orbColorName: String,
    assistantLabel: String,
    audioBoost: Float = 0f,
    outerSize: Dp = 240.dp,
    coreSize: Dp = 136.dp,
    useMinimalFallback: Boolean = false
) {
    val palette = anuOrbPalette(orbColorName)
    val infiniteTransition = rememberInfiniteTransition(label = "anuStyledOrb")
    val breathingGlow by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathingGlow"
    )
    val rotationDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(7200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbRotation"
    )
    val dynamicScale = breathingGlow + audioBoost.coerceIn(0f, 0.35f)

    Box(
        modifier = Modifier.size(outerSize),
        contentAlignment = Alignment.Center
    ) {
        if (useMinimalFallback) {
            Box(
                modifier = Modifier
                    .size(outerSize * 0.90f * dynamicScale)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                AnuAccent.copy(alpha = 0.28f),
                                palette.secondary.copy(alpha = 0.12f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .size(outerSize * 0.72f)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                palette.secondary.copy(alpha = 0.42f),
                                palette.primary.copy(alpha = 0.24f),
                                Color.Transparent
                            )
                        )
                    )
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val maxR = size.minDimension / 2f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.primary.copy(alpha = 0.34f),
                            palette.secondary.copy(alpha = 0.14f),
                            Color.Transparent
                        )
                    ),
                    radius = maxR * 0.92f * dynamicScale
                )

                when (orbStyle) {
                    "Anu Nova" -> {
                        val rings = listOf(0.58f, 0.71f, 0.84f)
                        rings.forEachIndexed { idx, factor ->
                            drawCircle(
                                color = palette.secondary.copy(alpha = (0.55f - idx * 0.14f).coerceAtLeast(0.15f)),
                                radius = maxR * factor * (0.94f + (dynamicScale - 0.85f) * 0.25f),
                                style = Stroke(width = (3.2f - idx * 0.7f).dp.toPx())
                            )
                        }
                    }
                    "J.A.R.V.I.S." -> {
                        rotate(rotationDeg) {
                            val rOuter = maxR * 0.82f
                            drawArc(
                                color = palette.secondary.copy(alpha = 0.85f),
                                startAngle = 0f,
                                sweepAngle = 110f,
                                useCenter = false,
                                topLeft = Offset(center.x - rOuter, center.y - rOuter),
                                size = Size(rOuter * 2f, rOuter * 2f),
                                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = palette.primary.copy(alpha = 0.85f),
                                startAngle = 180f,
                                sweepAngle = 110f,
                                useCenter = false,
                                topLeft = Offset(center.x - rOuter, center.y - rOuter),
                                size = Size(rOuter * 2f, rOuter * 2f),
                                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                        rotate(-rotationDeg * 1.3f) {
                            val rInner = maxR * 0.67f
                            drawArc(
                                color = Color.White.copy(alpha = 0.55f),
                                startAngle = 45f,
                                sweepAngle = 70f,
                                useCenter = false,
                                topLeft = Offset(center.x - rInner, center.y - rInner),
                                size = Size(rInner * 2f, rInner * 2f),
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = palette.secondary.copy(alpha = 0.7f),
                                startAngle = 225f,
                                sweepAngle = 70f,
                                useCenter = false,
                                topLeft = Offset(center.x - rInner, center.y - rInner),
                                size = Size(rInner * 2f, rInner * 2f),
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }
                    else -> { // "Anu 2047"
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    palette.secondary.copy(alpha = 0.45f),
                                    palette.primary.copy(alpha = 0.25f),
                                    Color.Transparent
                                )
                            ),
                            radius = maxR * 0.74f * (0.95f + audioBoost * 0.4f)
                        )
                        rotate(rotationDeg * 0.6f) {
                            val r = maxR * 0.72f
                            drawArc(
                                color = palette.secondary.copy(alpha = 0.5f),
                                startAngle = 0f,
                                sweepAngle = 140f,
                                useCenter = false,
                                topLeft = Offset(center.x - r, center.y - r),
                                size = Size(r * 2f, r * 2f),
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }
                }
            }
        }

        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            modifier = Modifier
                .size(coreSize)
                .shadow(
                    elevation = 16.dp,
                    shape = CircleShape,
                    ambientColor = palette.primary,
                    spotColor = palette.primary
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                palette.coreLight,
                                palette.primary,
                                palette.coreDark
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                val displayLabel = assistantLabel.trim().ifBlank { "ANU" }
                val baseFactor = (coreSize.value / 136f).coerceIn(0.55f, 1.2f)
                val initialFontSize = when {
                    displayLabel.length <= 4 -> (28f * baseFactor).sp
                    displayLabel.length <= 6 -> (22f * baseFactor).sp
                    displayLabel.length <= 9 -> (17f * baseFactor).sp
                    displayLabel.length <= 13 -> (13.5f * baseFactor).sp
                    else -> (11f * baseFactor).sp
                }
                val orbLetterSpacing = when {
                    displayLabel.length <= 4 -> (2.5f * baseFactor).sp
                    displayLabel.length <= 7 -> (1.5f * baseFactor).sp
                    else -> 0.4.sp
                }
                var fittedFontSize by remember(displayLabel, coreSize) { mutableStateOf(initialFontSize) }

                Text(
                    text = displayLabel,
                    fontSize = fittedFontSize,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    letterSpacing = orbLetterSpacing,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 10.dp),
                    onTextLayout = { layoutResult ->
                        if (layoutResult.didOverflowWidth && fittedFontSize.value > 9f) {
                            fittedFontSize = (fittedFontSize.value * 0.88f).sp
                        }
                    }
                )
            }
        }
    }
}
