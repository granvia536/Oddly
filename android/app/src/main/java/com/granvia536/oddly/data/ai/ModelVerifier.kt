package com.granvia536.oddly.data.ai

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
                errorReason = "File is too small (${size / (1024 * 1024)} MB). Expected a Gemma 3 1B .litertlm bundle."
            )
        }

        // Prevent an HTML login page or JSON error response being mistaken for a model.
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

        val headerText = String(header, 0, readCount, Charsets.UTF_8)
            .trimStart()
            .lowercase()
        if (
            headerText.startsWith("<!doctype") ||
            headerText.startsWith("<html") ||
            headerText.startsWith("{")
        ) {
            return ModelVerificationResult(
                isValid = false,
                sizeBytes = size,
                sha256Prefix = "",
                errorReason = "Downloaded file appears to be an HTML/JSON error response, not a .litertlm binary."
            )
        }

        return ModelVerificationResult(
            isValid = true,
            sizeBytes = size,
            sha256Prefix = computeSha256Prefix(file)
        )
    }

    /**
     * Performs lightweight file verification only.
     *
     * ModelInfo.from() can load large tensor sections into memory. Avoid doing that during
     * download verification on mid-range phones. LiteRT-LM Engine.initialize() performs the
     * authoritative model-format check when the user starts local inference.
     *
     * Oddly's default Gemma 3 1B INT4 model uses a 1280-token context and CPU is the safe
     * portable backend. GPU is left disabled here so the app never selects an unsupported
     * vendor driver based on metadata alone.
     */
    fun verifyWithLiteRtMetadata(
        file: File,
        minBytes: Long = OddlySettings.EXPECTED_MODEL_MIN_BYTES
    ): ModelVerificationResult {
        val basic = verifyBasicFile(file, minBytes)
        if (!basic.isValid) return basic

        return basic.copy(
            maxContextTokens = 1280,
            supportsGpu = false,
            supportsCpu = true
        )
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
