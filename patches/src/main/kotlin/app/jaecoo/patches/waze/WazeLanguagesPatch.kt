package app.jaecoo.patches.waze

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_WAZE
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.rawResourcePatch

/**
 * Pack tags WazeMod (`com.waze.gw.I18n`) does not bundle but JaecooApp supports. WazeMod reads
 * `assets/i18n/<tag>.json` for any tag: the UI pack follows the Waze app language and the spoken
 * pack follows the selected Waze TTS voice (`I18nText.tagFor` maps `in` to `id`; `I18n.packTagFor`
 * falls back from `zh-CN` / `pt-PT` to `zh` / `pt`; `pt` without a country is `pt-BR`, already bundled).
 */
internal val WAZE_LANGUAGE_TAGS = listOf("id", "th", "pt", "kk", "zh", "fr", "ar", "ru", "es")

internal const val WAZE_LANGUAGE_RESOURCE_DIR = "app/jaecoo/patches/waze/i18n"

private object WazeLanguagesResources

/**
 * Adds full WazeMod language packs (settings UI, alerts and spoken announcements) for
 * [WAZE_LANGUAGE_TAGS]. Without them WazeMod shows English and its own announcements stay silent
 * for those voice languages. A pack WazeMod already ships is left untouched. See docs/waze.md.
 */
@Suppress("unused")
val wazeLanguagesPatch = rawResourcePatch(
    name = "Waze languages",
    description = "Add WazeMod settings and announcement translations for id, th, pt, kk, zh, fr, ar, ru and es.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    execute {
        for (tag in WAZE_LANGUAGE_TAGS) {
            val path = "$WAZE_LANGUAGE_RESOURCE_DIR/$tag.json"
            val bytes = WazeLanguagesResources::class.java.classLoader.getResourceAsStream(path)
                ?.use { it.readBytes() }
                ?: throw PatchException("Missing bundled language pack $path")
            val file = get("assets/i18n/$tag.json")
            if (file.exists()) continue
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
        }
    }
}
