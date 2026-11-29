package app.jaecoo.patches.waze

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Checks the bundled packs the way WazeMod's `I18n.readPack` does, against WazeMod's English pack
 * (test resource `wazemod/en.json`): a string is dropped when its `{n}` set or its ordered list of
 * `%` format specifiers (`I18nText.FORMAT_SPEC`) differs from English, or when it is empty or longer
 * than 2000 characters.
 */
class WazeLanguagePacksTest {

    private val formatSpec = Regex("""%(?:\d+\$)?,?\d*(?:\.\d+)?[dsf]|%%""")

    /** Keys WazeMod speaks through Waze TTS (`WazeTtsBridge.speak`, `DrivingBreakPolicy`). */
    private val spokenKeys = listOf(
        "core.current_speed_limit_0_kilometers_per",
        "core.current_speed_limit_0_miles_per_hour",
        "core.speed_limit_ahead_0_kilometers_per",
        "core.speed_limit_ahead_0_miles_per_hour",
        "core.youve_been_driving_for_0_take",
        "core.time_for_a_break",
        "tts.in_200_meters_turn_right",
        "tts.you_are_over_the_speed_limit",
        "tts.watch_your_distance_to_the_vehicle",
        "tts.watch_out_for_the_traffic_light",
        "tts.youve_been_driving_for_0_without",
        "core.0_hours_1_minutes",
        "core.0_hours",
        "core.0_minutes",
    )

    private fun load(path: String): JsonObject {
        val stream = javaClass.classLoader.getResourceAsStream(path) ?: fail("missing resource $path")
        return stream.use { JsonParser.parseString(it.readBytes().toString(Charsets.UTF_8)).asJsonObject }
    }

    private fun strings(pack: JsonObject): Map<String, String> =
        pack.getAsJsonObject("strings").entrySet().associate { (k, v) -> k to v.asString }

    private fun bracePlaceholders(text: String): Set<String> {
        val out = HashSet<String>()
        var i = 0
        while (i < text.length) {
            if (text[i] == '{') {
                val end = text.indexOf('}', i + 1)
                if (end > i + 1 && text.substring(i + 1, end).all { it.isDigit() }) {
                    out += text.substring(i, end + 1)
                    i = end + 1
                    continue
                }
            }
            i++
        }
        return out
    }

    private fun formatSpecifiers(text: String) =
        formatSpec.findAll(text).map { it.value }.filter { it != "%%" && it != "%n" }.toList()

    private val english by lazy { strings(load("wazemod/en.json")) }

    @Test
    fun everyTagHasABundledPack() {
        for (tag in WAZE_LANGUAGE_TAGS) {
            val pack = load("$WAZE_LANGUAGE_RESOURCE_DIR/$tag.json")
            assertEquals(tag, pack.get("lang")?.asString, "lang of $tag")
            assertNotNull(pack.get("version"), "version of $tag")
        }
    }

    @Test
    fun packsCoverEveryEnglishKeyAndPassWazeModChecks() {
        for (tag in WAZE_LANGUAGE_TAGS) {
            val pack = strings(load("$WAZE_LANGUAGE_RESOURCE_DIR/$tag.json"))
            val problems = mutableListOf<String>()
            (english.keys - pack.keys).forEach { problems += "missing $it" }
            (pack.keys - english.keys).forEach { problems += "unknown $it" }
            for ((key, text) in pack) {
                val en = english[key] ?: continue
                if (text.isBlank() || text.length > 2000) problems += "$key: empty or too long"
                if (bracePlaceholders(text) != bracePlaceholders(en)) problems += "$key: {n} differ"
                if (formatSpecifiers(text) != formatSpecifiers(en)) problems += "$key: % specifiers differ"
                if (text.count { it == '\n' } != en.count { it == '\n' }) problems += "$key: line breaks differ"
            }
            spokenKeys.filterNot { it in pack }.forEach { problems += "spoken key missing $it" }
            assertTrue(problems.isEmpty(), "$tag: ${problems.take(20)} (${problems.size} problems)")
        }
    }
}
