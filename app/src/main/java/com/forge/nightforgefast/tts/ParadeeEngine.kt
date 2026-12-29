package com.forge.nightforgefast.tts

import android.content.Context
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.forge.nightforgefast.audio.PauseShaper
import com.forge.nightforgefast.audio.ProsodyShaper
import com.forge.nightforgefast.di.AppSettings
import com.forge.nightforgefast.g2p.Phonemizer
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.security.MessageDigest

/**
 * Offline speech engine backed by the bundled Paradee ONNX graphs.
 *
 * Two models ship in the APK:
 *  - **primary** - Paradee-8M-v1.3 int8 (`assets/paradee/`), eight voices,
 *    fixed 24 kHz output. It takes `input_ids` int64 `[1, T]` (T <= 512),
 *    `speed` float `[1]` and - when the graph exposes it - `voice` int64
 *    `[1]`, and returns `waveform` float `[1, samples]`. Older single-voice
 *    graphs (v1.1) have no `voice` input; the engine simply does not feed it.
 *  - **secondary** (fast) - Paradee v2f_lite (`assets/paradee2/`), one English
 *    voice ("heart_fast"), fixed 24 kHz output. It is a single-voice graph:
 *    `input_ids` + `speed` only, no `voice` input. It is ~6x faster than the
 *    primary graph on the same CPU and is only used when "heart_fast" is
 *    selected; every other voice stays on the primary graph.
 *
 * [load] loads the primary model first with the same failure semantics as
 * before, then loads the secondary model best-effort: if the fast model is
 * missing or fails to initialize, the primary voices keep working and
 * "heart_fast" simply reports a synthesis failure. [release] closes both.
 *
 * Threading: the ONNX sessions are created once by [load] and shared.
 * Inference is serialized on an internal lock because a single [OrtSession] is
 * not meant to run concurrent calls from a render worker and a preview at the
 * same time.
 */
class ParadeeEngine(
    context: Context,
    private val phonemizer: Phonemizer,
    private val settings: AppSettings,
) : SpeechEngine {

    private val assets = context.applicationContext.assets
    private val filesDir = context.applicationContext.filesDir

    private val lock = Any()

    @Volatile
    private var primary: LoadedModel? = null

    @Volatile
    private var secondary: LoadedModel? = null

    /** Native output rate; the primary model drives it (fast model is also 24 kHz). */
    override val sampleRate: Int
        get() = primary?.config?.sampleRate ?: DEFAULT_SAMPLE_RATE

    /** True once the primary model is loaded; the fast model is optional. */
    override val isLoaded: Boolean
        get() = primary != null

    override fun load(numThreads: Int): String? = synchronized(lock) {
        // Idempotent like before: a warm engine is a no-op. The fast model is
        // loaded alongside the first primary load, so a failure there is only
        // retried after release().
        if (primary != null) return null
        val threads = numThreads.coerceAtLeast(1)
        return try {
            primary = createModel(PRIMARY, threads)
            loadSecondaryBestEffort(threads)
            null
        } catch (t: Throwable) {
            Log.e(TAG, "Paradee load failed", t)
            friendlyLoadError(t)
        }
    }

    override fun synthesize(text: String, speed: Float, voice: Int, easeStart: Boolean): FloatArray? {
        if (text.isBlank() || !isLoaded) return null
        val primaryModel = primary ?: return null

        // Resolve the requested voice to a model graph. Out-of-range indices
        // keep the historical primary-model clamp; "heart_fast" (or any voice
        // labelled with the fast model) is routed to the secondary graph.
        val primaryVoiceCount = primaryModel.config.voices.size.coerceAtLeast(1)
        val requested = ParadeeVoices.byIndex(voice)
        val isFast = ParadeeVoices.usesFastModel(requested)
        val entry = if (isFast) {
            requested
        } else {
            ParadeeVoices.byIndex(voice.coerceIn(0, primaryVoiceCount - 1))
        }
        val model = if (isFast) secondary else primaryModel
        if (model == null) {
            Log.w(TAG, "Voice '${entry.name}' requested but its model is not loaded")
            return null
        }
        val modelConfig = model.config
        // Speaker index within the selected graph: the fast graph has one
        // speaker and no `voice` input; the primary graph indexes its 8.
        val voiceIndex = if (isFast) 0 else entry.index.coerceIn(0, (modelConfig.voices.size - 1).coerceAtLeast(0))

        val phonemes = try {
            phonemizer.phonemize(text, entry.language)
        } catch (t: Throwable) {
            Log.e(TAG, "Phonemizer failed", t)
            return null
        }
        val sanitized = PhonemeIds.sanitize(phonemes, modelConfig.vocab)
        if (sanitized.isEmpty()) return null

        val chunks = TextChunker.chunk(sanitized, PhonemeIds.MAX_PHONEMES)
        if (chunks.isEmpty()) return null
        val clampedSpeed = if (speed.isFinite() && speed > 0f) speed else 1.0f

        val pieces = ArrayList<FloatArray>(chunks.size)
        for (chunk in chunks) {
            val audio = infer(model, PhonemeIds.encode(chunk, modelConfig.vocab), clampedSpeed, voiceIndex) ?: return null
            pieces.add(audio)
        }
        val utterance = join(pieces, modelConfig.sampleRate)
        // Sentence-start pitch easing (r/tts feedback): each model call restarts
        // with the same rising onset, so lower the first ~160 ms of a new
        // sentence and slide back to normal. 0 in Settings turns it off.
        val semitones = if (easeStart) settings.prosodySemitones.value else 0f
        val eased = if (semitones > 0f) {
            ProsodyShaper.easeStart(utterance, modelConfig.sampleRate, semitones)
        } else {
            utterance
        }
        // Pause normalisation (r/tts-inspired): trim the ~0.3 s lead-in and
        // ~0.5 s tail the model adds to every call, and end each utterance with
        // a pause sized to its punctuation (see PauseShaper).
        return if (settings.pauseShaping.value) {
            PauseShaper.shape(eased, modelConfig.sampleRate, text)
        } else {
            eased
        }
    }

    override fun release() {
        synchronized(lock) {
            primary?.let { closeModel(it) }
            primary = null
            secondary?.let { closeModel(it) }
            secondary = null
        }
        // OrtEnvironment is a process-wide singleton; never close it here.
    }

    // ---------------------------------------------------------------- loading

    /**
     * Best-effort load of the fast English model. Any failure is logged and
     * swallowed: the primary voices must keep working, and "heart_fast" falls
     * back to a failed synthesis (null) until the next successful load.
     */
    private fun loadSecondaryBestEffort(numThreads: Int) {
        if (secondary != null) return
        try {
            secondary = createModel(SECONDARY, numThreads)
        } catch (t: Throwable) {
            Log.w(
                TAG,
                "Fast voice '${ParadeeVoices.HEART_FAST_NAME}' (${SECONDARY.label}) unavailable: " +
                    "secondary model failed to load, primary voices still work",
                t,
            )
        }
    }

    /** Reads config, extracts the model asset and creates its ONNX session. */
    private fun createModel(spec: ModelSpec, numThreads: Int): LoadedModel {
        val modelConfig = readConfig(spec)
        val modelFile = ensureModelFile(spec)
        val environment = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions()
        var session: OrtSession? = null
        try {
            options.setIntraOpNumThreads(numThreads)
            options.setInterOpNumThreads(1)
            // The default CPU arena grows per input shape and never returns
            // memory to the OS, which balloons a long render. Off costs
            // ~15-20% speed on the dev host but keeps the footprint flat.
            options.setCPUArenaAllocator(false)
            session = environment.createSession(modelFile.absolutePath, options)
            return LoadedModel(spec, session, options, modelConfig)
        } catch (t: Throwable) {
            try {
                session?.close()
            } catch (_: Throwable) {
            }
            try {
                options.close()
            } catch (_: Throwable) {
            }
            throw t
        }
    }

    private fun closeModel(model: LoadedModel) {
        try {
            model.session.close()
        } catch (t: Throwable) {
            Log.w(TAG, "Closing ${model.spec.label} session failed", t)
        }
        try {
            model.options.close()
        } catch (t: Throwable) {
            Log.w(TAG, "Closing ${model.spec.label} session options failed", t)
        }
    }

    // ---------------------------------------------------------------- inference

    private fun infer(model: LoadedModel, ids: LongArray, speed: Float, voice: Int): FloatArray? = synchronized(lock) {
        val active = model.session
        val environment = OrtEnvironment.getEnvironment()
        var inputIds: OnnxTensor? = null
        var speedTensor: OnnxTensor? = null
        var voiceTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        try {
            val idsTensor = OnnxTensor.createTensor(
                environment,
                LongBuffer.wrap(ids),
                longArrayOf(1, ids.size.toLong()),
            )
            inputIds = idsTensor
            val rateTensor = OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(floatArrayOf(speed)),
                longArrayOf(1),
            )
            speedTensor = rateTensor
            val inputs = HashMap<String, OnnxTensor>(3)
            inputs[INPUT_IDS] = idsTensor
            inputs[INPUT_SPEED] = rateTensor
            // Single-voice graphs (v2f_lite, old v1.1) have no `voice` input,
            // so only input_ids + speed are fed; the 8-voice primary graph
            // gets its speaker id here.
            if (INPUT_VOICE in active.inputNames) {
                val speakerTensor = OnnxTensor.createTensor(
                    environment,
                    LongBuffer.wrap(longArrayOf(voice.toLong())),
                    longArrayOf(1),
                )
                voiceTensor = speakerTensor
                inputs[INPUT_VOICE] = speakerTensor
            }
            result = active.run(inputs)
            val output = result.get(OUTPUT_WAVEFORM).orElse(null) ?: return null
            when (val value = output.value) {
                is Array<*> -> (value.getOrNull(0) as? FloatArray)?.copyOf()
                is FloatArray -> value.copyOf()
                else -> null
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Paradee inference failed", t)
            null
        } finally {
            inputIds?.close()
            speedTensor?.close()
            voiceTensor?.close()
            result?.close()
        }
    }

    /** Concatenates utterance chunks with a short pause so joins don't click. */
    private fun join(pieces: List<FloatArray>, modelSampleRate: Int): FloatArray {
        if (pieces.size == 1) return pieces[0]
        val gap = (modelSampleRate * CHUNK_GAP_SECONDS).toInt()
        val total = pieces.sumOf { it.size } + gap * (pieces.size - 1)
        val out = FloatArray(total)
        var offset = 0
        for ((index, piece) in pieces.withIndex()) {
            if (index > 0) offset += gap
            piece.copyInto(out, offset)
            offset += piece.size
        }
        return out
    }

    // ------------------------------------------------------------ asset loading

    private fun readConfig(spec: ModelSpec): ModelConfig {
        val text = assets.open(spec.configAsset).bufferedReader().use { it.readText() }
        val json = JSONObject(text)
        val sampleRate = json.optInt("sample_rate", DEFAULT_SAMPLE_RATE)
            .takeIf { it > 0 } ?: DEFAULT_SAMPLE_RATE
        val vocabJson = json.optJSONObject("vocab")
            ?: throw IllegalArgumentException("Paradee config.json has no vocab")
        val vocab = HashMap<Char, Int>(vocabJson.length() * 2)
        val keys = vocabJson.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            // The model vocabulary is keyed by single code points; skip anything else.
            if (key.length != 1) continue
            val id = vocabJson.optInt(key, -1)
            if (id >= 0) vocab[key[0]] = id
        }
        if (vocab.isEmpty()) throw IllegalArgumentException("Paradee config.json vocab is empty")
        val voicesJson = json.optJSONArray("voices")
        val voices = if (voicesJson == null) emptyList() else
            (0 until voicesJson.length()).mapNotNull { i ->
                voicesJson.optString(i).takeIf { it.isNotBlank() }
            }
        return ModelConfig(sampleRate, vocab, voices.ifEmpty { listOf(spec.defaultVoice) })
    }

    /**
     * Copies a model asset into `filesDir/<spec.assetDir>/` exactly once.
     * Later loads reuse it after a size + SHA-256 check against the sidecar
     * written on copy, so an app update with a new model replaces the cached
     * file. Primary and fast models use separate cache directories.
     */
    private fun ensureModelFile(spec: ModelSpec): File {
        val dir = File(filesDir, spec.assetDir)
        val target = File(dir, spec.modelFile)
        val marker = File(dir, "${spec.modelFile}.sha256")
        if (target.isFile && target.length() > 0 && marker.isFile) {
            val expected = marker.readText().trim()
            if (expected.isNotEmpty() && expected == sha256(target)) return target
        }

        if (!dir.isDirectory && !dir.mkdirs()) {
            throw IOException("Could not create ${dir.absolutePath}")
        }
        val temp = File(dir, "${spec.modelFile}.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        assets.open(spec.modelAsset).use { input ->
            temp.outputStream().use { output ->
                val buffer = ByteArray(IO_BUFFER)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
        }
        val hash = digest.digest().toHex()
        if (target.exists() && !target.delete()) {
            throw IOException("Could not replace ${target.absolutePath}")
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        marker.writeText(hash)
        return target
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(IO_BUFFER)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String {
        val out = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xff
            out.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
        }
        return out.toString()
    }

    private fun friendlyLoadError(t: Throwable): String = when (t) {
        is java.io.FileNotFoundException ->
            "Paradee model files are missing from the APK."
        is OutOfMemoryError ->
            "Not enough memory to load the Paradee voice."
        is SecurityException ->
            "Storage permission denied while preparing the Paradee voice."
        else ->
            "Could not load Paradee: ${t.message ?: t.javaClass.simpleName}"
    }

    private data class ModelSpec(
        /** Log-friendly model name. */
        val label: String,
        /** Cache directory name under filesDir; also the asset directory. */
        val assetDir: String,
        /** Config asset path, e.g. `paradee/config.json`. */
        val configAsset: String,
        /** ONNX asset path, e.g. `paradee/paradee_int8.onnx`. */
        val modelAsset: String,
        /** Cached file name under `filesDir/<assetDir>/`, e.g. `paradee_int8.onnx`. */
        val modelFile: String,
        /** Fallback voice name when the config omits `voices`. */
        val defaultVoice: String,
    )

    private class LoadedModel(
        val spec: ModelSpec,
        val session: OrtSession,
        val options: OrtSession.SessionOptions,
        val config: ModelConfig,
    )

    private data class ModelConfig(
        val sampleRate: Int,
        val vocab: Map<Char, Int>,
        val voices: List<String>,
    )

    private companion object {
        const val TAG = "ParadeeEngine"
        const val INPUT_IDS = "input_ids"
        const val INPUT_SPEED = "speed"
        const val INPUT_VOICE = "voice"
        const val OUTPUT_WAVEFORM = "waveform"
        const val DEFAULT_SAMPLE_RATE = 24_000
        const val IO_BUFFER = 64 * 1024
        const val CHUNK_GAP_SECONDS = 0.04f
        const val HEX = "0123456789abcdef"

        /** Eight-voice Paradee-8M-v1.3 int8 graph (unchanged location). */
        val PRIMARY = ModelSpec(
            label = "paradee-v1.3",
            assetDir = "paradee",
            configAsset = "paradee/config.json",
            modelAsset = "paradee/paradee_int8.onnx",
            modelFile = "paradee_int8.onnx",
            defaultVoice = "af_heart",
        )

        /** Single-voice Paradee v2f_lite "heart_fast" graph. */
        val SECONDARY = ModelSpec(
            label = "paradee-v2f_lite",
            assetDir = "paradee2",
            configAsset = "paradee2/config.json",
            modelAsset = "paradee2/paradee_v2f_lite.onnx",
            modelFile = "paradee_v2f_lite.onnx",
            defaultVoice = ParadeeVoices.HEART_FAST_NAME,
        )
    }
}
