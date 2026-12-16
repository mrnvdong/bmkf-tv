package com.bmkf.tv.ui.components

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import coil.size.Size

// Balanced sizes for crisp 1080p Apple TV artwork while staying ultra-lean on 2 GB RAM TV boxes (RGB_565 HW bitmaps)
private val POSTER_SIZE = Size(260, 390)
private val THUMB_SIZE = Size(440, 248)
private val BACKDROP_SIZE = Size(1280, 720)
private val LOGO_SIZE = Size(128, 128)

@Composable
fun rememberPosterRequest(url: String): ImageRequest {
    val context = LocalContext.current
    return remember(url) {
        ImageRequest.Builder(context)
            .data(url)
            .size(POSTER_SIZE)
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(160)
            .build()
    }
}

@Composable
fun rememberThumbRequest(url: String): ImageRequest {
    val context = LocalContext.current
    return remember(url) {
        ImageRequest.Builder(context)
            .data(url)
            .size(THUMB_SIZE)
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(180)
            .build()
    }
}

@Composable
fun rememberBackdropRequest(url: String): ImageRequest {
    val context = LocalContext.current
    return remember(url) {
        ImageRequest.Builder(context)
            .data(url)
            .size(BACKDROP_SIZE)
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(260)
            .build()
    }
}

@Composable
fun rememberChannelLogoRequest(url: String): ImageRequest {
    val context = LocalContext.current
    return remember(url) {
        ImageRequest.Builder(context)
            .data(url)
            .size(LOGO_SIZE)
            .scale(Scale.FIT)
            .precision(Precision.INEXACT)
            .bitmapConfig(Bitmap.Config.ARGB_8888)
            .allowHardware(true)
            .crossfade(100)
            .build()
    }
}
