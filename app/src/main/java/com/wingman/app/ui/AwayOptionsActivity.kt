package com.wingman.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.materialswitch.MaterialSwitch
import com.wingman.app.core.KnownApps
import com.wingman.app.core.Prefs

/**
 * The fine-tuning of auto-reply: where it replies, how fast, the tag it adds, who it skips and the urgent alert.
 * Nobody needs to change any of it; every row saves the moment it's changed.
 */
class AwayOptionsActivity : AppCompatActivity() {

    private lateinit var apps: Row
    private lateinit var delay: Row
    private lateinit var cooldown: Row
    private lateinit var max: Row
    private lateinit var tag: Row
    private lateinit var block: Row
    private lateinit var allow: Row
    private lateinit var urgent: MaterialSwitch

    // The only reason Wingman ever asks to show notifications. Said no: the alert can't work, so the switch goes back off.
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            Prefs.awayUrgentAlert = false
            urgent.isChecked = false
            // "Don't ask again" (or a second no): Android won't show its dialog any more, so offer the setting itself
            if (Build.VERSION.SDK_INT >= 33 && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
                confirm("Notifications are off for Wingman", "Urgent alerts need them. Turn on notifications for Wingman, then switch the alert on again.", yes = "Open settings") {
                    try {
                        startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
                    } catch (_: Exception) {
                        startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:$packageName")))
                    }
                }
            else toast("Alerts need the notification permission")
        }
    }

    // "Pick from contacts" in the people lists: Android's own picker hands back the one contact chosen (no permission;
    // Wingman never reads the address book), and its name joins the list that's open.
    private val contactPick = registerForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        uri ?: return@registerForActivityResult
        val name = runCatching {
            contentResolver.query(uri, arrayOf(android.provider.ContactsContract.Contacts.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        if (name.isNullOrBlank()) toast("Couldn't read that contact's name") else AwayPickers.addPicked?.invoke(name)
    }

    private fun openContacts() {
        try { contactPick.launch(null) } catch (_: android.content.ActivityNotFoundException) { toast("No contacts app on this phone") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = column()
        setScrollContent(col, back = true)
        col.h1("Auto-reply options")
        col.body("You don't need to change any of this. The defaults work fine.")

        col.groupLabel("Where")
        var g = col.group()
        apps = g.row("Apps to auto-reply in") {
            AwayPickers.pickApps(this, Prefs.awayApps) { Prefs.awayApps = it; refresh() }
        }
        g.switchRow("Reply in group chats too", null, Prefs.awayGroups) { Prefs.awayGroups = it }

        col.groupLabel("How fast")
        g = col.group()
        delay = g.row("Wait before replying") {
            number("Wait before replying", "Seconds, 0 to 600", Prefs.awayDelaySec) { Prefs.awayDelaySec = it }
        }
        cooldown = g.row("Leave the same chat alone for") {
            number("Leave the same chat alone for", "Minutes before Wingman answers that chat again, 0 to 1440", Prefs.awayCooldownMin) { Prefs.awayCooldownMin = it }
        }
        max = g.row("Most auto-replies in an hour") {
            number("Most auto-replies in an hour", "1 to 500", Prefs.awayMaxPerHour) { Prefs.awayMaxPerHour = it }
        }

        col.groupLabel("Tag")
        g = col.group()
        g.switchRow("Add a tag", "So people know it's automatic", Prefs.awayTagOn) { Prefs.awayTagOn = it }
        tag = g.row("Tag text") {
            editText("Tag text", Prefs.awayTag, "(auto-reply)") { Prefs.awayTag = it; refresh() }
        }

        col.groupLabel("People")
        g = col.group()
        block = g.row("Never auto-reply to") {
            AwayPickers.pickPeople(this, "Never auto-reply to", "Wingman leaves these chats alone, for example Boss, Papa or Bank.",
                Prefs.awayBlockList, ::openContacts) { Prefs.awayBlockList = it; refresh() }
        }
        allow = g.row("Only auto-reply to") {
            AwayPickers.pickPeople(this, "Only auto-reply to", "Only these people get auto-replies. Leave it empty for everyone.",
                Prefs.awayAllowOnly, ::openContacts) { Prefs.awayAllowOnly = it; refresh() }
        }

        col.groupLabel("Alerts")
        g = col.group()
        urgent = g.switchRow("Alert me if a message looks urgent", "Needs the notification permission", Prefs.awayUrgentAlert) { on ->
            Prefs.awayUrgentAlert = on
            if (on && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        refresh()
    }

    /** A whole-number box; the setter in Prefs keeps the number inside its limits. */
    private fun number(title: String, message: String, value: Int, save: (Int) -> Unit) {
        editText(title, value.toString(), message = message, number = true) { text ->
            val n = text.trim().toIntOrNull()
            if (n == null) toast("Enter a number") else { save(n); refresh() }
        }
    }

    private fun refresh() {
        val n = Prefs.awayApps.count { it != packageName }
        apps.value = when (n) { 0 -> "None"; 1 -> "1 app"; else -> "$n apps" }
        delay.value = Prefs.awayDelaySec.let { if (it == 1) "1 second" else "$it seconds" }
        cooldown.value = Prefs.awayCooldownMin.let { if (it == 1) "1 minute" else "$it minutes" }
        max.value = Prefs.awayMaxPerHour.toString()
        tag.value = Prefs.awayTag.ifBlank { "None" }
        block.value = names(Prefs.awayBlockList, "Nobody")
        allow.value = names(Prefs.awayAllowOnly, "Everyone")
    }

    private fun names(raw: String, none: String): String {
        val l = Prefs.nameList(raw)
        return when (l.size) { 0 -> none; 1 -> raw.trim().trim(','); else -> "${l.size} people" }
    }

    private fun toast(m: String) = android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_SHORT).show()
}
