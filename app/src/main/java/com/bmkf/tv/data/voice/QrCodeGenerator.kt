package com.bmkf.tv.data.voice

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

object QrCodeGenerator {

    private var cachedText: String? = null
    private var cachedBitmap: ImageBitmap? = null

    fun generate(text: String, sizePx: Int = 180): ImageBitmap? {
        if (text.isBlank()) return null
        if (text == cachedText && cachedBitmap != null) return cachedBitmap
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
            bmp.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            val img = bmp.asImageBitmap()
            cachedText = text
            cachedBitmap = img
            img
        }.getOrNull()
    }
}
