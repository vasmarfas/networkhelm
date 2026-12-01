package com.vasmarfas.networkhelm.ui.kit

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Rect

// a fold or hinge that parts the window, in pixels of the window. Half open, an upright one makes a book and one lying across a
// table: the app keeps what it shows off the fold and puts the controls on the lower half
@Immutable
data class Fold(val bounds: Rect, val vertical: Boolean, val halfOpened: Boolean)

val LocalFold = compositionLocalOf<Fold?> { null }
