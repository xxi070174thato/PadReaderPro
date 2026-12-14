package com.padreader.core.ocr

import android.graphics.Bitmap
import android.graphics.RectF
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrLineItem(val text: String, val boundingBox: RectF)

interface OcrEngine {
    suspend fun recognizeLines(bitmap: Bitmap): List<OcrLineItem>
}

/**
 * 逐行级离线中英文 OCR 识别器：
 * 按视觉行（Line）而非整块（TextBlock）输出，便于后续准确合并断行、保持出版物段落呼吸感并剔除顶部水印。
 */
class MlKitChineseOcrEngine : OcrEngine {
    private val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())

    override suspend fun recognizeLines(bitmap: Bitmap): List<OcrLineItem> =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { /* ML Kit task drops its result */ }
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val lines = mutableListOf<OcrLineItem>()
                    for (block in visionText.textBlocks) {
                        for (line in block.lines) {
                            val text = line.text.trim()
                            if (text.isNotEmpty()) {
                                val box = line.boundingBox?.let { RectF(it) } ?: RectF()
                                lines.add(OcrLineItem(text = text, boundingBox = box))
                            }
                        }
                    }
                    cont.resume(lines.sortedBy { it.boundingBox.top })
                }
                .addOnFailureListener { e ->
                    cont.resumeWithException(e)
                }
        }
}
