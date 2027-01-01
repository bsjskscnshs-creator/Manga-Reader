package com.example.core

import org.json.JSONObject

/**
 * Null-safe JSON parsing helpers for Supabase PostgREST responses.
 * Prevents Android org.json.JSONObject.optString(...) from turning JSON `null`
 * into the literal string `"null"`, and guards against Double.NaN / Float.NaN.
 */
object SafeJson {

    fun string(obj: JSONObject, key: String, default: String = ""): String {
        if (!obj.has(key) || obj.isNull(key)) return default
        val raw = obj.opt(key) ?: return default
        if (raw === JSONObject.NULL) return default
        val text = raw.toString().trim()
        return if (text.isEmpty() || text.equals("null", ignoreCase = true)) default else text
    }

    fun nullableString(obj: JSONObject, key: String): String? {
        val value = string(obj, key, "")
        return value.ifBlank { null }
    }

    fun double(obj: JSONObject, key: String, default: Double = 0.0): Double {
        if (!obj.has(key) || obj.isNull(key)) return default
        val raw = obj.opt(key) ?: return default
        val parsed = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.trim().toDoubleOrNull()
            else -> null
        }
        return if (parsed != null && parsed.isFinite()) parsed else default
    }

    fun float(obj: JSONObject, key: String, default: Float = 0f): Float {
        val value = double(obj, key, default.toDouble()).toFloat()
        return if (value.isFinite()) value else default
    }

    fun int(obj: JSONObject, key: String, default: Int = 0): Int {
        if (!obj.has(key) || obj.isNull(key)) return default
        val raw = obj.opt(key) ?: return default
        return when (raw) {
            is Number -> raw.toDouble().takeIf { it.isFinite() }?.toInt() ?: default
            is String -> raw.trim().toIntOrNull() ?: raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt() ?: default
            else -> default
        }
    }

    fun long(obj: JSONObject, key: String, default: Long = 0L): Long {
        if (!obj.has(key) || obj.isNull(key)) return default
        val raw = obj.opt(key) ?: return default
        return when (raw) {
            is Number -> raw.toDouble().takeIf { it.isFinite() }?.toLong() ?: default
            is String -> raw.trim().toLongOrNull() ?: raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong() ?: default
            else -> default
        }
    }

    fun bool(obj: JSONObject, key: String, default: Boolean = false): Boolean {
        if (!obj.has(key) || obj.isNull(key)) return default
        val raw = obj.opt(key) ?: return default
        return when (raw) {
            is Boolean -> raw
            is Number -> raw.toInt() != 0
            is String -> when (raw.trim().lowercase()) {
                "true", "1", "yes", "t" -> true
                "false", "0", "no", "f" -> false
                else -> default
            }
            else -> default
        }
    }

    /**
     * Returns a clean HTTPS/HTTP URL string, or empty string if null/literal "null"/invalid.
     */
    fun safeImageUrl(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return ""
        return if (trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("content://", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true)
        ) {
            trimmed
        } else {
            ""
        }
    }
}
