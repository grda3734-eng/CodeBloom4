package com.example.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.resume

data class TimelineClipConfig(
    val sceneId: String,
    val title: String,
    val videoFilePath: String,
    val durationMs: Long,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = durationMs,
    val muteOriginalAudio: Boolean = false,
    val subtitleText: String = ""
)

data class ExportOutput(
    val mp4File: File,
    val srtFile: File?,
    val galleryUri: Uri?
)

class VideoTimelineEngine(context: Context) {

    private val appContext = context.applicationContext

    @OptIn(UnstableApi::class)
    suspend fun buildAndExportComposition(
        clips: List<TimelineClipConfig>,
        backgroundMusicUri: Uri? = null,
        voiceoverUri: Uri? = null,
        outputFile: File,
        onProgress: (Int) -> Unit
    ): Result<ExportOutput> = withContext(Dispatchers.Main) {
        if (clips.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No clips on timeline to export."))
        }
        val missing = clips.firstOrNull { !File(it.videoFilePath).exists() }
        if (missing != null) {
            return@withContext Result.failure(IllegalStateException("Missing clip file for ${missing.title}"))
        }

        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) outputFile.delete()

        val editedVideoItems = clips.map { clip ->
            val mediaItemBuilder = MediaItem.Builder()
                .setUri(Uri.fromFile(File(clip.videoFilePath)))
            val start = clip.trimStartMs.coerceAtLeast(0L)
            val end = clip.trimEndMs.coerceAtLeast(start + 500L)
            if (start > 0L || end < clip.durationMs) {
                mediaItemBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(start)
                        .setEndPositionMs(end)
                        .build()
                )
            }
            EditedMediaItem.Builder(mediaItemBuilder.build())
                .setRemoveAudio(clip.muteOriginalAudio)
                .build()
        }

        val sequences = mutableListOf<EditedMediaItemSequence>()
        sequences.add(EditedMediaItemSequence.Builder(editedVideoItems).build())

        backgroundMusicUri?.let { bgUri ->
            val bgItem = EditedMediaItem.Builder(MediaItem.fromUri(bgUri))
                .setRemoveVideo(true)
                .build()
            sequences.add(
                EditedMediaItemSequence.Builder(listOf(bgItem))
                    .setIsLooping(true)
                    .build()
            )
        }

        voiceoverUri?.let { voUri ->
            val voItem = EditedMediaItem.Builder(MediaItem.fromUri(voUri))
                .setRemoveVideo(true)
                .build()
            sequences.add(EditedMediaItemSequence.Builder(listOf(voItem)).build())
        }

        val composition = Composition.Builder(sequences).build()

        var isFinished = false
        val exportResult: Result<File> = suspendCancellableCoroutine { continuation ->
            val transformer = Transformer.Builder(appContext)
                .setLooper(Looper.getMainLooper())
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        isFinished = true
                        if (continuation.isActive) {
                            continuation.resume(Result.success(outputFile))
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        isFinished = true
                        if (continuation.isActive) {
                            continuation.resume(Result.failure(exportException))
                        }
                    }
                })
                .build()

            val progressHolder = ProgressHolder()
            val handler = Handler(Looper.getMainLooper())
            val progressRunnable = object : Runnable {
                override fun run() {
                    if (!isFinished && continuation.isActive) {
                        val state = transformer.getProgress(progressHolder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(progressHolder.progress)
                        }
                        handler.postDelayed(this, 250L)
                    }
                }
            }

            continuation.invokeOnCancellation {
                isFinished = true
                handler.removeCallbacks(progressRunnable)
                transformer.cancel()
            }

            transformer.start(composition, outputFile.absolutePath)
            handler.post(progressRunnable)
        }

        if (exportResult.isFailure) {
            return@withContext Result.failure(
                exportResult.exceptionOrNull() ?: IllegalStateException("Media3 export failed")
            )
        }

        val srtFile = generateSrtFileIfNeeded(clips, outputFile)
        Result.success(ExportOutput(mp4File = outputFile, srtFile = srtFile, galleryUri = null))
    }

    suspend fun saveVideoToAndroidGallery(
        mp4File: File,
        displayTitle: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        try {
            if (!mp4File.exists()) {
                return@withContext Result.failure(IllegalStateException("Exported MP4 not found"))
            }
            val safeName = displayTitle.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(50)
            val fileName = "${safeName}_${System.currentTimeMillis()}.mp4"

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Video.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_MOVIES}/AgnesStudio"
                    )
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }

            val resolver = appContext.contentResolver
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }

            val itemUri = resolver.insert(collection, values)
                ?: return@withContext Result.failure(IllegalStateException("Failed to create MediaStore entry"))

            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(mp4File).use { input ->
                    input.copyTo(out)
                }
            } ?: return@withContext Result.failure(IllegalStateException("Failed to open Gallery stream"))

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
            }

            Result.success(itemUri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun generateSrtFileIfNeeded(
        clips: List<TimelineClipConfig>,
        mp4File: File
    ): File? = withContext(Dispatchers.IO) {
        if (clips.none { it.subtitleText.isNotBlank() }) return@withContext null
        val srtFile = File(mp4File.parentFile, "${mp4File.nameWithoutExtension}.srt")
        val sb = StringBuilder()
        var cursorMs = 0L
        var cueIndex = 1
        clips.forEach { clip ->
            val effectiveDuration = (clip.trimEndMs - clip.trimStartMs).coerceAtLeast(500L)
            if (clip.subtitleText.isNotBlank()) {
                sb.append(cueIndex++).append('\n')
                sb.append(formatSrtTime(cursorMs)).append(" --> ").append(formatSrtTime(cursorMs + effectiveDuration)).append('\n')
                sb.append(clip.subtitleText.trim()).append("\n\n")
            }
            cursorMs += effectiveDuration
        }
        srtFile.writeText(sb.toString())
        srtFile
    }

    private fun formatSrtTime(ms: Long): String {
        val hours = ms / 3_600_000
        val minutes = (ms % 3_600_000) / 60_000
        val seconds = (ms % 60_000) / 1000
        val millis = ms % 1000
        return String.format("%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }
}
