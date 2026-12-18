package app.homepaper.prototype.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.LruCache
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Manages copying captured/selected original images into app-internal storage
 * (`filesDir/documents/`) and decoding rotated/downsampled Bitmaps without third-party image libraries.
 */
object InternalImageStorage {

    private const val DOCUMENTS_DIR = "documents"
    private const val CAMERA_CACHE_DIR = "camera"

    private val memoryCache: LruCache<String, Bitmap> by lazy {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheSizeKb = (maxKb / 10).coerceAtLeast(4 * 1024)
        object : LruCache<String, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
        }
    }

    fun createCameraCaptureUri(context: Context): Pair<Uri, File> {
        val cacheDir = File(context.cacheDir, CAMERA_CACHE_DIR).apply { mkdirs() }
        val file = File(cacheDir, "capture_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return uri to file
    }

    /**
     * Copies external content URIs (Photo Picker / ML Kit Document Scanner / Camera)
     * into app-internal storage so originals remain intact even if gallery items are deleted.
     */
    suspend fun copyUrisToInternalStorage(
        context: Context,
        uris: List<Uri>,
    ): List<String> = withContext(Dispatchers.IO) {
        val targetDir = File(context.filesDir, DOCUMENTS_DIR).apply { mkdirs() }
        val copiedPaths = mutableListOf<String>()
        val batchPrefix = UUID.randomUUID().toString().take(8)

        uris.forEachIndexed { index, uri ->
            val destFile = File(targetDir, "doc_${batchPrefix}_p${index + 1}_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
            if (destFile.exists() && destFile.length() > 0L) {
                copiedPaths.add(destFile.absolutePath)
            }
        }
        copiedPaths
    }

    fun documentsDir(context: Context): File =
        File(context.filesDir, DOCUMENTS_DIR).apply { mkdirs() }

    fun clearMemoryCache() {
        memoryCache.evictAll()
    }

    fun deleteFiles(paths: List<String>) {
        paths.forEach { path ->
            runCatching {
                val f = File(path)
                if (f.exists()) f.delete()
            }
        }
    }

    suspend fun loadBitmap(
        filePath: String,
        maxDimensionPx: Int = 1400,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists()) return@withContext null

        val cacheKey = "${filePath}_$maxDimensionPx"
        memoryCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(filePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        var sampleSize = 1
        while ((bounds.outWidth / sampleSize) > maxDimensionPx ||
            (bounds.outHeight / sampleSize) > maxDimensionPx
        ) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(filePath, decodeOpts) ?: return@withContext null
        val rotated = applyExifRotation(filePath, decoded)
        memoryCache.put(cacheKey, rotated)
        rotated
    }

    private fun applyExifRotation(filePath: String, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(filePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bitmap

        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) {
            bitmap.recycle()
        }
        return rotated
    }
}
