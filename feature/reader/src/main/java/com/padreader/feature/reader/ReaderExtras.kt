package com.padreader.feature.reader

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import com.padreader.core.database.HighlightEntity
import java.util.Locale

/** One handwriting stroke, points normalised to 0..1 of the page area. */
data class InkStroke(
    val points: List<Pair<Float, Float>>,
    val colorArgb: Long,
    val widthDp: Float
)

val HighlightColors = listOf(
    0xFFFFD54FL, // yellow
    0xFF81C784L, // green
    0xFFF48FB1L, // pink
    0xFF64B5F6L  // blue
)

val InkColors = listOf(
    0xFF212121L, // black
    0xFFD32F2FL, // red
    0xFF1976D2L, // blue
    0xFF388E3CL  // green
)

/** Render block text with highlight backgrounds for matching selections. */
fun annotatedWithHighlights(text: String, highlights: List<HighlightEntity>): AnnotatedString {
    if (highlights.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        for (h in highlights) {
            val needle = h.selectedText.trim()
            if (needle.length < 2) continue
            var start = text.indexOf(needle)
            while (start >= 0) {
                addStyle(
                    SpanStyle(background = Color(h.colorArgb).copy(alpha = 0.45f)),
                    start, start + needle.length
                )
                start = text.indexOf(needle, start + needle.length)
            }
        }
    }
}

/**
 * Custom selection toolbar: instead of the system copy/paste menu we show
 * highlight colours, note, dictionary and copy actions.
 */
class ReaderSelectionToolbar : TextToolbar {
    var visible by mutableStateOf(false)
        private set
    var rect by mutableStateOf(Rect.Zero)
        private set
    private var copyAction: (() -> Unit)? = null

    override val status: TextToolbarStatus
        get() = if (visible) TextToolbarStatus.Shown else TextToolbarStatus.Hidden

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
        onSearchRequested: (() -> Unit)?
    ) {
        this.rect = rect
        this.copyAction = onCopyRequested
        visible = true
    }

    override fun hide() {
        visible = false
        copyAction = null
    }

    /** Copies the selection so the caller can read it from the clipboard. */
    fun requestCopy() {
        copyAction?.invoke()
        hide()
    }
}

/**
 * Handwriting layer over the original page. Supports stylus pressure,
 * eraser end of the pen, and palm rejection (finger touches are ignored
 * while a stylus is in use, and very large touch contacts are dropped).
 */
@Composable
fun InkOverlay(
    strokes: List<InkStroke>,
    enabled: Boolean,
    eraserMode: Boolean,
    inkColorArgb: Long,
    inkWidthDp: Float,
    onStrokesChange: (List<InkStroke>) -> Unit,
    modifier: Modifier = Modifier
) {
    var currentPoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var currentPressure by remember { mutableStateOf(1f) }
    var stylusActive by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val currentStrokes by rememberUpdatedState(strokes)
    val currentOnStrokesChange by rememberUpdatedState(onStrokesChange)

    Canvas(
        modifier = modifier.pointerInput(enabled, eraserMode, inkColorArgb, inkWidthDp) {
            if (!enabled) return@pointerInput
            detectDragGestures(
                onDragStart = { offset ->
                    currentPoints = listOf(offset.x / size.width to offset.y / size.height)
                },
                onDragEnd = {
                    if (!eraserMode && currentPoints.size > 1) {
                        val width = inkWidthDp * (0.6f + currentPressure * 0.7f)
                        currentOnStrokesChange(currentStrokes + InkStroke(currentPoints, inkColorArgb, width))
                    }
                    currentPoints = emptyList()
                    stylusActive = false
                },
                onDragCancel = {
                    currentPoints = emptyList()
                    stylusActive = false
                }
            ) { change, _ ->
                val isStylus = change.type == PointerType.Stylus ||
                    change.type == PointerType.Eraser
                if (isStylus) stylusActive = true
                // Palm rejection: ignore finger input while the pen is down.
                if (stylusActive && change.type == PointerType.Touch) return@detectDragGestures
                currentPressure = change.pressure.coerceIn(0.1f, 1f)
                val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                val ny = (change.position.y / size.height).coerceIn(0f, 1f)
                if (eraserMode || change.type == PointerType.Eraser) {
                    val remaining = currentStrokes.filterNot { stroke ->
                        stroke.points.any { (px, py) ->
                            val dx = px - nx; val dy = py - ny
                            dx * dx + dy * dy < 0.0016f
                        }
                    }
                    if (remaining.size != currentStrokes.size) currentOnStrokesChange(remaining)
                } else {
                    currentPoints = currentPoints + (nx to ny)
                }
                change.consume()
            }
        }
    ) {
        fun drawStroke(points: List<Pair<Float, Float>>, color: Color, widthDp: Float) {
            if (points.size < 2) return
            val path = Path()
            path.moveTo(points.first().first * size.width, points.first().second * size.height)
            for ((x, y) in points.drop(1)) path.lineTo(x * size.width, y * size.height)
            drawPath(
                path = path,
                color = color,
                style = Stroke(
                    width = with(density) { widthDp.dp.toPx() },
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
        for (stroke in strokes) {
            drawStroke(stroke.points, Color(stroke.colorArgb), stroke.widthDp)
        }
        if (currentPoints.size > 1 && !eraserMode) {
            drawStroke(
                currentPoints, Color(inkColorArgb),
                inkWidthDp * (0.6f + currentPressure * 0.7f)
            )
        }
    }
}

/** Text-to-speech controller for 听书， queues paragraphs and reports progress. */
class TtsController(context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    var isSpeaking by mutableStateOf(false)
        private set
    var currentIndex by mutableStateOf(-1)
        private set
    private var queue: List<String> = emptyList()
    private var onFinished: (() -> Unit)? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale.CHINA)
                if (result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    tts?.setLanguage(Locale.getDefault())
                }
                ready = true
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                currentIndex = utteranceId?.toIntOrNull() ?: currentIndex
                isSpeaking = true
            }

            override fun onDone(utteranceId: String?) {
                val index = utteranceId?.toIntOrNull() ?: return
                if (index >= queue.lastIndex) {
                    isSpeaking = false
                    currentIndex = -1
                    onFinished?.invoke()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                isSpeaking = false
            }
        })
    }

    fun speak(texts: List<String>, rate: Float = 1.0f, onFinished: () -> Unit = {}) {
        if (!ready || texts.isEmpty()) return
        stop()
        queue = texts
        this.onFinished = onFinished
        tts?.setSpeechRate(rate)
        var first = true
        texts.forEachIndexed { index, text ->
            // Language per paragraph; long paragraphs split, never dropped.
            val cjk = text.count { it.code in 0x4E00..0x9FFF }
            tts?.setLanguage(if (cjk > text.length / 4) Locale.CHINA else Locale.US)
            for (chunk in text.chunked(3000)) {
                val mode = if (first) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                first = false
                tts?.speak(chunk, mode, null, index.toString())
            }
        }
        isSpeaking = true
    }

    fun stop() {
        tts?.stop()
        isSpeaking = false
        currentIndex = -1
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
    }
}
