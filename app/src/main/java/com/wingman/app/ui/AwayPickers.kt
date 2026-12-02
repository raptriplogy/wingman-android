package com.wingman.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.wingman.app.R
import com.wingman.app.core.KnownApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The two lists in Auto-reply options that used to be fixed or typed by hand:
 *  - [pickApps]: every app on the phone that has a launcher icon, with a search box, the ones auto-reply usually works in
 *    first (their notifications carry a Reply button). Read with Android's launcher query, so Wingman needs no extra
 *    permission and never sees apps without an icon.
 *  - [pickPeople]: the names auto-reply skips or answers, as chips; type a name, or pick one from Contacts (Android's own
 *    picker hands over just that contact's name; Wingman can't read the address book).
 */
object AwayPickers {

    private class AppItem(val pkg: String, val label: String, val icon: Drawable?, val works: Boolean)

    /** Installed apps with a launcher icon, Wingman left out. Slow on some phones: call off the main thread. */
    private fun installedApps(ctx: Context): List<AppItem> {
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it }
            .distinctBy { it.first }
            .filter { it.first != ctx.packageName }
            .map { (pkg, ri) ->
                AppItem(pkg, ri.loadLabel(pm).toString(), runCatching { ri.loadIcon(pm) }.getOrNull(), pkg in KnownApps.AWAY_CHOICES)
            }
    }

    fun pickApps(a: AppCompatActivity, chosen: Set<String>, onDone: (Set<String>) -> Unit) {
        val picked = chosen.toMutableSet()
        val dialog = BottomSheetDialog(a, R.style.ThemeOverlay_Wingman_Sheet)
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(12)) }
        col.addView(Design.title(a, "Apps to auto-reply in", Design.T_TITLE), col.lp(14))
        col.addView(Design.body(a, "Auto-reply answers through the Reply button on an app's notifications, so it works in " +
            "most chat apps. The ones marked \"Usually works\" are tested.", Design.T_SMALL).apply { setTextColor(Design.textDim(a)) }, col.lp(6))
        val search = a.input("", "Search apps").apply { imeOptions = EditorInfo.IME_ACTION_SEARCH; isSingleLine = true }
        col.addView(search, col.lp(12))
        val loading = Design.body(a, "Looking at your apps…", Design.T_SMALL).apply { setTextColor(Design.textDim(a)) }
        col.addView(loading, col.lp(12))

        var all = emptyList<AppItem>()
        var shown = emptyList<AppItem>()
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = shown[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, convert: View?, parent: ViewGroup): View {
                val item = shown[i]
                val row = (convert as? LinearLayout) ?: LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = a.dp(60)
                    addView(ImageView(a), LinearLayout.LayoutParams(a.dp(36), a.dp(36)).apply { marginEnd = a.dp(14) })
                    addView(LinearLayout(a).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(Design.body(a, "", Design.T_BODY))
                        addView(Design.body(a, "", Design.T_SMALL).apply { setTextColor(Design.goodText(a)) })
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(CheckBox(a).apply { isClickable = false; isFocusable = false })
                }
                (row.getChildAt(0) as ImageView).setImageDrawable(item.icon)
                val texts = row.getChildAt(1) as LinearLayout
                (texts.getChildAt(0) as TextView).text = item.label
                (texts.getChildAt(1) as TextView).apply { text = "Usually works"; visibility = if (item.works) View.VISIBLE else View.GONE }
                (row.getChildAt(2) as CheckBox).isChecked = item.pkg in picked
                row.contentDescription = item.label + (if (item.works) ", usually works" else "")
                return row
            }
        }
        val list = ListView(a).apply {
            divider = null
            this.adapter = adapter
            setOnItemClickListener { _, _, i, _ ->
                val pkg = shown[i].pkg
                if (!picked.remove(pkg)) picked += pkg
                adapter.notifyDataSetChanged()
            }
        }
        col.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.dp(380)).apply { topMargin = a.dp(6) })

        fun filter() {
            val q = search.text.toString().trim().lowercase()
            shown = all.filter { q.isEmpty() || it.label.lowercase().contains(q) }
            adapter.notifyDataSetChanged()
            if (all.isNotEmpty()) {
                loading.text = "No apps match “${search.text.toString().trim()}”"
                loading.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = filter()
        })
        col.addView(Design.primaryButton(a, "Done") { onDone(picked.toSet()); dialog.dismiss() }, col.lp(12))

        dialog.setContentView(col)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        dialog.show()
        a.lifecycleScope.launch {
            val apps = withContext(Dispatchers.IO) { installedApps(a) }
            // chosen ones first, then the ones that usually work, then everything else, each A to Z
            all = apps.sortedWith(compareBy<AppItem>({ it.pkg !in chosen }, { !it.works }, { it.label.lowercase() }))
            filter()
        }
    }

    /** The open people sheet's "add this name" (for the Contacts picker's answer), or null when none is open. */
    var addPicked: ((String) -> Unit)? = null
        private set

    /**
     * Names as chips with ✕, a box to type one, and "Pick from contacts" ([pickContact] opens Android's contact picker;
     * its answer comes back through [addPicked]). [raw] and the result are the comma list Prefs keeps.
     */
    fun pickPeople(a: AppCompatActivity, title: String, help: String, raw: String, pickContact: () -> Unit, onSave: (String) -> Unit) {
        val names = raw.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.toMutableList()
        val dialog = BottomSheetDialog(a, R.style.ThemeOverlay_Wingman_Sheet)
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(12)) }
        col.addView(Design.title(a, title, Design.T_TITLE), col.lp(14))
        col.addView(Design.body(a, help, Design.T_SMALL).apply { setTextColor(Design.textDim(a)) }, col.lp(6))
        val chips = ChipGroup(a)
        val empty = Design.body(a, "Nobody yet.", Design.T_SMALL).apply { setTextColor(Design.textDim(a)) }
        col.addView(chips, col.lp(12))
        col.addView(empty, col.lp(4))

        fun redraw() {
            chips.removeAllViews()
            names.forEach { n ->
                chips.addView(Chip(a).apply {
                    text = n
                    isCloseIconVisible = true
                    closeIconContentDescription = "Remove $n"
                    setOnCloseIconClickListener { names.remove(n); redraw() }
                })
            }
            empty.visibility = if (names.isEmpty()) View.VISIBLE else View.GONE
        }
        fun add(n: String) {
            val name = n.trim().trim(',')
            if (name.isNotEmpty() && names.none { it.equals(name, true) }) names += name
            redraw()
        }

        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val box = a.input("", "Type a name").apply { imeOptions = EditorInfo.IME_ACTION_DONE; isSingleLine = true }
        val addBtn = Design.tonalButton(a, "Add") { add(box.text.toString()); box.setText("") }
        box.setOnEditorActionListener { _, _, _ -> add(box.text.toString()); box.setText(""); true }
        row.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(addBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = a.dp(8) })
        col.addView(row, col.lp(14))
        col.addView(Design.tonalButton(a, "Pick from contacts") { pickContact() }, col.lp(10))
        col.addView(Design.body(a, "Wingman only gets the name you pick, never your contacts list.", Design.T_LABEL)
            .apply { setTextColor(Design.textDim(a)); gravity = Gravity.CENTER_HORIZONTAL }, col.lp(6))
        col.addView(Design.primaryButton(a, "Save") {
            add(box.text.toString())
            onSave(names.joinToString(", "))
            dialog.dismiss()
        }, col.lp(16))

        addPicked = { add(it) }
        dialog.setOnDismissListener { addPicked = null }
        redraw()
        dialog.setContentView(col)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        dialog.show()
    }
}
