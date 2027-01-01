package com.slowsole.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.vector.ImageVector
import com.slowsole.app.SlowSoleTab

val SlowForestBackground = Color(0xFF101813)
val SlowForestHeader = Color(0xFF151F19)
val SlowForestSurface = Color(0xFF1A2920)
val SlowForestSurfaceHigh = Color(0xFF21352A)
val SlowForestBorder = Color(0xFF526858)
val SlowForestCream = Color(0xFFF0EBDD)
val SlowForestSage = Color(0xFFA8B6A8)
val SlowForestGold = Color(0xFFD8B86A)
val SlowForestGoldBright = Color(0xFFE9CF8A)
val SlowForestGreen = Color(0xFF78A682)

fun Modifier.slowGlass(
    shape: RoundedCornerShape = RoundedCornerShape(22.dp),
    accent: Color? = null,
    elevated: Boolean = false
): Modifier = composed {
    val colors = slowSoleColors
    val edge = accent ?: colors.primary
    this
        .shadow(if (elevated) 7.dp else 2.dp, shape)
        .clip(shape)
        .background(
            Brush.verticalGradient(
                colors = listOf(
                    colors.surface.copy(alpha = 0.97f),
                    colors.surface.copy(alpha = 0.94f),
                    colors.background.copy(alpha = 0.94f)
                )
            ),
            shape
        )
        .border(0.8.dp, edge.copy(alpha = 0.42f), shape)
        .drawBehind {
            drawLine(
                color = colors.onSurface.copy(alpha = 0.10f),
                start = Offset(18.dp.toPx(), 1.dp.toPx()),
                end = Offset((size.width - 18.dp.toPx()).coerceAtLeast(18.dp.toPx()), 1.dp.toPx()),
                strokeWidth = 1.dp.toPx()
            )
        }
}

@Composable
fun SlowSoleTopBar(
    title: String,
    onHome: () -> Unit,
    onOpenBackroom: () -> Unit,
    onOpenSettings: () -> Unit,
    backroom: Boolean = false
) {
    val colors = slowSoleColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .slowGlass(CircleShapeAsRounded, accent = colors.primary, elevated = true)
                    .combinedClickable(onClick = onHome, onLongClick = onOpenBackroom),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Speed, contentDescription = "SlowSole. Lang drücken für Backroom", tint = colors.primary, modifier = Modifier.size(25.dp))
            }
            Spacer(Modifier.width(12.dp))
            AnimatedContent(
                targetState = title,
                transitionSpec = {
                    (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(210, easing = FastOutSlowInEasing)) { -it / 3 } + fadeOut(tween(170)))
                },
                label = "slowsole-header-title",
                modifier = Modifier.weight(1f)
            ) { target ->
                Column {
                    Text(target, color = colors.onBackground, fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!backroom) Text("SLOWSOLE", color = colors.onBackground.copy(alpha = 0.62f), fontSize = 9.sp, lineHeight = 12.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(46.dp)) {
                Icon(Icons.Default.Settings, contentDescription = "Optionen", tint = colors.primary, modifier = Modifier.size(23.dp))
            }
        }
        Spacer(
            Modifier.fillMaxWidth().height(1.dp).background(
                Brush.horizontalGradient(listOf(Color.Transparent, colors.secondary.copy(alpha = 0.42f), colors.primary.copy(alpha = 0.48f), Color.Transparent))
            )
        )
    }
}

@Composable
fun SlowSoleBottomBar(
    tabs: List<SlowSoleTab>,
    selectedTab: SlowSoleTab,
    onSelect: (SlowSoleTab) -> Unit
) {
    val colors = slowSoleColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background)
            .drawBehind { drawLine(colors.surfaceBorder.copy(alpha = 0.55f), Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .navigationBarsPadding()
            .padding(start = 4.dp, end = 4.dp, top = 5.dp, bottom = 3.dp)
    ) {
        Row(horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { tab ->
                val active = tab == selectedTab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 3.dp)
                        .height(56.dp)
                        .then(if (active) Modifier.slowGlass(RoundedCornerShape(14.dp), accent = colors.primary) else Modifier.clip(RoundedCornerShape(14.dp)))
                        .semantics { selected = active }
                        .clickable(role = Role.Tab, onClick = { onSelect(tab) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(tab.icon, contentDescription = tab.labelDe, tint = if (active) colors.primary else colors.onBackground.copy(alpha = 0.66f), modifier = Modifier.size(21.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(tab.labelDe, color = if (active) colors.primary else colors.onBackground.copy(alpha = 0.66f), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                }
            }
        }
    }
}

private val CircleShapeAsRounded = RoundedCornerShape(50)
