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
 * main_bn_zz are Hinglish and Banglish). Vietnamese is a keyboard of its own too, typed with Telex (event/TelexCombiner).
 */
object WingmanLanguages {
    const val HINGLISH = "hinglish"
    const val BANGLISH = "banglish"
    const val HINDI = "hindi"
    const val BENGALI = "bengali"
    const val VIETNAMESE = "vietnamese"
    val ALL = listOf(HINGLISH, BANGLISH, HINDI, BENGALI, VIETNAMESE)

    /** The SIM's country ("in", "vn"), or "" without a SIM. */
    private fun sim(context: Context): String = try {
        (context.getSystemService(Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager)?.simCountryIso.orEmpty().lowercase()
    } catch (e: Exception) { "" }

    /** What a new phone starts with: Vietnamese in Vietnam, Banglish in Bangladesh, Hinglish in India, else only English. */
    fun default(languages: List<String>, sim: String): Set<String> = when {
        sim == "vn" || "vi" in languages -> setOf(VIETNAMESE)
        sim == "bd" -> setOf(BANGLISH)
        sim == "in" || sim == "" -> setOf(HINGLISH)
        else -> emptySet()
    }
    private fun default(context: Context) = default(SubtypeSettings.getSystemLocales().map { it.language }, sim(context))

    private const val CHOSEN = "wingman_languages"

    fun label(code: String) = when (code) {
        HINGLISH -> "Hinglish (Hindi in English letters)"
        BANGLISH -> "Banglish (Bengali in English letters)"
        HINDI -> "Hindi keyboard (हिंदी)"
        VIETNAMESE -> "Vietnamese keyboard, Telex (Tiếng Việt)"
        else -> "Bengali keyboard (বাংলা)"
    }

    fun chosen(context: Context): Set<String> =
        context.prefs().getStringSet(CHOSEN, null)?.filter { it in ALL }?.toSet() ?: default(context)

    /** First run of the keyboard: the languages of the phone's country ([default]), unless the person already picked languages in its own settings. */
    fun setUpOnce(context: Context) {
        val p = context.prefs()
        if (p.contains(CHOSEN)) return
        if (p.getString(Settings.PREF_ENABLED_SUBTYPES, Defaults.PREF_ENABLED_SUBTYPES)!!.isNotEmpty()) {
            p.edit().putStringSet(CHOSEN, emptySet()).apply()     // theirs: leave it alone
            return
        }
        apply(context, default(context))
    }

    /** Turns on exactly these languages (English always), and selects English, or Vietnamese when it is on. */
    fun apply(context: Context, codes: Set<String>) {
        val p = context.prefs()
        val india = sim(context).let { it == "in" || it == "" } && VIETNAMESE !in codes     // en-IN has the rupee key
        val english = resource("en-IN").takeIf { india } ?: resource("en-US") ?: return
        val vietnamese = resource("vi").takeIf { VIETNAMESE in codes }
        val secondary = listOfNotNull(
            "hi-Latn".takeIf { HINGLISH in codes },
            "bn-Latn".takeIf { BANGLISH in codes }
        ).joinToString(Separators.KV)
        val main = if (secondary.isEmpty()) english else english.with(ExtraValue.SECONDARY_LOCALES, secondary)
        val enabled = listOfNotNull(
            vietnamese,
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
            .putString(Settings.PREF_SELECTED_SUBTYPE, (vietnamese ?: main).toPref())
            .putStringSet(CHOSEN, codes.filter { it in ALL }.toSet())
            .apply()
        SubtypeSettings.reloadEnabledSubtypes(context)
    }

    /** The keyboard's own (method.xml) subtype for a language: its first layout, as Gboard picks one. */
    private fun resource(tag: String): SettingsSubtype? =
        SubtypeSettings.getResourceSubtypesForLocale(Locale.forLanguageTag(tag)).firstOrNull()?.toSettingsSubtype()
}
