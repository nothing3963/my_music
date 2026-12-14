package com.github.nothing3963.music.db

import com.github.nothing3963.music.models.Source
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Artist identity in the library DB is the normalized artist name
 * (fullwidth->halfwidth, Traditional->Simplified, uppercase): the same real-world artist from different
 * sources merges into one row. Per-source artist ids needed to open
 * that source's artist page are kept in a small JSON map
 * (`{"KUWO":"336","YOUTUBE":"UC..."}`, stored in [Artist.sourceIds]).
 */
internal fun artistKey(name: String): String = normalizeKeyPart(name)

internal fun parseSourceIds(json: String?): Map<String, String> {
    if (json.isNullOrBlank()) return emptyMap()
    return runCatching {
        Json.parseToJsonElement(json).jsonObject.mapNotNull { (k, v) ->
            v.jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() }?.let { k to it }
        }.toMap()
    }.getOrDefault(emptyMap())
}

internal fun mergeSourceIds(existingJson: String?, source: String, sourceArtistId: String?): String {
    val merged = parseSourceIds(existingJson).toMutableMap()
    if (!sourceArtistId.isNullOrBlank()) merged[source] = sourceArtistId
    return buildJsonObject {
        merged.entries.sortedBy { it.key }.forEach { (k, v) -> put(k, v) }
    }.toString()
}

/** First (source, artistId) present in [sourceIdsJson] following [order], if any. */
internal fun pickSourceArtistId(sourceIdsJson: String?, order: List<Source>): Pair<Source, String>? {
    val map = parseSourceIds(sourceIdsJson)
    for (src in order) {
        val id = map[src.name]
        if (!id.isNullOrBlank()) return src to id
    }
    return null
}
