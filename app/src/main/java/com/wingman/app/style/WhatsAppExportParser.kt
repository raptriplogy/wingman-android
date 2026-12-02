package com.wingman.app.style

import java.io.InputStream
import java.util.zip.ZipInputStream

/** Reads WhatsApp "Export chat" files (.txt, or the .zip you get when exporting with media). */
object WhatsAppExportParser {

    data class Msg(val sender: String, val text: String)

    // 12/03/24, 9:41 pm - Name: text      (Android)
    private val androidLine = Regex(
        """^(\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}),?\s+(\d{1,2}[:.]\d{2}(?:[:.]\d{2})?(?:\s?[aApP]\.?\s?[mM]\.?)?)\s+-\s+([^:]{1,60}?):\s(.*)$"""
    )
    // [12/03/24, 9:41:05 PM] Name: text  (iPhone)
    private val iosLine = Regex("""^\[(\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}),?\s+([^\]]+)]\s([^:]{1,60}?):\s(.*)$""")

    private val junk = listOf(
        "<media omitted>", "image omitted", "video omitted", "audio omitted", "sticker omitted", "gif omitted",
        "document omitted", "this message was deleted", "you deleted this message", "missed voice call",
        "missed video call", "null", "<attached:", "waiting for this message", "contact card omitted"
    )

    fun readText(input: InputStream, isZip: Boolean): String {
        if (!isZip) return input.bufferedReader().readText()
        ZipInputStream(input).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                if (!e.isDirectory && e.name.endsWith(".txt", ignoreCase = true)) {
                    return zip.bufferedReader().readText()
                }
                e = zip.nextEntry
            }
        }
        return ""
    }

    fun parse(raw: String): List<Msg> {
        val out = mutableListOf<Pair<String, StringBuilder>>()
        raw.replace("‎", "").replace("‏", "").replace(' ', ' ').replace(' ', ' ')
            .lineSequence()
            .forEach { line ->
                val m = androidLine.matchEntire(line) ?: iosLine.matchEntire(line)
                if (m != null) {
                    out += m.groupValues[3].trim() to StringBuilder(m.groupValues[4])
                } else if (out.isNotEmpty() && line.isNotBlank()) {
                    out.last().second.append('\n').append(line) // multi-line message
                }
            }
        return out.mapNotNull { (sender, sb) ->
            val text = sb.toString().replace("<This message was edited>", "").trim()
            val low = text.lowercase()
            if (text.length < 2 || junk.any { low.contains(it) }) null else Msg(sender, text)
        }
    }

    /** Senders by number of messages, most active first. */
    fun senders(msgs: List<Msg>): List<Pair<String, Int>> =
        msgs.groupingBy { it.sender }.eachCount().toList().sortedByDescending { it.second }
}
