package app.homepaper.prototype.data.ocr

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import app.homepaper.prototype.domain.parser.OcrBlockToken
import app.homepaper.prototype.domain.parser.OcrBox
import app.homepaper.prototype.domain.parser.OcrElementToken
import app.homepaper.prototype.domain.parser.OcrLineToken
import app.homepaper.prototype.domain.parser.OcrPageLayout
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrPageResult(
    val pageNumber: Int,
    val imagePath: String,
    val text: String,
    val layout: OcrPageLayout,
)

data class OcrBatchResult(
    val pages: List<OcrPageResult>,
    val layouts: List<OcrPageLayout>,
    val combinedFullText: String,
)

/**
 * On-device Japanese OCR powered by ML Kit Text Recognition v2 Japanese.
 * Extracts full text PLUS block / line / element strings, normalized bounding boxes, and confidences
 * entirely on-device with zero external network transmission.
 */
class JapaneseOcrService {

    suspend fun recognizePages(
        context: Context,
        imagePaths: List<String>,
        onPageProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> },
    ): OcrBatchResult = withContext(Dispatchers.IO) {
        val recognizer = TextRecognition.getClient(
            JapaneseTextRecognizerOptions.Builder().build()
        )
        try {
            val pageResults = mutableListOf<OcrPageResult>()
            imagePaths.forEachIndexed { index, path ->
                val pageNumber = index + 1
                onPageProgress(pageNumber, imagePaths.size)
                val file = File(path)
                val (imgWidth, imgHeight) = readOrientedImageDimensions(path)
                val inputImage = InputImage.fromFilePath(context, Uri.fromFile(file))
                val recognized = recognizer.process(inputImage).awaitResult()

                val blocks = recognized.textBlocks.map { block ->
                    val lines = block.lines.map { line ->
                        val elements = line.elements.map { el ->
                            OcrElementToken(
                                text = el.text,
                                box = el.boundingBox.toNormalizedBox(imgWidth, imgHeight),
                                confidence = el.confidence.takeIf { !it.isNaN() && it > 0f },
                            )
                        }
                        OcrLineToken(
                            pageNumber = pageNumber,
                            text = line.text.trim(),
                            box = line.boundingBox.toNormalizedBox(imgWidth, imgHeight),
                            confidence = line.confidence.takeIf { !it.isNaN() && it > 0f },
                            elements = elements,
                        )
                    }.filter { it.text.isNotEmpty() }

                    OcrBlockToken(
                        pageNumber = pageNumber,
                        text = block.text.trim(),
                        box = block.boundingBox.toNormalizedBox(imgWidth, imgHeight),
                        lines = lines,
                    )
                }.filter { it.lines.isNotEmpty() }

                val pageText = recognized.text.trim()
                val pageLayout = OcrPageLayout(
                    pageNumber = pageNumber,
                    imageWidth = imgWidth,
                    imageHeight = imgHeight,
                    fullText = pageText,
                    blocks = blocks,
                )

                pageResults.add(
                    OcrPageResult(
                        pageNumber = pageNumber,
                        imagePath = path,
                        text = pageText,
                        layout = pageLayout,
                    )
                )
            }
            val combined = pageResults.joinToString(separator = "\n\n") { page ->
                if (pageResults.size > 1) {
                    "--- ${page.pageNumber}ページ目 ---\n${page.text}"
                } else {
                    page.text
                }
            }
            OcrBatchResult(
                pages = pageResults,
                layouts = pageResults.map { it.layout },
                combinedFullText = combined,
            )
        } finally {
            recognizer.close()
        }
    }

    private fun readOrientedImageDimensions(filePath: String): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(filePath, opts)
        val rawW = opts.outWidth.coerceAtLeast(1)
        val rawH = opts.outHeight.coerceAtLeast(1)
        val orientation = runCatching {
            ExifInterface(filePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE,
            -> rawH to rawW
            else -> rawW to rawH
        }
    }

    private fun Rect?.toNormalizedBox(imageWidth: Int, imageHeight: Int): OcrBox? {
        if (this == null || imageWidth <= 0 || imageHeight <= 0) return null
        val l = (left.toFloat() / imageWidth).coerceIn(0f, 1f)
        val t = (top.toFloat() / imageHeight).coerceIn(0f, 1f)
        val r = (right.toFloat() / imageWidth).coerceIn(0f, 1f)
        val b = (bottom.toFloat() / imageHeight).coerceIn(0f, 1f)
        val box = OcrBox(l, t, r, b)
        return if (box.isValid) box else null
    }
}

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { e ->
        if (cont.isActive) cont.resumeWithException(e)
    }
    addOnCanceledListener {
        if (cont.isActive) cont.cancel()
    }
}
