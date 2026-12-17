package com.micaelsan.acabei.ui.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.micaelsan.acabei.util.AcabeiUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

// QR de foto não precisa de mais que isso; limita a memória de fotos grandes
private const val MAX_DIMENSION = 2560

// entre os QRs lidos, prefere o que já é um link de pareamento do Acabei
fun preferredRaw(raws: List<String>): String? =
    raws.firstOrNull { AcabeiUrls.parsePairing(it) != null } ?: raws.firstOrNull()

// menor potência de 2 que deixa o maior lado dentro do limite
fun sampleSizeFor(width: Int, height: Int): Int {
    val maxDim = maxOf(width, height)
    if (maxDim <= 0) return 1
    var sample = 1
    while (maxDim / sample > MAX_DIMENSION) sample *= 2
    return sample
}

data class Tile(val left: Int, val top: Int, val width: Int, val height: Int)

// 4 quadrantes com sobreposição: QR pequeno num canto/meio da foto ganha
// resolução efetiva quando o ML Kit analisa cada pedaço separadamente
fun gridTiles(width: Int, height: Int): List<Tile> {
    if (width <= 0 || height <= 0) return emptyList()
    if (width < 2 || height < 2) return listOf(Tile(0, 0, width, height))
    val tileWidth = minOf(width, width / 2 + width / 5)
    val tileHeight = minOf(height, height / 2 + height / 5)
    val lefts = listOf(0, width - tileWidth).distinct()
    val tops = listOf(0, height - tileHeight).distinct()
    return tops.flatMap { top ->
        lefts.map { left -> Tile(left, top, tileWidth, tileHeight) }
    }
}

// lê um QR de uma imagem da galeria com um scanner próprio (não disputa com
// o analisador da câmera) e tenta várias abordagens antes de desistir
suspend fun readQrFromImage(context: Context, uri: Uri): String? =
    withContext(Dispatchers.IO) {
        val bitmap = decode(context, uri) ?: return@withContext null
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build(),
        )
        var fallback: String? = null
        fun accept(attempt: ScanAttempt): String? {
            if (attempt.fallbackRaw != null && fallback == null) fallback = attempt.fallbackRaw
            return attempt.pairingRaw
        }
        try {
            // 1. imagem inteira (EXIF já corrigido no decode)
            accept(scanCandidate(scanner, bitmap))?.let { return@withContext it }

            // 2. giros de 90/180/270: fotos antigas ou capturas rotacionadas
            for (degrees in listOf(90, 180, 270)) {
                val rotated = rotate(bitmap, degrees) ?: continue
                try {
                    accept(scanCandidate(scanner, rotated))?.let { return@withContext it }
                } finally {
                    if (rotated !== bitmap && !rotated.isRecycled) rotated.recycle()
                }
            }

            // 3. quadrantes: QR pequeno no canto ou no meio da foto
            for (tile in gridTiles(bitmap.width, bitmap.height)) {
                if (tile.width == bitmap.width && tile.height == bitmap.height) continue
                val crop = runCatching {
                    Bitmap.createBitmap(bitmap, tile.left, tile.top, tile.width, tile.height)
                }.getOrNull() ?: continue
                try {
                    accept(scanCandidate(scanner, crop))?.let { return@withContext it }
                } finally {
                    if (crop !== bitmap && !crop.isRecycled) crop.recycle()
                }
            }

            fallback
        } finally {
            runCatching { scanner.close() }
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

private data class ScanAttempt(val pairingRaw: String?, val fallbackRaw: String?)

private suspend fun scanCandidate(
    scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    bitmap: Bitmap,
): ScanAttempt {
    val raws = scanner.process(InputImage.fromBitmap(bitmap, 0))
        .await()
        .mapNotNull { it.rawValue }
    val preferred = preferredRaw(raws)
    return if (preferred != null && AcabeiUrls.parsePairing(preferred) != null) {
        ScanAttempt(pairingRaw = preferred, fallbackRaw = null)
    } else {
        ScanAttempt(pairingRaw = null, fallbackRaw = preferred)
    }
}

private fun rotate(bitmap: Bitmap, degrees: Int): Bitmap? = runCatching {
    val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
    Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}.getOrNull()

private fun decode(context: Context, uri: Uri): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val decoded = runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val maxDim = maxOf(info.size.width, info.size.height)
                if (maxDim > MAX_DIMENSION) {
                    decoder.setTargetSampleSize(sampleSizeFor(info.size.width, info.size.height))
                }
                // bitmap de software: leitura de pixel garantida pro ML Kit;
                // o ImageDecoder já aplica a rotação de EXIF da foto
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()
        if (decoded != null) return ensureArgb(decoded)
    }
    return decodeWithFactory(context, uri)
}

private fun decodeWithFactory(context: Context, uri: Uri): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight)
    }
    val bitmap = runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }.getOrNull() ?: return null
    // Android 8.x / fallback: BitmapFactory não aplica EXIF, então fotos
    // tiradas em retrato podem vir de lado; corrige pela orientação do arquivo
    val orientation = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
    return ensureArgb(applyExif(bitmap, orientation))
}

// ML Kit espera bitmap de software ARGB_8888; fotos HDR/HEIF podem vir em
// RGBA_F16 ou RGB_565 e falhavam antes mesmo de analisar
private fun ensureArgb(bitmap: Bitmap): Bitmap {
    if (bitmap.config == Bitmap.Config.ARGB_8888) return bitmap
    val copy = runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
    if (copy == null) return bitmap
    bitmap.recycle()
    return copy
}

private fun applyExif(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        else -> return bitmap
    }
    return runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
}
