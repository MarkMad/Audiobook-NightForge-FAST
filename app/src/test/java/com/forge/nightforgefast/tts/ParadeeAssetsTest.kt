package com.forge.nightforgefast.tts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * Guards the bundled model assets: the fast voice's config must stay in sync
 * with the primary model's vocabulary (both graphs consume the same phoneme
 * ids), and the exact benchmarked ONNX file must be shipped. Pure JVM test.
 */
class ParadeeAssetsTest {

    private fun assetFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "app/src/main/assets/$relative")
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("Could not locate app/src/main/assets/$relative from ${File("").absolutePath}")
    }

    private fun parse(relative: String): JsonObject =
        Json.parseToJsonElement(assetFile(relative).readText()).jsonObject

    private fun vocabOf(config: JsonObject): Map<String, Int> =
        config.getValue("vocab").jsonObject.mapValues { it.value.jsonPrimitive.int }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Test
    fun `fast model config declares one 24 kHz voice named heart_fast`() {
        val config = parse("paradee2/config.json")
        assertEquals(24000, config.getValue("sample_rate").jsonPrimitive.int)
        assertEquals(178, config.getValue("n_token").jsonPrimitive.int)
        assertEquals(
            listOf("heart_fast"),
            config.getValue("voices").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("paradee_v2f_lite.onnx", config.getValue("onnx").jsonPrimitive.content)
        assertEquals("Apache-2.0", config.getValue("license").jsonPrimitive.content)
        assertEquals("hexgrad/Kokoro-82M", config.getValue("teacher").jsonPrimitive.content)
    }

    @Test
    fun `fast model vocabulary is identical to the primary model vocabulary`() {
        val primary = vocabOf(parse("paradee/config.json"))
        val fast = vocabOf(parse("paradee2/config.json"))
        assertEquals(114, fast.size)
        assertEquals(primary, fast)
    }

    @Test
    fun `fast model asset is the benchmarked v2f_lite graph`() {
        val config = parse("paradee2/config.json")
        val onnxName = config.getValue("onnx").jsonPrimitive.content
        val model = assetFile("paradee2/$onnxName")
        assertEquals(2_642_629L, model.length())
        assertEquals(
            "35a9dd81e2ac0d52e14786a35935f6e4183dc9dd3b63b168831be2eefba5121d",
            sha256(model),
        )
        assertTrue(assetFile("paradee2/README.txt").readText().contains("35a9dd81e2ac0d52e14786a35935f6e4183dc9dd3b63b168831be2eefba5121d"))
    }

    @Test
    fun `primary eight-voice asset is still bundled unchanged`() {
        val config = parse("paradee/config.json")
        assertEquals(
            listOf(
                "af_heart", "bf_isabella", "am_puck", "bm_fable",
                "hf_alpha", "hm_omega", "ff_siwis", "em_alex",
            ),
            config.getValue("voices").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(8_462_503L, assetFile("paradee/paradee_int8.onnx").length())
    }
}
