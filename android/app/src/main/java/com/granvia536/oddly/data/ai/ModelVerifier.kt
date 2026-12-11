package com.granvia536.oddly.data.ai

import com.google.ai.edge.litertlm.BackendType
import com.google.ai.edge.litertlm.Modality
import com.google.ai.edge.litertlm.ModelInfo
import com.granvia536.oddly.data.prefs.OddlySettings
import java.io.File
import java.security.MessageDigest

data class ModelVerificationResult(
    val isValid: Boolean,
    val sizeBytes: Long,
    val sha256Prefix: String,
    val maxContextTokens: Int = 0,
    val supportsGpu: Boolean = false,
    val supportsCpu: Boolean = true,
    val errorReason: String? = null
)

object ModelVerifier {

    fun verifyBasicFile(
        file: File,
        minBytes: Long = OddlySettings.EXPECTED_MODEL_MIN_BYTES
    ): ModelVerificationResult {
        if (!file.exists() || !file.isFile) {
            return ModelVerificationResult(
                isValid = false,
                sizeBytes = 0L,
                sha256Prefix = "",
                errorReason = "Model file does not exist."
            )
        }
        val size = file.length()
        if (size < minBytes) {
            return ModelVerificationResult(
                isValid = false,
                sizeBytes = size,
                sha256Prefix = "",
                errorReason = "File is too small (${size / (1024 * 1024)} MB). Expected Gemma 3 1B .litertlm bundle."
            )
        }

        // Guard against HTML login/401/404 pages accidentally saved as .litertlm
        val header = ByteArray(128)
        val readCount = file.inputStream().use { it.read(header) }
        if (readCount <= 0) {
            return ModelVerificationResult(
                isValid = false,
                sizeBytes = size,
                sha256Prefix = "",
                errorReason = "Unable to read model file header."
            )
        }
        val headerAscii = String(header, 0, readCount, Charsets.UTF_8).trimStart().lowercase()
        if (headerAscii.startsWith("<!doctype") ||
            headerAscii.startsWith("<html") ||
            headerAscii.startsWith("{")
        ) {
            return ModelVerificationResult(
                isValid = false,
                sizeBytes = size,
                sha256Prefix = "",
                errorReason = "Downloaded file appears to be an HTML/JSON error response, not a .litertlm binary."
            )
        }

        val shaPrefix = computeSha256Prefix(file)
        return ModelVerificationResult(
            isValid = true,
            sizeBytes = size,
            sha256Prefix = shaPrefix
        )
    }

    fun verifyWithLiteRtMetadata(
        file: File,
        minBytes: Long = OddlySettings.EXPECTED_MODEL_MIN_BYTES
    ): ModelVerificationResult {
        val basic = verifyBasicFile(file, minBytes)
        if (!basic.isValid) return basic

        return try {
            ModelInfo.from(file.absolutePath).use { info ->
                val backends = runCatching { info.supportedBackends(Modality.TEXT) }
                    .getOrDefault(listOf(BackendType.CPU))
                val maxCtx = runCatching { info.maxContextTokens() }.getOrDefault(1280)
                ModelVerificationResult(
                    isValid = true,
                    sizeBytes = basic.sizeBytes,
                    sha256Prefix = basic.sha256Prefix,
                    maxContextTokens = maxCtx,
                    supportsGpu = BackendType.GPU in backends,
                    supportsCpu = BackendType.CPU in backends || backends.isEmpty()
                )
            }
        } catch (t: Throwable) {
            ModelVerificationResult(
                isValid = false,
                sizeBytes = basic.sizeBytes,
                sha256Prefix = basic.sha256Prefix,
                errorReason = "LiteRT-LM failed to validate .litertlm metadata: ${t.message ?: "corrupt archive"}"
            )
        }
    }

    private fun computeSha256Prefix(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().take(8).joinToString("") { "%02x".format(it) }
    }
}
