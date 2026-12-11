package com.example.media

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.data.agnes.AgnesCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

enum class MediaKind {
    IMAGE,
    AUDIO,
    VIDEO
}

data class SelectedMediaAsset(
    val id: String = UUID.randomUUID().toString(),
    val kind: MediaKind,
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,
    val localCachedPath: String? = null,
    val externalUrl: String? = null,
    val isValid: Boolean = true,
    val validationNote: String? = null
)

data class VideoInspectionResult(
    val isReadable: Boolean,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val firstFramePath: String?,
    val lastFramePath: String?,
    val hasBlankFrameWarning: Boolean,
    val failureReason: String? = null
)

class MediaAssetManager(context: Context) {

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver

    fun mediaRootDir(): File = File(appContext.filesDir, "studio_media").apply { mkdirs() }

    fun projectDir(projectId: String): File =
        File(appContext.filesDir, "projects/$projectId").apply { mkdirs() }

    fun takePersistablePermissionIfPossible(uri: Uri) {
        try {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Photo Picker URIs may be temporary without persistable flag; we cache locally below
        } catch (_: Exception) {
            // Ignore non-document URIs
        }
    }

    suspend fun inspectAndCachePickedMedia(
        uri: Uri,
        expectedKind: MediaKind
    ): SelectedMediaAsset = withContext(Dispatchers.IO) {
        takePersistablePermissionIfPossible(uri)

        val rawMime = resolver.getType(uri)?.lowercase() ?: guessMimeFromName(uri.toString(), expectedKind)
        var displayName = "media_${System.currentTimeMillis()}"
        var sizeBytes = 0L

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
                }
            }

        val cachedFile = copyUriToLocalCache(uri, displayName)
        if (sizeBytes <= 0L && cachedFile != null) {
            sizeBytes = cachedFile.length()
        }

        val allowedMimes = when (expectedKind) {
            MediaKind.IMAGE -> AgnesCapabilities.supportedImageMimeTypes
            MediaKind.AUDIO -> AgnesCapabilities.supportedAudioMimeTypes
            MediaKind.VIDEO -> AgnesCapabilities.supportedVideoMimeTypes
        }

        val mimeValid = allowedMimes.any { rawMime.startsWith(it) } ||
            (expectedKind == MediaKind.IMAGE && rawMime.startsWith("image/")) ||
            (expectedKind == MediaKind.AUDIO && rawMime.startsWith("audio/")) ||
            (expectedKind == MediaKind.VIDEO && rawMime.startsWith("video/"))

        var width: Int? = null
        var height: Int? = null
        var durationMs: Long? = null
        var validationError: String? = if (!mimeValid) {
            "Unsupported MIME type '$rawMime' for ${expectedKind.name.lowercase()}."
        } else null

        if (cachedFile == null || !cachedFile.exists() || cachedFile.length() == 0L) {
            validationError = "Unable to read selected file from ContentResolver."
        } else {
            when (expectedKind) {
                MediaKind.IMAGE -> {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(cachedFile.absolutePath, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        validationError = "Image could not be decoded."
                    } else {
                        width = bounds.outWidth
                        height = bounds.outHeight
                    }
                    if (sizeBytes > MAX_IMAGE_BYTES) {
                        validationError = "Image exceeds ${MAX_IMAGE_BYTES / (1024 * 1024)} MB limit."
                    }
                }
                MediaKind.AUDIO -> {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(cachedFile.absolutePath)
                        durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    } catch (e: Exception) {
                        validationError = "Audio metadata invalid: ${e.localizedMessage}"
                    } finally {
                        retriever.release()
                    }
                    if (sizeBytes > MAX_AUDIO_BYTES) {
                        validationError = "Audio exceeds ${MAX_AUDIO_BYTES / (1024 * 1024)} MB inline limit. Use a hosted HTTPS URL."
                    }
                }
                MediaKind.VIDEO -> {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(cachedFile.absolutePath)
                        durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                        width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                        height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                    } catch (e: Exception) {
                        validationError = "Video unreadable: ${e.localizedMessage}"
                    } finally {
                        retriever.release()
                    }
                }
            }
        }

        SelectedMediaAsset(
            kind = expectedKind,
            uriString = uri.toString(),
            displayName = displayName,
            mimeType = rawMime,
            sizeBytes = sizeBytes,
            width = width,
            height = height,
            durationMs = durationMs,
            localCachedPath = cachedFile?.absolutePath,
            isValid = validationError == null,
            validationNote = validationError
        )
    }

    suspend fun inspectLocalVideoFile(
        videoFile: File,
        projectId: String,
        sceneId: String
    ): VideoInspectionResult = withContext(Dispatchers.IO) {
        if (!videoFile.exists() || videoFile.length() == 0L) {
            return@withContext VideoInspectionResult(
                isReadable = false,
                durationMs = 0L,
                width = 0,
                height = 0,
                firstFramePath = null,
                lastFramePath = null,
                hasBlankFrameWarning = false,
                failureReason = "Video file missing or empty."
            )
        }

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(videoFile.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0

            if (durationMs <= 0L || width <= 0 || height <= 0) {
                return@withContext VideoInspectionResult(
                    isReadable = false,
                    durationMs = durationMs,
                    width = width,
                    height = height,
                    firstFramePath = null,
                    lastFramePath = null,
                    hasBlankFrameWarning = false,
                    failureReason = "Corrupted video stream metadata (duration=$durationMs, ${width}x$height)."
                )
            }

            val framesDir = File(projectDir(projectId), "frames").apply { mkdirs() }
            val firstBmp = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(100_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            val endTimeUs = ((durationMs - 80L).coerceAtLeast(0L)) * 1000L
            val lastBmp = retriever.getFrameAtTime(endTimeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(endTimeUs, MediaMetadataRetriever.OPTION_PREVIOUS_SYNC)

            if (firstBmp == null || lastBmp == null) {
                return@withContext VideoInspectionResult(
                    isReadable = false,
                    durationMs = durationMs,
                    width = width,
                    height = height,
                    firstFramePath = null,
                    lastFramePath = null,
                    hasBlankFrameWarning = true,
                    failureReason = "Failed to extract expected first/last frames from generated clip."
                )
            }

            val firstBlank = isUniformBlankFrame(firstBmp)
            val lastBlank = isUniformBlankFrame(lastBmp)

            val firstFile = File(framesDir, "${sceneId}_first.jpg")
            val lastFile = File(framesDir, "${sceneId}_last.jpg")
            saveBitmapAsJpeg(firstBmp, firstFile, quality = 92)
            saveBitmapAsJpeg(lastBmp, lastFile, quality = 94)

            firstBmp.recycle()
            lastBmp.recycle()

            VideoInspectionResult(
                isReadable = true,
                durationMs = durationMs,
                width = width,
                height = height,
                firstFramePath = firstFile.absolutePath,
                lastFramePath = lastFile.absolutePath,
                hasBlankFrameWarning = firstBlank || lastBlank,
                failureReason = null
            )
        } catch (e: Exception) {
            VideoInspectionResult(
                isReadable = false,
                durationMs = 0L,
                width = 0,
                height = 0,
                firstFramePath = null,
                lastFramePath = null,
                hasBlankFrameWarning = false,
                failureReason = "Decoder check failed: ${e.localizedMessage}"
            )
        } finally {
            retriever.release()
        }
    }

    suspend fun encodeImageToDataUri(filePath: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val file = File(filePath)
            if (!file.exists()) return@withContext Result.failure(IllegalArgumentException("Image file missing"))

            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(filePath, opts)
            val maxDim = maxOf(opts.outWidth, opts.outHeight)
            val sampleSize = if (maxDim > 1600) (maxDim / 1280).coerceAtLeast(1) else 1

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bmp = BitmapFactory.decodeFile(filePath, decodeOpts)
                ?: return@withContext Result.failure(IllegalStateException("Failed to decode image"))

            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
            bmp.recycle()

            val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            Result.success("data:image/jpeg;base64,$b64")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun encodeAudioToDataUri(filePath: String, mimeType: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val file = File(filePath)
                if (!file.exists()) return@withContext Result.failure(IllegalArgumentException("Audio file missing"))
                if (file.length() > MAX_AUDIO_BYTES) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Audio file exceeds inline Base64 size limit; provide a public HTTPS URL instead.")
                    )
                }
                val bytes = file.readBytes()
                val safeMime = if (mimeType.startsWith("audio/")) mimeType else "audio/mpeg"
                val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                Result.success("data:$safeMime;base64,$b64")
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun saveBitmapToStudioMedia(bitmap: Bitmap, prefix: String = "gen_img"): File =
        withContext(Dispatchers.IO) {
            val file = File(mediaRootDir(), "${prefix}_${System.currentTimeMillis()}.jpg")
            saveBitmapAsJpeg(bitmap, file, 94)
            file
        }

    private fun saveBitmapAsJpeg(bitmap: Bitmap, file: File, quality: Int) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }
    }

    private fun copyUriToLocalCache(uri: Uri, displayName: String): File? {
        return try {
            val sanitized = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dest = File(mediaRootDir(), "${System.currentTimeMillis()}_$sanitized")
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            dest
        } catch (_: Exception) {
            null
        }
    }

    private fun isUniformBlankFrame(bitmap: Bitmap): Boolean {
        val stepX = (bitmap.width / 16).coerceAtLeast(1)
        val stepY = (bitmap.height / 16).coerceAtLeast(1)
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val luma = 0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) + 0.114 * Color.blue(pixel)
                sum += luma
                sumSq += luma * luma
                count++
                x += stepX
            }
            y += stepY
        }
        if (count == 0) return true
        val mean = sum / count
        val variance = (sumSq / count) - (mean * mean)
        return mean < 2.5 && variance < 1.5
    }

    private fun guessMimeFromName(path: String, kind: MediaKind): String {
        val lower = path.lowercase()
        return when (kind) {
            MediaKind.IMAGE -> when {
                lower.endsWith(".png") -> "image/png"
                lower.endsWith(".webp") -> "image/webp"
                else -> "image/jpeg"
            }
            MediaKind.AUDIO -> when {
                lower.endsWith(".wav") -> "audio/wav"
                lower.endsWith(".aac") -> "audio/aac"
                lower.endsWith(".m4a") -> "audio/mp4"
                else -> "audio/mpeg"
            }
            MediaKind.VIDEO -> when {
                lower.endsWith(".mov") -> "video/quicktime"
                lower.endsWith(".webm") -> "video/webm"
                else -> "video/mp4"
            }
        }
    }

    companion object {
        const val MAX_IMAGE_BYTES = 18L * 1024 * 1024
        const val MAX_AUDIO_BYTES = 12L * 1024 * 1024
    }
}
