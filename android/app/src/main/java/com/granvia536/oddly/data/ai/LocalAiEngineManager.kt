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
import com.granvia536.oddly.data.prefs.AiBackendPreference
import com.granvia536.oddly.data.prefs.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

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
    private val preferences: AppPreferences
) {
    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.cacheDir, "litertlm_cache").apply { mkdirs() }
    private val engineMutex = Mutex()

    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var activeBackendLabel: String = "Unloaded"

    private var cachedSupportsGpu: Boolean = false
    private var cachedMaxContext: Int = 1280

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

            cachedSupportsGpu = verification.supportsGpu
            cachedMaxContext = verification.maxContextTokens

            val pref = preferences.settings.value.backendPreference
            val cpuThreads = computeOptimalCpuThreads()

            val initializedBackend = when (pref) {
                AiBackendPreference.GPU_WITH_FALLBACK -> {
                    // Try the device GPU directly. Engine.initialize() confirms whether
                    // this driver/runtime supports the model; failures fall back to CPU.
                    val gpuAttempt = tryInitializeEngine(modelFile, Backend.GPU(), "GPU")
                    if (gpuAttempt) {
                        "GPU"
                    } else {
                        val cpuAttempt = tryInitializeEngine(
                            modelFile,
                            Backend.CPU(threadCount = cpuThreads),
                            "CPU (GPU fallback)"
                        )
                        if (cpuAttempt) "CPU ${cpuThreads}T (GPU fallback)" else null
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
                if (_status.value !is AiEngineStatus.Error) {
                    _status.value = AiEngineStatus.Error("Unable to initialize LiteRT-LM engine.")
                }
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
            true
        } catch (t: Throwable) {
            _status.value = AiEngineStatus.Error("LiteRT-LM init error ($label): ${t.message}")
            false
        }
    }

    suspend fun generateStructuredJson(
        systemInstruction: String,
        userPrompt: String,
        jsonSchema: String
    ): Result<String> = withContext(Dispatchers.Default) {
        if (!ensureReadyIfModelInstalled()) {
            return@withContext Result.failure(IllegalStateException("On-device AI model is not ready."))
        }

        engineMutex.withLock {
            val activeEngine = engine
                ?: return@withContext Result.failure(IllegalStateException("Engine is null."))

            runCatching {
                val sampler = SamplerConfig(
                    topK = 20,
                    topP = 0.9,
                    temperature = 0.15,
                    seed = 42
                )
                val config = ConversationConfig(
                    systemInstruction = Contents.of(systemInstruction),
                    samplerConfig = sampler,
                    maxOutputToken = 112,
                    enableResponseFormat = true
                )
                val responseMessage: Message = try {
                    // Try constrained JSON decoding in a fresh conversation.
                    activeEngine.createConversation(config).use { conversation ->
                        conversation.sendMessage(
                            contents = Contents.of(userPrompt),
                            responseFormat = ResponseFormat.json(jsonSchema)
                        )
                    }
                } catch (constrainedError: Exception) {
                    // A failed native constrained-decoding call may leave its conversation
                    // turn state unusable. Never send a second user message to that same
                    // conversation: create a clean conversation for the plain-text fallback.
                    activeEngine.createConversation(config).use { fallbackConversation ->
                        fallbackConversation.sendMessage(userPrompt)
                    }
                }
                extractText(responseMessage)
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
                    extractText(msg)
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

    private fun extractText(message: Message): String {
        val textParts = message.contents.contents
            .filterIsInstance<Content.Text>()
            .joinToString("") { it.text }
        return textParts.ifBlank { message.toString() }
    }

    private fun computeOptimalCpuThreads(): Int {
        val cores = Runtime.getRuntime().availableProcessors()
        // On mid-range 8-core SoCs like Redmi Note 12 Pro+ Dimensity 1080, 4 threads avoids thermal throttling
        return (cores / 2).coerceIn(2, 4)
    }
}
