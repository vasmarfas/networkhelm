package com.vasmarfas.networkhelm.ui.kit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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
