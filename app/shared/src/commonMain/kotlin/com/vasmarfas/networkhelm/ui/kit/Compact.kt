package com.vasmarfas.networkhelm.ui.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize

val LocalCompact = staticCompositionLocalOf { false }

// the platform says the main input is a finger: a phone, a tablet or a foldable, whatever the width of the window
val LocalTouchScreen = staticCompositionLocalOf { false }

// how close rows, fields and bars stand
enum class UiDensity { Compact, Normal, Spacious }

val LocalUiDensity = staticCompositionLocalOf { UiDensity.Normal }

val CompactWidth = 600.dp

val CompactHeight = 480.dp

// a phone takes the compact density unless the settings choose one
fun deviceDensity(compact: Boolean, touch: Boolean): UiDensity = if (compact && touch) UiDensity.Compact else UiDensity.Normal

// the least side of what a finger presses: 48 dp on a touch screen, which Google Play asks of large screens, 40 dp in the narrow
// layout under a mouse and in the compact density, 8 dp more in the spacious one, none in the wide layout
val touchTarget: Dp?
    @Composable @ReadOnlyComposable get() {
        val density = LocalUiDensity.current
        return when {
            LocalTouchScreen.current -> when (density) {
                UiDensity.Compact -> 40.dp
                UiDensity.Normal -> 48.dp
                UiDensity.Spacious -> 56.dp
            }
            LocalCompact.current -> if (density == UiDensity.Spacious) 48.dp else 40.dp
            else -> null
        }
    }

val dense: Boolean
    @Composable @ReadOnlyComposable get() = LocalUiDensity.current == UiDensity.Compact

// a row of a menu stands a little higher than the target, save in the compact density
val menuTarget: Dp?
    @Composable @ReadOnlyComposable get() = touchTarget?.let { if (dense) it else maxOf(it, 44.dp) }

// the content learns the size of its place after a layout and changes by a recomposition. BoxWithConstraints changes its content while
// the scene measures, and a menu it takes away then closes its layer in the middle of that measure, which fails on the closed layer
@Composable
fun SizedBox(modifier: Modifier = Modifier, content: @Composable BoxScope.(DpSize) -> Unit) {
    var size by remember { mutableStateOf<DpSize?>(null) }
    val density = LocalDensity.current
    Box(modifier.onSizeChanged { size = with(density) { it.toSize().toDpSize() } }) { size?.let { content(it) } }
}
