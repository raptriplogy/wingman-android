package com.wingman.app.ui

import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatActivity
import com.wingman.app.assist.WingmanAssistService

/**
 * Setting up the Wingman Keyboard: turn it on, make it the keyboard, and (optional) let it read chats as the digital
 * assistant. Each step is ticked when Android says it's done. Shown from Settings; says plainly what each step allows.
 */
class KeyboardSetupActivity : AppCompatActivity() {
    private lateinit var enable: Row
    private lateinit var choose: Row
    private lateinit var assist: Row

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = column()
        setScrollContent(col, back = true)
        col.h1("Wingman Keyboard")
        col.body("Type as usual, and tap ✦ above the keys for 3 replies to the chat you're in. No accessibility needed, so " +
            "GPay, PhonePe and bank apps keep working.")

        col.groupLabel("Set it up")
        val g = col.group()
        enable = g.row("1. Turn on Wingman Keyboard", "Android warns that a keyboard can see what you type. Wingman's never leaves your phone") {
            Perms.openKeyboard(this)
        }
        choose = g.row("2. Make it your keyboard", "Pick \"Wingman\" in the list") {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }
        assist = g.row("3. Let it read chats (recommended)", "Tap “Default digital assistant app”, then choose Wingman. It looks at the chat only when you tap the Wingman icon. Holding home or power stops opening Google") {
            openAssistantSettings()
        }
        col.note("Without step 3, tap the Wingman icon after copying their message, or type what they said.")

        col.groupLabel("Privacy")
        col.note("What you type stays on this phone: word suggestions are made on the phone. Wingman sends the chat to write replies only when you tap ✦. Password, PIN and payment boxes get plain keys, with nothing read or sent.")
    }

    override fun onResume() {
        super.onResume()
        if (!Perms.justLeftForSettings()) SetupGuideActivity.close()
        val imm = getSystemService(InputMethodManager::class.java)
        val on = imm.enabledInputMethodList.any { it.packageName.startsWith(KEYBOARD) }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        val chosen = current.startsWith(KEYBOARD)
        enable.value = if (on) "Done ✓" else ""
        choose.value = if (chosen) "Done ✓" else ""
        assist.value = if (WingmanAssistService.isAssistant(this)) "Done ✓" else ""
    }

    /** The keyboard is part of this app (the keyboard module): its id starts with this app's package. */
    private val KEYBOARD get() = "$packageName/"

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus); if (hasFocus) onResume()
        Perms.pickKeyboardIfBack(this, hasFocus)
    }
}
