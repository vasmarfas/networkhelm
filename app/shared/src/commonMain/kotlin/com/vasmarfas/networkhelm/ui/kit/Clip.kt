package com.vasmarfas.networkhelm.ui.kit

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.Clipboard

internal val KeyEvent.isShiftInsert: Boolean
    get() = (key == Key.Insert || key == Key.NumPadInsert) && isShiftPressed && !isAltPressed && !isCtrlPressed && !isMetaPressed

// reading may throw where the system refuses it, as a browser without the permission does
internal expect suspend fun Clipboard.readText(): String?

internal expect suspend fun Clipboard.writeText(text: String)
