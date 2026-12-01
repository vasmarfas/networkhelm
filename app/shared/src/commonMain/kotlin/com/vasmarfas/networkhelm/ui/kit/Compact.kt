package com.vasmarfas.networkhelm.ui.kit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val LocalCompact = staticCompositionLocalOf { false }

// the platform says the main input is a finger: a phone, a tablet or a foldable, whatever the width of the window
val LocalTouchScreen = staticCompositionLocalOf { false }

val CompactWidth = 600.dp

val CompactHeight = 480.dp

// the least side of what a finger presses: 48 dp on a touch screen, which Google Play asks of large screens, 40 dp in the narrow
// layout under a mouse, none in the wide one
val touchTarget: Dp?
    @Composable @ReadOnlyComposable get() = when {
        LocalTouchScreen.current -> 48.dp
        LocalCompact.current -> 40.dp
        else -> null
    }
