package com.micaelsan.acabei.ui.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.common.InputImage
import com.micaelsan.acabei.util.AcabeiUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

// QR de foto não precisa de mais que isso; limita a memória de fotos grandes
private const val MAX_DIMENSION = 2048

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

// lê um QR de uma imagem da galeria com o mesmo scanner da câmera
suspend fun readQrFromImage(context: Context, uri: Uri, scanner: BarcodeScanner): String? =
    withContext(Dispatchers.IO) {
        val bitmap = decode(context, uri) ?: return@withContext null
        val barcodes = runCatching {
            scanner.process(InputImage.fromBitmap(bitmap, 0)).await()
        }.getOrDefault(emptyList())
        preferredRaw(barcodes.mapNotNull { it.rawValue })
    }

private fun decode(context: Context, uri: Uri): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return runCatching {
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
    }
    // Android 8.x: BitmapFactory não corrige EXIF — fotos tiradas em retrato
    // podem vir de lado; capturas de tela e reencaminhamentos funcionam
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
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }.getOrNull()
}
