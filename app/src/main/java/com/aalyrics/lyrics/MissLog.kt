package com.aalyrics.lyrics

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Songs that were played without synced lyrics, kept on the phone so the user can see what is
 * missing (and sync it). Only songs actually played are recorded, never the queue.
 */
class MissLog(context: Context) {
    data class Entry(val title: String, val artist: String, val plays: Int, val lastPlayed: Long, val hasText: Boolean)

    private val file = File(context.filesDir, "missing_lyrics.json")

    @Synchronized
    fun record(title: String, artist: String, hasText: Boolean) {
        val all = read()
        val key = SyncSettings.keyFor(title, artist)
        val old = all.optJSONObject(key)
        all.put(key, JSONObject().put("t", title).put("a", artist).put("n", (old?.optInt("n") ?: 0) + 1)
            .put("at", System.currentTimeMillis()).put("text", hasText))
        write(all)
    }

    @Synchronized
    fun remove(title: String, artist: String) {
        val all = read()
        if (all.remove(SyncSettings.keyFor(title, artist)) != null) write(all)
    }

    /** Most played first. */
    @Synchronized
    fun list(): List<Entry> {
        val all = read()
        return all.keys().asSequence().mapNotNull { all.optJSONObject(it) }
            .map { Entry(it.optString("t"), it.optString("a"), it.optInt("n"), it.optLong("at"), it.optBoolean("text")) }
            .sortedWith(compareByDescending<Entry> { it.plays }.thenByDescending { it.lastPlayed })
            .toList()
    }

    private fun read(): JSONObject = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())

    private fun write(all: JSONObject) {
        // Keep the file small: drop the oldest beyond a few hundred songs.
        if (all.length() > MAX_ENTRIES) {
            all.keys().asSequence().sortedBy { all.optJSONObject(it)?.optLong("at") ?: 0L }.take(all.length() - MAX_ENTRIES).toList().forEach(all::remove)
        }
        file.writeText(all.toString())
    }

    private companion object {
        const val MAX_ENTRIES = 500
    }
}
