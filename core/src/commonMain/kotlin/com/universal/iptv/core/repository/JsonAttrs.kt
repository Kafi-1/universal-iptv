package com.universal.iptv.core.repository

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal fun encodeAttrs(attrs: Map<String, String>): String {
    if (attrs.isEmpty()) return "{}"
    return JsonObject(attrs.mapValues { JsonPrimitive(it.value) }).toString()
}

internal fun decodeAttrs(json: String?): Map<String, String> {
    if (json.isNullOrBlank() || json == "{}") return emptyMap()
    return runCatching {
        (Json.parseToJsonElement(json) as? JsonObject)
            ?.mapNotNull { (k, v) ->
                when (v) {
                    is JsonPrimitive -> v.contentOrNull?.let { k to it }
                    else -> null
                }
            }
            ?.toMap()
            .orEmpty()
    }.getOrDefault(emptyMap())
}
