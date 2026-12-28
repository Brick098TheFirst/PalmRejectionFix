package dev.brick.opensung.capture

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit

/**
 * Reads an equation for Math Solver.
 *
 * Two independent on-device paths are used, because the input can be either ink or a
 * raster screenshot:
 *
 *  1. **Digital Ink Recognition** — sends the actual pen strokes (not a bitmap), so
 *     handwriting with tight/overlapping symbols has the best chance.
 *  2. **Text Recognition v2** — OCR over a tightly cropped, high-contrast bitmap of the
 *     equation for screenshots / Screen Write notes where stroke history is unavailable,
 *     and as a fallback when no ink model is downloaded.
 *
 * Everything runs offline on the device. Digital Ink models must be downloaded once
 * (about 20 MB for English); Text Recognition v2 works immediately. On a de-Googled ROM
 * without Play Services the ML Kit tasks fail cleanly and the caller can still type an
 * equation.
 */
object MathScanner {
    sealed class Read {
        data class Text(val text: String, val source: String) : Read()
        data class NeedModel(val languageTag: String) : Read()
        data class Failed(val reason: String) : Read()
    }

    private const val DEFAULT_MODEL = "en-US"

    /** Recognise [marks] with Digital Ink if a model is present; returns candidates in order. */
    fun recogniseInk(marks: List<CaptureCanvasView.Mark>, languageTag: String = DEFAULT_MODEL): List<String> {
        val usable = marks.filter { !it.eraser && it.points.size >= 2 }
        if (usable.isEmpty()) return emptyList()
        return try {
            val identifier = DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag)
                ?: DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag.substringBefore('-'))
                ?: return emptyList()
            val model = DigitalInkRecognitionModel.builder(identifier).build()
            val manager = RemoteModelManager.getInstance()
            if (!Tasks.await(manager.isModelDownloaded(model), 1200, TimeUnit.MILLISECONDS)) return emptyList()
            val recognizer = DigitalInkRecognition.getClient(
                DigitalInkRecognizerOptions.builder(model).build(),
            )
            val ink = toInk(usable)
            // Digital Ink expects strokes in left-to-right writing order; a student often
            // writes "=" last, which is fine, but a lasso selection can arrive reversed.
            val bounds = inkBounds(usable)
            val w = (bounds.right - bounds.left).coerceAtLeast(1f)
            val h = (bounds.bottom - bounds.top).coerceAtLeast(1f)
            val context = RecognitionContext.builder()
                .setWritingArea(WritingArea(w, h * 0.72f))
                .build()
            val result = Tasks.await(recognizer.recognize(ink, context), 5000, TimeUnit.MILLISECONDS)
            result.candidates.map { it.text }.filter { it.isNotBlank() }.distinct()
        } catch (t: Throwable) {
            emptyList()
        }
    }

    /**
     * Whether the model needed by [recogniseInk] is already on the device. This call is
     * fast and never touches the network.
     */
    fun isInkModelReady(languageTag: String = DEFAULT_MODEL): Boolean {
        return try {
            val identifier = DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag)
                ?: DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag.substringBefore('-'))
                ?: return false
            val model = DigitalInkRecognitionModel.builder(identifier).build()
            Tasks.await(RemoteModelManager.getInstance().isModelDownloaded(model), 900, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * Make sure the English Digital Ink model is available. Returns true once it is
     * ready; does not throw when the network is absent.
     */
    fun ensureInkModel(languageTag: String = DEFAULT_MODEL): Boolean {
        return try {
            val identifier = DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag)
                ?: DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag.substringBefore('-'))
                ?: return false
            val model = DigitalInkRecognitionModel.builder(identifier).build()
            val manager = RemoteModelManager.getInstance()
            if (Tasks.await(manager.isModelDownloaded(model), 900, TimeUnit.MILLISECONDS)) return true
            val conditions = DownloadConditions.Builder().requireWifi().build()
            Tasks.await(manager.download(model, conditions), 30_000, TimeUnit.MILLISECONDS)
            true
        } catch (t: Throwable) {
            // Wi-Fi-only can fail on a metered connection; try without the constraint.
            try {
                val identifier = DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag)
                    ?: return false
                val model = DigitalInkRecognitionModel.builder(identifier).build()
                Tasks.await(
                    RemoteModelManager.getInstance().download(
                        model,
                        DownloadConditions.Builder().build(),
                    ),
                    30_000,
                    TimeUnit.MILLISECONDS,
                )
                true
            } catch (t2: Throwable) {
                false
            }
        }
    }

    /** OCR a bitmap region containing the equation. */
    fun recogniseBitmap(bitmap: Bitmap): List<String> {
        return try {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val result = Tasks.await(
                recognizer.process(InputImage.fromBitmap(bitmap, 0)),
                5000,
                TimeUnit.MILLISECONDS,
            )
            val lines = result.textBlocks.flatMap { block -> block.lines.map { it.text } }
            (listOf(result.text) + lines)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun toInk(marks: List<CaptureCanvasView.Mark>): Ink {
        val builder = Ink.builder()
        for (mark in marks) {
            val stroke = Ink.Stroke.builder()
            mark.points.forEachIndexed { index, p ->
                stroke.addPoint(Ink.Point.create(p.x, p.y, index.toLong()))
            }
            builder.addStroke(stroke.build())
        }
        return builder.build()
    }

    private fun inkBounds(marks: List<CaptureCanvasView.Mark>): android.graphics.RectF {
        val out = android.graphics.RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (mark in marks) {
            for (p in mark.points) out.union(p.x, p.y)
        }
        if (out.left > out.right) out.set(0f, 0f, 1f, 1f)
        return out
    }
}
