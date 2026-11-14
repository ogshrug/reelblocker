package com.reelblocker.detect

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Detection rules: the copy bundled in the APK, or a newer one downloaded from a URL you host
 * (e.g. a raw GitHub file), so Instagram/YouTube layout changes can be fixed without reinstalling.
 */
object RulesStore {
    private const val FILE = "detection_rules.json"
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    private fun versionOf(json: String) = runCatching { JSONObject(json).optInt("version", 0) }.getOrDefault(0)

    private fun bundled(context: Context) = context.assets.open(FILE).bufferedReader().use { it.readText() }

    /** The newest valid rules: the downloaded copy if it parses and is newer than the bundled one. */
    fun load(context: Context): String {
        val base = bundled(context)
        val f = File(context.filesDir, FILE)
        if (f.exists()) {
            val dl = runCatching { f.readText() }.getOrNull()
            if (dl != null && versionOf(dl) > versionOf(base) && runCatching { DetectionRules.parse(dl) }.isSuccess) return dl
        }
        return base
    }

    fun currentVersion(context: Context) = versionOf(load(context))

    /**
     * Downloads rules from [url]. Saves them only if they parse and are newer than what's in use.
     * Returns a short human-readable result.
     */
    suspend fun update(context: Context, url: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                check(r.isSuccessful) { "HTTP ${r.code}" }
                r.body.string()
            }
            DetectionRules.parse(body) // throws if malformed
            val newV = versionOf(body)
            val curV = currentVersion(context)
            if (newV <= curV) return@runCatching "Already up to date (v$curV)"
            File(context.filesDir, FILE).writeText(body)
            "Updated rules v$curV → v$newV"
        }
    }
}
