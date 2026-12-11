package com.granvia536.oddly.data.ai

import android.content.Context
import android.net.Uri
import com.granvia536.oddly.data.prefs.AppPreferences
import com.granvia536.oddly.data.prefs.OddlySettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

sealed interface ModelDownloadState {
    data object NotInstalled : ModelDownloadState
    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long
    ) : ModelDownloadState {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data object Verifying : ModelDownloadState
    data class Ready(val file: File, val sizeBytes: Long, val shaPrefix: String) : ModelDownloadState
    data class AuthRequired(val message: String) : ModelDownloadState
    data class Error(val message: String) : ModelDownloadState
}

class ModelDownloadManager(
    context: Context,
    private val okHttpClient: OkHttpClient,
    private val preferences: AppPreferences
) {
    private val appContext = context.applicationContext
    private val modelsDir = File(appContext.filesDir, "models").apply { mkdirs() }
    val modelFile: File = File(modelsDir, OddlySettings.MODEL_FILE_NAME)
    private val partFile: File = File(modelsDir, "${OddlySettings.MODEL_FILE_NAME}.part")

    private val _state = MutableStateFlow<ModelDownloadState>(initialState())
    val state: StateFlow<ModelDownloadState> = _state.asStateFlow()

    private var activeJob: Job? = null

    private fun initialState(): ModelDownloadState {
        return if (modelFile.exists() && modelFile.length() >= OddlySettings.EXPECTED_MODEL_MIN_BYTES) {
            val prefs = preferences.settings.value
            ModelDownloadState.Ready(
                file = modelFile,
                sizeBytes = modelFile.length(),
                shaPrefix = prefs.verifiedModelSha256
            )
        } else {
            ModelDownloadState.NotInstalled
        }
    }

    fun isModelFilePresent(): Boolean =
        modelFile.exists() && modelFile.length() >= OddlySettings.EXPECTED_MODEL_MIN_BYTES

    suspend fun startDownload(
        url: String = preferences.settings.value.modelDownloadUrl,
        huggingFaceToken: String = preferences.settings.value.huggingFaceToken
    ): Result<File> = withContext(Dispatchers.IO) {
        activeJob = currentCoroutineContext()[Job]
        runCatching {
            val cleanUrl = url.trim().ifBlank { OddlySettings.DEFAULT_MODEL_URL }
            require(cleanUrl.startsWith("https://")) {
                "Model download URL must use HTTPS."
            }

            val existingPartBytes = if (partFile.exists()) partFile.length() else 0L
            val requestBuilder = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", "OddlyAndroid/1.0")
            if (huggingFaceToken.isNotBlank()) {
                requestBuilder.header("Authorization", "Bearer ${huggingFaceToken.trim()}")
            }
            if (existingPartBytes > 0L) {
                requestBuilder.header("Range", "bytes=$existingPartBytes-")
            }

            okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    val authMsg = "Gemma 3 1B on Hugging Face requires accepting Google's Gemma license and providing a Hugging Face Read Token, or importing a downloaded .litertlm file from your device."
                    _state.value = ModelDownloadState.AuthRequired(authMsg)
                    throw IllegalStateException(authMsg)
                }

                if (response.code == 416) {
                    // Range invalid — restart fresh
                    partFile.delete()
                    throw IllegalStateException("Resume offset expired. Tap retry to restart download.")
                }

                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed with HTTP ${response.code}")
                }

                val isPartial = response.code == 206
                val baseOffset = if (isPartial) existingPartBytes else 0L
                val body = response.body ?: throw IllegalStateException("Empty download body")
                val contentLength = body.contentLength()
                val totalExpected = if (contentLength > 0L) baseOffset + contentLength else -1L

                _state.value = ModelDownloadState.Downloading(baseOffset, totalExpected, 0L)

                val buffer = ByteArray(65536)
                var downloaded = baseOffset
                var windowBytes = 0L
                var windowStartNs = System.nanoTime()

                FileOutputStream(partFile, isPartial).use { out ->
                    body.byteStream().use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            windowBytes += read

                            val elapsedNs = System.nanoTime() - windowStartNs
                            if (elapsedNs >= 350_000_000L) {
                                val speed = (windowBytes * 1_000_000_000L) / elapsedNs.coerceAtLeast(1L)
                                _state.value = ModelDownloadState.Downloading(
                                    bytesDownloaded = downloaded,
                                    totalBytes = totalExpected,
                                    speedBytesPerSec = speed
                                )
                                windowBytes = 0L
                                windowStartNs = System.nanoTime()
                            }
                        }
                    }
                }
            }

            _state.value = ModelDownloadState.Verifying
            val verification = ModelVerifier.verifyWithLiteRtMetadata(partFile)
            if (!verification.isValid) {
                partFile.delete()
                val err = verification.errorReason ?: "Model verification failed."
                _state.value = ModelDownloadState.Error(err)
                throw IllegalStateException(err)
            }

            if (modelFile.exists()) modelFile.delete()
            if (!partFile.renameTo(modelFile)) {
                partFile.copyTo(modelFile, overwrite = true)
                partFile.delete()
            }

            preferences.update {
                it.copy(
                    verifiedModelSha256 = verification.sha256Prefix,
                    verifiedModelSizeBytes = verification.sizeBytes
                )
            }
            _state.value = ModelDownloadState.Ready(
                file = modelFile,
                sizeBytes = verification.sizeBytes,
                shaPrefix = verification.sha256Prefix
            )
            modelFile
        }.onFailure { err ->
            if (err is CancellationException) {
                _state.value = initialState()
            } else if (_state.value !is ModelDownloadState.AuthRequired) {
                _state.value = ModelDownloadState.Error(err.message ?: "Model download failed")
            }
        }
    }

    suspend fun importLocalModel(uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            _state.value = ModelDownloadState.Downloading(0L, -1L, 0L)
            val inputStream = appContext.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Cannot open selected model file.")

            val totalSize = appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
                it.length
            } ?: -1L

            var copied = 0L
            val buffer = ByteArray(65536)
            partFile.delete()
            inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (copied % (1024 * 1024) < 65536) {
                            _state.value = ModelDownloadState.Downloading(copied, totalSize, 0L)
                        }
                    }
                }
            }

            _state.value = ModelDownloadState.Verifying
            val verification = ModelVerifier.verifyWithLiteRtMetadata(partFile)
            if (!verification.isValid) {
                partFile.delete()
                val msg = verification.errorReason ?: "Selected file is not a valid Gemma .litertlm model."
                _state.value = ModelDownloadState.Error(msg)
                throw IllegalStateException(msg)
            }

            if (modelFile.exists()) modelFile.delete()
            if (!partFile.renameTo(modelFile)) {
                partFile.copyTo(modelFile, overwrite = true)
                partFile.delete()
            }

            preferences.update {
                it.copy(
                    verifiedModelSha256 = verification.sha256Prefix,
                    verifiedModelSizeBytes = verification.sizeBytes
                )
            }
            _state.value = ModelDownloadState.Ready(
                file = modelFile,
                sizeBytes = verification.sizeBytes,
                shaPrefix = verification.sha256Prefix
            )
            modelFile
        }.onFailure { err ->
            if (_state.value !is ModelDownloadState.Ready) {
                _state.value = ModelDownloadState.Error(err.message ?: "Import failed")
            }
        }
    }

    fun cancelDownload() {
        activeJob?.cancel()
        activeJob = null
    }

    fun deleteModel() {
        cancelDownload()
        partFile.delete()
        modelFile.delete()
        preferences.update {
            it.copy(verifiedModelSha256 = "", verifiedModelSizeBytes = 0L)
        }
        _state.value = ModelDownloadState.NotInstalled
    }
}
