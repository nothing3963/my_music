package com.github.nothing3963.music.network

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

object JsonX {
    fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    fun JsonElement?.arr(): JsonArray? = this as? JsonArray
    fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
    fun JsonElement?.lng(): Long? = (this as? JsonPrimitive)?.longOrNull
    fun JsonElement?.dbl(): Double? = (this as? JsonPrimitive)?.doubleOrNull
    fun JsonElement?.bool(): Boolean? = (this as? JsonPrimitive)?.content?.let {
        when (it) { "true" -> true; "false" -> false; else -> null }
    }

    fun JsonObject?.jj(key: String): JsonElement? = (this as? Map<String, JsonElement>)?.get(key)
    fun JsonElement?.path(vararg keys: String): JsonElement? {
        var cur: JsonElement? = this
        for (k in keys) cur = cur.obj()?.jj(k)
        return cur
    }

    fun JsonElement?.isNull(): Boolean = this == null || this == JsonNull

    fun thumbnailUrlOf(node: JsonElement?): String? {
        var best: String? = null
        fun walk(e: JsonElement?) {
            when (e) {
                is JsonObject -> e.forEach { (k, v) ->
                    if (k == "thumbnails" && v is JsonArray) {
                        v.lastOrNull()?.obj()?.get("url")?.str()?.let { best = it }
                    } else walk(v)
                }
                is JsonArray -> e.forEach { walk(it) }
                else -> {}
            }
        }
        walk(node)
        return best
    }
}

/** Duration text like "3:45" or "1:02:30" -> seconds, -1 when unknown. */
fun parseDurationText(text: String?): Long {
    if (text.isNullOrBlank()) return -1
    val parts = text.trim().split(":")
    return try {
        parts.fold(0L) { acc, p -> acc * 60 + p.toLong() }
    } catch (e: Exception) {
        -1
    }
}
