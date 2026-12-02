package helium314.keyboard.wingman

import android.content.Context
import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.common.Constants.Subtype.ExtraValue
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsSubtype
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.prefs
import java.util.Locale

/**
 * Wingman's keyboard languages, the Gboard way. English is always on; Hinglish and Banglish (Hindi and Bengali in English
 * letters) are suggested *inside* the English keyboard (HeliBoard's "secondary locales", so no switching); Hindi (हिंदी)
 * and Bengali (বাংলা) are keyboards of their own, reached with the 🌐 key. Dictionaries: assets/dicts (main_hi_zz and
 * main_bn_zz are Hinglish and Banglish).
 */
object WingmanLanguages {
    const val HINGLISH = "hinglish"
    const val BANGLISH = "banglish"
    const val HINDI = "hindi"
    const val BENGALI = "bengali"
    val ALL = listOf(HINGLISH, BANGLISH, HINDI, BENGALI)
    val DEFAULT = setOf(HINGLISH)

    private const val CHOSEN = "wingman_languages"

    fun label(code: String) = when (code) {
        HINGLISH -> "Hinglish (Hindi in English letters)"
        BANGLISH -> "Banglish (Bengali in English letters)"
        HINDI -> "Hindi keyboard (हिंदी)"
        else -> "Bengali keyboard (বাংলা)"
    }

    fun chosen(context: Context): Set<String> =
        context.prefs().getStringSet(CHOSEN, null)?.filter { it in ALL }?.toSet() ?: DEFAULT

    /** First run of the keyboard: English with Hinglish, unless the person already picked languages in its own settings. */
    fun setUpOnce(context: Context) {
        val p = context.prefs()
        if (p.contains(CHOSEN)) return
        if (p.getString(Settings.PREF_ENABLED_SUBTYPES, Defaults.PREF_ENABLED_SUBTYPES)!!.isNotEmpty()) {
            p.edit().putStringSet(CHOSEN, emptySet()).apply()     // theirs: leave it alone
            return
        }
        apply(context, DEFAULT)
    }

    /** Turns on exactly these languages (English always), and selects English. */
    fun apply(context: Context, codes: Set<String>) {
        val p = context.prefs()
        val english = resource("en-IN") ?: resource("en-US") ?: return
        val secondary = listOfNotNull(
            "hi-Latn".takeIf { HINGLISH in codes },
            "bn-Latn".takeIf { BANGLISH in codes }
        ).joinToString(Separators.KV)
        val main = if (secondary.isEmpty()) english else english.with(ExtraValue.SECONDARY_LOCALES, secondary)
        val enabled = listOfNotNull(
            main,
            resource("hi").takeIf { HINDI in codes },
            resource("bn-IN").takeIf { BENGALI in codes }
        )
        // an English with Hinglish or Banglish is an "additional" subtype: keep the list of those to the one we make
        val additional = SubtypeSettings.createSettingsSubtypes(
            p.getString(Settings.PREF_ADDITIONAL_SUBTYPES, Defaults.PREF_ADDITIONAL_SUBTYPES)!!
        ).filterNot { it.locale.language == "en" && it.hasExtraValueOf(ExtraValue.SECONDARY_LOCALES) } +
            listOfNotNull(main.takeIf { secondary.isNotEmpty() })
        p.edit()
            .putString(Settings.PREF_ADDITIONAL_SUBTYPES, SubtypeSettings.createPrefSubtypes(additional))
            .putString(Settings.PREF_ENABLED_SUBTYPES, SubtypeSettings.createPrefSubtypes(enabled))
            .putString(Settings.PREF_SELECTED_SUBTYPE, main.toPref())
            .putStringSet(CHOSEN, codes.filter { it in ALL }.toSet())
            .apply()
        SubtypeSettings.reloadEnabledSubtypes(context)
    }

    /** The keyboard's own (method.xml) subtype for a language: its first layout, as Gboard picks one. */
    private fun resource(tag: String): SettingsSubtype? =
        SubtypeSettings.getResourceSubtypesForLocale(Locale.forLanguageTag(tag)).firstOrNull()?.toSettingsSubtype()
}
