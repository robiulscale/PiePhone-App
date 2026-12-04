package com.example.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val DarkGlassBorderBrush: Brush = Brush.linearGradient(
    listOf(
        Color.White.copy(alpha = 0.28f),
        Color.White.copy(alpha = 0.08f),
        Color(0xFF60A5FA).copy(alpha = 0.14f)
    )
)

private val LightGlassBorderBrush: Brush = Brush.linearGradient(
    listOf(
        Color.White.copy(alpha = 0.95f),
        Color.White.copy(alpha = 0.48f),
        Color(0xFF94A3B8).copy(alpha = 0.26f)
    )
)

private val DarkDefaultBackdropColors = listOf(
    Color(0xFF050814),
    Color(0xFF0A1226),
    Color(0xFF090F20)
)

private val DarkCallBackdropColors = listOf(
    Color(0xFF060B17),
    Color(0xFF0D1B2E),
    Color(0xFF102A3A),
    Color(0xFF131833)
)

private val LightDefaultBackdropColors = listOf(
    Color(0xFFE8F1FF),
    Color(0xFFF4F7FE),
    Color(0xFFECEFFD)
)

private val LightCallBackdropColors = listOf(
    Color(0xFFDCEBFF),
    Color(0xFFE7F5F2),
    Color(0xFFEAE8FF),
    Color(0xFFF3F7FF)
)

private val DarkOrb1Colors = listOf(Color(0xFF2563EB).copy(alpha = 0.28f), Color.Transparent)
private val LightOrb1Colors = listOf(Color(0xFF60A5FA).copy(alpha = 0.30f), Color.Transparent)
private val DarkOrb2Colors = listOf(Color(0xFF06B6D4).copy(alpha = 0.19f), Color.Transparent)
private val LightOrb2Colors = listOf(Color(0xFF34D399).copy(alpha = 0.22f), Color.Transparent)
private val DarkOrb3Colors = listOf(Color(0xFF6366F1).copy(alpha = 0.22f), Color.Transparent)
private val LightOrb3Colors = listOf(Color(0xFFA78BFA).copy(alpha = 0.20f), Color.Transparent)

private val TopOnlyCardShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
private val BottomOnlyCardShape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
private val AllRoundedCardShape = RoundedCornerShape(24.dp)

/**
 * Adaptive iOS-style frosted ambient atmosphere drawn behind all transparent glass panels.
 * Cached with drawWithCache so gradient shaders are built once per size/theme change.
 */
@Composable
fun LiquidGlassBackdrop(
    modifier: Modifier = Modifier,
    isCallAtmosphere: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = LocalIsDarkTheme.current

    val baseColors = when {
        isDark && isCallAtmosphere -> DarkCallBackdropColors
        isDark -> DarkDefaultBackdropColors
        isCallAtmosphere -> LightCallBackdropColors
        else -> LightDefaultBackdropColors
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val bgBrush = Brush.verticalGradient(baseColors)
                val minDim = size.minDimension.coerceAtLeast(1f)
                val orb1Center = Offset(size.width * 0.16f, size.height * 0.14f)
                val orb1Radius = minDim * 0.72f
                val orb1Brush = Brush.radialGradient(
                    colors = if (isDark) DarkOrb1Colors else LightOrb1Colors,
                    center = orb1Center,
                    radius = orb1Radius
                )

                val orb2Center = Offset(size.width * 0.86f, size.height * 0.36f)
                val orb2Radius = minDim * 0.65f
                val orb2Brush = Brush.radialGradient(
                    colors = if (isDark) DarkOrb2Colors else LightOrb2Colors,
                    center = orb2Center,
                    radius = orb2Radius
                )

                val orb3Center = Offset(size.width * 0.30f, size.height * 0.82f)
                val orb3Radius = minDim * 0.70f
                val orb3Brush = Brush.radialGradient(
                    colors = if (isDark) DarkOrb3Colors else LightOrb3Colors,
                    center = orb3Center,
                    radius = orb3Radius
                )

                onDrawBehind {
                    drawRect(brush = bgBrush)
                    drawCircle(brush = orb1Brush, center = orb1Center, radius = orb1Radius)
                    drawCircle(brush = orb2Brush, center = orb2Center, radius = orb2Radius)
                    drawCircle(brush = orb3Brush, center = orb3Center, radius = orb3Radius)
                }
            },
        content = content
    )
}

@Composable
fun glassContainerColor(elevated: Boolean = false, alphaBoost: Float = 0f): Color {
    val isDark = LocalIsDarkTheme.current
    return if (isDark) {
        val baseAlpha = (if (elevated) 0.84f else 0.60f) + alphaBoost
        Color(0xFF141E33).copy(alpha = baseAlpha.coerceIn(0f, 0.96f))
    } else {
        val baseAlpha = (if (elevated) 0.84f else 0.66f) + alphaBoost
        Color.White.copy(alpha = baseAlpha.coerceIn(0f, 0.96f))
    }
}

@Composable
fun glassBorderBrush(): Brush {
    return if (LocalIsDarkTheme.current) DarkGlassBorderBrush else LightGlassBorderBrush
}

@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    elevated: Boolean = false,
    accentOverlay: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val container = accentOverlay ?: glassContainerColor(elevated = elevated)
    val borderBrush = glassBorderBrush()

    Surface(
        modifier = modifier.then(
            if (onClick != null) {
                Modifier.clickable(onClick = onClick)
            } else {
                Modifier
            }
        ),
        shape = shape,
        color = container,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, borderBrush),
        shadowElevation = 0.dp
    ) {
        Column(content = content)
    }
}

/**
 * Lightweight virtualized row container used inside LazyColumns so each item is recycled
 * independently while still appearing as a single continuous frosted iOS glass group card.
 */
@Composable
fun GroupedGlassItemBox(
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = when {
        isFirst && isLast -> AllRoundedCardShape
        isFirst -> TopOnlyCardShape
        isLast -> BottomOnlyCardShape
        else -> RectangleShape
    }
    val container = glassContainerColor(elevated = false)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(shape)
                .background(container)
                .border(
                    width = 0.8.dp,
                    color = if (LocalIsDarkTheme.current) {
                        Color.White.copy(alpha = 0.16f)
                    } else {
                        Color.White.copy(alpha = 0.72f)
                    },
                    shape = shape
                ),
            content = content
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiquidGlassCircleButton(
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    fillColor: Color? = null,
    elevated: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    val resolvedFill = fillColor ?: if (isDark) {
        Color.White.copy(alpha = if (elevated) 0.20f else 0.14f)
    } else {
        Color.White.copy(alpha = if (elevated) 0.78f else 0.56f)
    }
    val interactionSource = remember { MutableInteractionSource() }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(resolvedFill, CircleShape)
                .border(BorderStroke(1.dp, glassBorderBrush()), CircleShape)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true),
                    onClick = onClick,
                    onLongClick = onLongClick
                ),
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

data class GlassNavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val badgeCount: Int = 0
)

@Composable
fun LiquidGlassFloatingNavBar(
    destinations: List<GlassNavDestination>,
    currentRoute: String,
    onSelectTab: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val dockContainer = if (isDark) {
        Color(0xFF131B2E).copy(alpha = 0.80f)
    } else {
        Color.White.copy(alpha = 0.80f)
    }
    val activePillColor = if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color(0xFF007AFF).copy(alpha = 0.12f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .height(64.dp),
            shape = RoundedCornerShape(32.dp),
            color = dockContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, glassBorderBrush()),
            shadowElevation = if (isDark) 2.dp else 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                destinations.forEach { dest ->
                    val selected = currentRoute == dest.route
                    val contentColor = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(26.dp))
                            .background(if (selected) activePillColor else Color.Transparent)
                            .then(
                                if (selected) {
                                    Modifier.border(
                                        BorderStroke(
                                            0.8.dp,
                                            if (isDark) Color.White.copy(alpha = 0.22f)
                                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                        ),
                                        RoundedCornerShape(26.dp)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clickable { onSelectTab(dest.route) }
                            .testTag("nav_${dest.route}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = dest.label,
                                    tint = contentColor,
                                    modifier = Modifier.size(21.dp)
                                )
                                if (dest.badgeCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(CoralDanger)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = dest.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = PlusJakartaSans,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = contentColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
