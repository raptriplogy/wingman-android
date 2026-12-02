package com.wingman.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * In-app reporting of offensive / harmful AI replies (required by Google Play's AI-Generated Content policy).
 * Reports are kept on the phone and sent to the developer's report endpoint (REPORT_URL, set at build time), or, with
 * no REPORT_URL, to Wingman's own server (POST /wingman/report).
 * Only the flagged replies and the reason are sent, never the chat itself.
 */
object Reports {
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()

    suspend fun send(reason: String, replies: List<String>, mood: String): Boolean = withContext(Dispatchers.IO) {
        val o = JSONObject()
            .put("time", System.currentTimeMillis())
            .put("reason", reason)
            .put("replies", JSONArray(replies.map { it.take(500) }))
            .put("mood", mood.take(80))
            .put("app", "wingman")
            .put("version", com.wingman.app.BuildConfig.VERSION_CODE)
        // keep a local copy (last 50)
        val arr = JSONArray(Prefs.raw().getString("reports", "[]"))
        arr.put(o)
        val trimmed = JSONArray()
        for (i in maxOf(0, arr.length() - 50) until arr.length()) trimmed.put(arr.get(i))
        Prefs.raw().edit().putString("reports", trimmed.toString()).apply()

        val url = com.wingman.app.BuildConfig.REPORT_URL
        if (url.isBlank()) return@withContext Voxtale.report(o)
        runCatching {
            http.newCall(
                Request.Builder().url(url)
                    .post(o.toString().toRequestBody("application/json".toMediaType()))
                    .build()
            ).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }
}
