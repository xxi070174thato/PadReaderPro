package com.padreader.core.ocr

import android.graphics.Bitmap
import android.graphics.RectF
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.PriorityBlockingQueue

data class OcrTextBlock(val text: String, val boundingBox: RectF, val confidence: Float)
interface BackgroundOcrEngine { suspend fun recognize(bitmap: Bitmap): List<OcrTextBlock> }

class BackgroundOcrScheduler(private val engine: BackgroundOcrEngine, private val scope: CoroutineScope) {
    private data class OcrTask(val pageIndex: Int, val distance: Int, val bitmapProvider: suspend () -> Bitmap) : Comparable<OcrTask> {
        override fun compareTo(other: OcrTask): Int = distance.compareTo(other.distance)
    }
    private val queue = PriorityBlockingQueue<OcrTask>()
    private var workerJob: Job? = null

    fun enqueueAroundPage(currentPage: Int, targetPage: Int, bitmapProvider: suspend () -> Bitmap, onResult: (Int, List<OcrTextBlock>) -> Unit) {
        val distance = kotlin.math.abs(targetPage - currentPage)
        if (distance > 5) return
        queue.offer(OcrTask(targetPage, distance, bitmapProvider))
        if (workerJob?.isActive != true) {
            workerJob = scope.launch(Dispatchers.Default) {
                while (true) {
                    val task = queue.poll() ?: break
                    onResult(task.pageIndex, engine.recognize(task.bitmapProvider()))
                }
            }
        }
    }
}
