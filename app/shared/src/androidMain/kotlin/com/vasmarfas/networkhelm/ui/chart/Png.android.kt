package com.vasmarfas.networkhelm.ui.chart

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.ByteArrayOutputStream

internal actual fun pngOf(picture: ImageBitmap): ByteArray? =
    ByteArrayOutputStream().let { out -> if (picture.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null }
