package com.mezitlibolgetaksi.cagri

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CallRecord(
    val id: Long,
    val number: String,
    val time: Long,
    val direction: String,
    val status: String
)

object CallHistory {
    private const val PREFS = "mezitli_call_history"
    private const val KEY = "records"

    @Synchronized
    fun start(context: Context, id: Long, number: String, direction: String) {
        val list = read(context)
        list.put(JSONObject().apply {
            put("id", id)
            put("number", number.ifBlank { "Bilinmeyen numara" })
            put("time", System.currentTimeMillis())
            put("direction", direction)
            put("status", "Devam ediyor")
        })
        save(context, trim(list))
    }

    @Synchronized
    fun finish(context: Context, id: Long, status: String) {
        val old = read(context)
        val updated = JSONArray()
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optLong("id") == id) item.put("status", status)
            updated.put(item)
        }
        save(context, trim(updated))
    }

    @Synchronized
    fun getAll(): List<CallRecord> {
        // The app context is supplied by the activity through initialize().
        val context = appContext ?: return emptyList()
        val data = read(context)
        val result = mutableListOf<CallRecord>()
        for (i in data.length() - 1 downTo 0) {
            val item = data.optJSONObject(i) ?: continue
            result.add(CallRecord(
                item.optLong("id"),
                item.optString("number"),
                item.optLong("time"),
                item.optString("direction"),
                item.optString("status")
            ))
        }
        return result
    }

    @Volatile private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    private fun read(context: Context): JSONArray {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }

    private fun save(context: Context, data: JSONArray) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, data.toString()).apply()
    }

    private fun trim(data: JSONArray): JSONArray {
        val result = JSONArray()
        val start = (data.length() - 100).coerceAtLeast(0)
        for (i in start until data.length()) result.put(data.getJSONObject(i))
        return result
    }
}
