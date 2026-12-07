package com.nuvio.app.features.family

import com.nuvio.app.core.network.FamilyServerConfig
import com.nuvio.app.core.network.createApiHttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** A refusal from the family server. [code] is the server's reason ("weak_pin", "admin_auth_required", "version_conflict"…). */
internal class FamilyApiException(val code: String) : Exception(code)

/**
 * Calls the household's family functions. Only the publishable key is sent; every function authenticates the device with its
 * secret and, for parent actions, a short parent session. Nothing here logs request bodies, URLs or tokens.
 */
internal object FamilyApi {
    private val client by lazy { createApiHttpClient() }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    val configured: Boolean get() = FamilyServerConfig.URL.isNotBlank() && FamilyServerConfig.KEY.isNotBlank()

    suspend fun call(function: String, args: Map<String, JsonElement>): JsonElement {
        if (!configured) throw FamilyApiException("not_configured")
        val response = client.post("${FamilyServerConfig.URL.trimEnd('/')}/rest/v1/rpc/$function") {
            header("apikey", FamilyServerConfig.KEY)
            contentType(ContentType.Application.Json)
            setBody(JsonObject(args).toString())
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val message = runCatching { json.parseToJsonElement(text).jsonObject["message"] as? JsonPrimitive }.getOrNull()?.contentOrNull
            throw FamilyApiException(message?.takeIf { it.length < 60 && it.none(Char::isWhitespace) } ?: "server_${response.status.value}")
        }
        return if (text.isBlank()) JsonNull else json.parseToJsonElement(text)
    }
}

internal fun jsonOf(vararg pairs: Pair<String, Any?>): Map<String, JsonElement> = pairs.associate { (k, v) ->
    k to when (v) {
        null -> JsonNull
        is JsonElement -> v
        is String -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        else -> JsonPrimitive(v.toString())
    }
}
