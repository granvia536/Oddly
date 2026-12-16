package com.granvia536.oddly.data.ai

import android.content.ComponentCallbacks2
import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import com.granvia536.oddly.data.debug.GemmaTraceLogger
import com.granvia536.oddly.data.prefs.AiBackendPreference
import com.granvia536.oddly.data.prefs.AppPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

sealed interface AiEngineStatus {
    data object ModelMissing : AiEngineStatus
    data object Verifying : AiEngineStatus
    data class Initializing(val backendLabel: String) : AiEngineStatus
    data class Ready(
        val activeBackend: String,
        val maxContextTokens: Int,
        val supportsGpu: Boolean,
        val modelSizeMb: Long
    ) : AiEngineStatus
    data class Error(val message: String) : AiEngineStatus
}

data class SelfTestResult(
    val success: Boolean,
    val backendUsed: String,
    val latencyMs: Long,
    val outputPreview: String
)

class LocalAiEngineManager(
    context: Context,
    private val downloadManager: ModelDownloadManager,
    private val preferences: AppPreferences,
    private val traceLogger: GemmaTraceLogger
) {
    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.cacheDir, "litertlm_cache").apply { mkdirs() }
    private val engineMutex = Mutex()

    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var activeBackendLabel: String = "Unloaded"

    private val _status = MutableStateFlow<AiEngineStatus>(
        if (downloadManager.isModelFilePresent()) AiEngineStatus.Verifying else AiEngineStatus.ModelMissing
    )
    val status: StateFlow<AiEngineStatus> = _status.asStateFlow()

    init {
        Engine.setNativeMinLogSeverity(LogSeverity.WARNING)
    }

    suspend fun ensureReadyIfModelInstalled(): Boolean = withContext(Dispatchers.Default) {
        if (!downloadManager.isModelFilePresent()) {
            _status.value = AiEngineStatus.ModelMissing
            return@withContext false
        }

        engineMutex.withLock {
            val existing = engine
            if (existing != null && existing.isInitialized()) {
                return@withLock true
            }

            _status.value = AiEngineStatus.Verifying
            val modelFile = downloadManager.modelFile
            val verification = ModelVerifier.verifyWithLiteRtMetadata(modelFile)
            if (!verification.isValid) {
                _status.value = AiEngineStatus.Error(
                    verification.errorReason ?: "Downloaded model failed verification."
                )
                return@withLock false
            }

            val pref = preferences.settings.value.backendPreference
            val cpuThreads = computeOptimalCpuThreads()

            val initializedBackend = when (pref) {
                AiBackendPreference.GPU_WITH_FALLBACK -> {
                    // Try the device GPU directly. Engine.initialize() confirms whether
                    // this driver/runtime supports the model; failures fall back to CPU.
                    val gpuAttempt = tryInitializeEngine(modelFile, Backend.GPU(), "GPU")
                    val gpuError = (_status.value as? AiEngineStatus.Error)?.message
                    if (gpuAttempt) {
                        "GPU"
                    } else {
                        val cpuAttempt = tryInitializeEngine(
                            modelFile,
                            Backend.CPU(threadCount = cpuThreads),
                            "CPU (GPU fallback)"
                        )
                        if (cpuAttempt) {
                            "CPU ${cpuThreads}T (GPU fallback)"
                        } else {
                            val cpuError = (_status.value as? AiEngineStatus.Error)?.message
                                ?: "CPU initialization failed."
                            _status.value = AiEngineStatus.Error(
                                "GPU initialization failed: ${gpuError ?: "Unknown GPU error"}. CPU fallback failed: $cpuError"
                            )
                            null
                        }
                    }
                }
                AiBackendPreference.AUTO_CPU_FIRST,
                AiBackendPreference.CPU_ONLY -> {
                    val cpuAttempt = tryInitializeEngine(
                        modelFile,
                        Backend.CPU(threadCount = cpuThreads),
                        "CPU"
                    )
                    if (cpuAttempt) "CPU ${cpuThreads}T" else null
                }
            }

            if (initializedBackend != null) {
                activeBackendLabel = initializedBackend
                _status.value = AiEngineStatus.Ready(
                    activeBackend = initializedBackend,
                    maxContextTokens = verification.maxContextTokens,
                    supportsGpu = initializedBackend.startsWith("GPU", ignoreCase = true),
                    modelSizeMb = verification.sizeBytes / (1024L * 1024L)
                )
                true
            } else {
                val detail = when (val failure = _status.value) {
                    is AiEngineStatus.Error -> failure.message
                    else -> "LiteRT-LM initialization failed for the selected backend."
                }
                _status.value = AiEngineStatus.Error(detail)
                false
            }
        }
    }

    private fun tryInitializeEngine(
        modelFile: File,
        backend: Backend,
        label: String
    ): Boolean {
        _status.value = AiEngineStatus.Initializing(label)
        val initializationStarted = System.currentTimeMillis()
        traceLogger.record(
            "MODEL ENGINE INITIALIZATION START",
            "Backend: $label\nModel filename: ${modelFile.name}\nModel size: ${modelFile.length()} bytes\nCPU threads: ${computeOptimalCpuThreads()}"
        )
        return try {
            engine?.close()
            engine = null

            val config = EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = backend,
                maxNumTokens = 1024,
                cacheDir = cacheDir.absolutePath
            )
            val created = Engine(config)
            created.initialize()
            engine = created
            traceLogger.record(
                "MODEL ENGINE INITIALIZATION SUCCESS",
                "Backend: $label\nDuration: ${System.currentTimeMillis() - initializationStarted} ms"
            )
            true
        } catch (t: Throwable) {
            traceLogger.record(
                "MODEL ENGINE INITIALIZATION FAILURE",
                "Backend: $label\nDuration: ${System.currentTimeMillis() - initializationStarted} ms\n${t.stackTraceToString()}"
            )
            _status.value = AiEngineStatus.Error("LiteRT-LM init error ($label): ${t.message}")
            false
        }
    }

    /**
     * Runs one ordinary text-generation request. No response format, JSON schema,
     * fallback request, JSON validation, or response parsing is involved.
     */
    suspend fun generatePlainText(
        systemInstruction: String,
        userPrompt: String,
        maxOutputTokens: Int = 320
    ): Result<String> = withContext(Dispatchers.Default) {
        if (!ensureReadyIfModelInstalled()) {
            val detail = (status.value as? AiEngineStatus.Error)?.message
                ?: "Current model status: ${status.value}"
            return@withContext Result.failure(
                IllegalStateException("Gemma model initialisation failed: $detail")
            )
        }

        engineMutex.withLock {
            val activeEngine = engine
                ?: return@withContext Result.failure(
                    IllegalStateException("Gemma engine is not available after successful readiness check.")
                )
            val started = System.currentTimeMillis()
            try {
                val config = ConversationConfig(
                    systemInstruction = Contents.of(systemInstruction),
                    samplerConfig = SamplerConfig(
                        topK = 20,
                        topP = 0.9,
                        temperature = 0.1,
                        seed = 42
                    ),
                    maxOutputToken = maxOutputTokens.coerceIn(64, 768),
                    enableResponseFormat = false
                )
                traceLogger.record(
                    "PLAIN-TEXT INFERENCE REQUEST",
                    "Backend: $activeBackendLabel\\nMaximum output tokens: $maxOutputTokens\\nJSON response format: disabled\\nSystem instruction:\\n$systemInstruction\\n\\nUser prompt:\\n$userPrompt"
                )
                val raw = activeEngine.createConversation(config).use { conversation ->
                    extractText(conversation.sendMessage(userPrompt))
                }.trim()
                traceLogger.record(
                    "PLAIN-TEXT INFERENCE RESPONSE",
                    "Duration: ${System.currentTimeMillis() - started} ms\\nCharacters: ${raw.length}\\nRaw response:\\n$raw"
                )
                check(raw.isNotBlank()) { "Gemma returned an empty plain-text response." }
                Result.success(raw)
            } catch (cancelled: CancellationException) {
                traceLogger.record(
                    "PLAIN-TEXT INFERENCE CANCELLED",
                    "Backend: $activeBackendLabel\\nDuration: ${System.currentTimeMillis() - started} ms"
                )
                throw cancelled
            } catch (error: Exception) {
                traceLogger.record(
                    "PLAIN-TEXT INFERENCE FAILURE",
                    "Backend: $activeBackendLabel\\nDuration: ${System.currentTimeMillis() - started} ms\\n${error.stackTraceToString()}"
                )
                Result.failure(
                    IllegalStateException(
                        "Gemma plain-text inference failed on $activeBackendLabel: ${error.message ?: error.javaClass.simpleName}",
                        error
                    )
                )
            }
        }
    }

    suspend fun generateStructuredJson(
        systemInstruction: String,
        userPrompt: String,
        jsonSchema: String,
        maxOutputTokens: Int = 256
    ): Result<String> = withContext(Dispatchers.Default) {
        if (!ensureReadyIfModelInstalled()) {
            val detail = (status.value as? AiEngineStatus.Error)?.message
                ?: "Current model status: ${status.value}"
            return@withContext Result.failure(
                IllegalStateException("Gemma model initialisation failed: $detail")
            )
        }

        engineMutex.withLock {
            val activeEngine = engine
                ?: return@withContext Result.failure(
                    IllegalStateException("Gemma engine is not available after successful readiness check.")
                )

            try {
                val sampler = SamplerConfig(
                    topK = 20,
                    topP = 0.9,
                    temperature = 0.1,
                    seed = 42
                )
                val structuredConfig = ConversationConfig(
                    systemInstruction = Contents.of(systemInstruction),
                    samplerConfig = sampler,
                    maxOutputToken = maxOutputTokens.coerceIn(64, 768),
                    enableResponseFormat = true
                )
                traceLogger.record(
                    "INFERENCE REQUEST",
                    "Backend: $activeBackendLabel\nMaximum output tokens: $maxOutputTokens\nSYSTEM INSTRUCTION:\n$systemInstruction\n\nJSON SCHEMA:\n$jsonSchema\n\nUSER PROMPT (includes the exact article text supplied to Gemma):\n$userPrompt"
                )
                val structuredStarted = System.currentTimeMillis()
                val structuredAttempt = try {
                    val raw = activeEngine.createConversation(structuredConfig).use { conversation ->
                        extractText(
                            conversation.sendMessage(
                                contents = Contents.of(userPrompt),
                                responseFormat = ResponseFormat.json(jsonSchema)
                            )
                        )
                    }
                    traceLogger.record(
                        "STRUCTURED RESPONSE",
                        "Duration: ${System.currentTimeMillis() - structuredStarted} ms\nRaw response characters: ${raw.length}\nRAW GEMMA OUTPUT:\n$raw"
                    )
                    Result.success(raw)
                } catch (cancelled: CancellationException) {
                    traceLogger.record("STRUCTURED RESPONSE CANCELLED", "After ${System.currentTimeMillis() - structuredStarted} ms")
                    throw cancelled
                } catch (error: Exception) {
                    traceLogger.record(
                        "STRUCTURED RESPONSE ERROR",
                        "Duration: ${System.currentTimeMillis() - structuredStarted} ms\n${error.stackTraceToString()}"
                    )
                    Result.failure<String>(error)
                }
                val structuredResult = structuredAttempt.getOrNull()
                val structuredJsonError = if (structuredResult != null) {
                    schemaResponseError(structuredResult, jsonSchema)
                } else {
                    structuredAttempt.exceptionOrNull()?.message ?: "Structured response was empty."
                }
                traceLogger.record(
                    "STRUCTURED JSON VALIDATION",
                    if (structuredJsonError == null) "Structured output contains a parseable JSON object."
                    else "Structured output rejected: $structuredJsonError"
                )
                val output = if (structuredResult != null && structuredJsonError == null) {
                    structuredResult
                } else {
                    // Give unconstrained JSON recovery more room than the constrained attempt.
                    // This is especially important for the final assessment's longer summary.
                    val fallbackConfig = structuredConfig.copy(
                        enableResponseFormat = false,
                        maxOutputToken = (maxOutputTokens.coerceIn(64, 768) + 128).coerceAtMost(768)
                    )
                    val fallbackPrompt = buildString {
                        appendLine(userPrompt)
                        appendLine()
                        appendLine("Return exactly one JSON object matching this schema:")
                        appendLine(jsonSchema)
                        appendLine("Include every required property. Use JSON strings, arrays and numbers as specified.")
                        appendLine("Do not use Markdown fences, explanations, or text outside the JSON object.")
                    }
                    val fallbackStarted = System.currentTimeMillis()
                    traceLogger.record("JSON FALLBACK REQUEST", "Fallback prompt:\n$fallbackPrompt")
                    try {
                        activeEngine.createConversation(fallbackConfig).use { conversation ->
                            extractText(conversation.sendMessage(fallbackPrompt))
                        }.also { raw ->
                            traceLogger.record(
                                "JSON FALLBACK RESPONSE",
                                "Duration: ${System.currentTimeMillis() - fallbackStarted} ms\nRaw response characters: ${raw.length}\nRAW GEMMA OUTPUT:\n$raw"
                            )
                        }
                    } catch (cancelled: CancellationException) {
                        traceLogger.record("JSON FALLBACK CANCELLED", "After ${System.currentTimeMillis() - fallbackStarted} ms")
                        throw cancelled
                    } catch (fallbackError: Exception) {
                        traceLogger.record(
                            "JSON FALLBACK ERROR",
                            "Duration: ${System.currentTimeMillis() - fallbackStarted} ms\n${fallbackError.stackTraceToString()}"
                        )
                        val firstError = structuredAttempt.exceptionOrNull()?.message
                            ?: "Constrained decoding returned invalid JSON."
                        throw IllegalStateException(
                            "Structured Gemma response failed ($firstError); schema-guided JSON fallback failed (${fallbackError.message}).",
                            fallbackError
                        )
                    }
                }
                val finalSchemaError = schemaResponseError(output, jsonSchema)
                if (finalSchemaError != null) {
                    throw IllegalStateException(
                        "Gemma response did not match the requested schema: $finalSchemaError Output preview: ${output.take(240)}"
                    )
                }
                traceLogger.record(
                    "VALIDATED JSON RESPONSE",
                    "JSON object passed basic schema checks.\n$output"
                )
                Result.success(output)
            } catch (cancelled: CancellationException) {
                traceLogger.record("INFERENCE CANCELLED", "Backend: $activeBackendLabel")

                throw cancelled
            } catch (error: Exception) {
                traceLogger.record(
                    "INFERENCE FAILURE",
                    "Backend: $activeBackendLabel\n${error.stackTraceToString()}"
                )
                Result.failure(
                    IllegalStateException(
                        "Gemma inference failed on $activeBackendLabel: ${error.message ?: error.javaClass.simpleName}",
                        error
                    )
                )
            }
        }
    }

    suspend fun runLiveSelfTest(): SelfTestResult = withContext(Dispatchers.Default) {
        val startMs = System.currentTimeMillis()
        if (!ensureReadyIfModelInstalled()) {
            return@withContext SelfTestResult(
                success = false,
                backendUsed = "None",
                latencyMs = System.currentTimeMillis() - startMs,
                outputPreview = "Model is not installed or verified yet."
            )
        }

        val testResult = engineMutex.withLock {
            val activeEngine = engine ?: return@withLock Result.failure<String>(
                IllegalStateException("Engine unavailable")
            )
            runCatching {
                val config = ConversationConfig(
                    systemInstruction = Contents.of("Reply concisely in one short sentence."),
                    samplerConfig = SamplerConfig(topK = 10, topP = 0.9, temperature = 0.1, seed = 7),
                    maxOutputToken = 48
                )
                activeEngine.createConversation(config).use { conversation ->
                    val msg = conversation.sendMessage("Name one quirky fact about octopuses.")
                    extractText(msg).also { output ->
                        traceLogger.record("LIVE SELF-TEST OUTPUT", output)
                    }
                }
            }
        }

        val elapsed = System.currentTimeMillis() - startMs
        return@withContext testResult.fold(
            onSuccess = { text ->
                SelfTestResult(
                    success = text.isNotBlank(),
                    backendUsed = activeBackendLabel,
                    latencyMs = elapsed,
                    outputPreview = text.trim()
                )
            },
            onFailure = { err ->
                SelfTestResult(
                    success = false,
                    backendUsed = activeBackendLabel,
                    latencyMs = elapsed,
                    outputPreview = err.message ?: "Inference error"
                )
            }
        )
    }

    suspend fun reloadWithNewSettings() {
        closeEngine()
        ensureReadyIfModelInstalled()
    }

    suspend fun closeEngine() {
        engineMutex.withLock {
            runCatching { engine?.close() }
            engine = null
            activeBackendLabel = "Unloaded"
            _status.value = if (downloadManager.isModelFilePresent()) {
                AiEngineStatus.Verifying
            } else {
                AiEngineStatus.ModelMissing
            }
        }
    }

    fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            if (engineMutex.tryLock()) {
                try {
                    runCatching { engine?.close() }
                    engine = null
                    activeBackendLabel = "Paused (Low Memory)"
                } finally {
                    engineMutex.unlock()
                }
            }
        }
    }

    /** Validate JSON syntax and all required fields before accepting a model response. */
    private fun schemaResponseError(raw: String, schema: String): String? {
        jsonObjectError(raw)?.let { return it }
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        val json = runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrElse {
            return "JSON object could not be parsed: ${it.message}"
        }
        if (schema.contains("notes")) {
            if (!json.has("notes") || json.opt("notes") !is String) {
                return "Expected a string field named 'notes'."
            }
        }
        if (schema.contains("main_subject")) {
            val requiredStrings = listOf("main_subject", "editorial_tone", "humour_type", "summary")
            val missingString = requiredStrings.firstOrNull { !json.has(it) || json.opt(it) !is String }
            if (missingString != null) return "Expected a string field named '$missingString'."
            if (json.opt("subcategories") !is JSONArray) return "Expected 'subcategories' to be an array."
            if (json.opt("qualities") !is JSONArray) return "Expected 'qualities' to be an array."
            if (json.opt("unusualness_score") !is Number) return "Expected 'unusualness_score' to be a number."
            if (json.opt("confidence") !is Number) return "Expected 'confidence' to be a number."
        }
        return null
    }

    /**
     * Returns null only when a JSON object can actually be parsed. The reason is
     * recorded so a fallback is never an unexplained transition in the trace.
     */
    private fun jsonObjectError(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) {
            return "No complete JSON object found (characters=${raw.length}, firstBrace=$start, lastBrace=$end)."
        }
        return runCatching {
            JSONObject(raw.substring(start, end + 1))
        }.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }
    }

    private fun extractText(message: Message): String {
        traceLogger.record("RAW LITERT MESSAGE OBJECT", message.toString())
        return message.contents.contents
            .filterIsInstance<Content.Text>()
            .joinToString("") { it.text }
            .trim()
    }

    private fun computeOptimalCpuThreads(): Int {
        val cores = Runtime.getRuntime().availableProcessors()
        // On mid-range 8-core SoCs like Redmi Note 12 Pro+ Dimensity 1080, 4 threads avoids thermal throttling
        return (cores / 2).coerceIn(2, 4)
    }
}
