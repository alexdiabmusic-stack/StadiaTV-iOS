package com.nuvio.app.features.integrations

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * A sign-in that can be handed from one of the member's devices to another (Letterboxd, Serializd).
 *
 * The member signs in once, on whichever device suits it (a phone has the web view Letterboxd needs, a television has no keyboard),
 * and copies a short "sign-in code" to the other device, which runs its ordinary connect with what it was handed. Nothing about how
 * an integration works changes, and nothing goes through any server: the code travels by the clipboard or the home network.
 */
interface LinkableIntegration {
    /** A short stable name (`letterboxd`, `serializd`), carried in the code so a code is only accepted by the integration it came from. */
    val linkId: String

    /** This profile's sign-in as an opaque string, or null when it is not connected here. */
    fun exportLink(profileId: Int): String?

    /** Connects this profile from another device's [payload] (or disconnects it when [payload] is null). True when it is connected afterwards. */
    suspend fun importLink(profileId: Int, payload: String?): Boolean

    /** True when the profile is connected on this device. */
    fun isConnected(profileId: Int): Boolean = exportLink(profileId) != null
}

/**
 * The text form of one sign-in: `BTV1.<integration>.<base64url sign-in>.<checksum>`. The checksum is not security (the code is as
 * sensitive as a password and is shown as such); it only catches a paste that was cut short or wrapped, so a damaged code is refused
 * with a clear message instead of failing later inside the site's own sign-in.
 */
object SignInCode {
    const val PREFIX = "BTV1"

    data class Parsed(val linkId: String, val payload: String)

    sealed interface Result {
        data class Ok(val parsed: Parsed) : Result
        /** [reason] is a sentence for the member. */
        data class Bad(val reason: String) : Result
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun encode(linkId: String, payload: String): String {
        require(linkId.isNotEmpty() && linkId.all { it.isLetterOrDigit() || it == '-' }) { "Invalid integration name" }
        val body = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(payload.encodeToByteArray())
        return "$PREFIX.$linkId.$body.${checksum(linkId, body)}"
    }

    /** Reads what the member pasted. Spaces, line breaks and surrounding quotes are ignored; [expectedLinkId] rejects a code for another service. */
    @OptIn(ExperimentalEncodingApi::class)
    fun decode(text: String, expectedLinkId: String? = null): Result {
        val cleaned = text.filterNot { it.isWhitespace() }.trim('"', '\'', '`')
        if (cleaned.isEmpty()) return Result.Bad("Nothing was pasted.")
        val parts = cleaned.split('.')
        if (parts.size != 4 || parts[0] != PREFIX) return Result.Bad("That is not a BannerTV sign-in code. Copy it from \"Copy sign-in code\" in BannerTV on your phone.")
        val (_, linkId, body, check) = parts
        if (expectedLinkId != null && linkId != expectedLinkId) return Result.Bad("That code is for ${label(linkId)}, not ${label(expectedLinkId)}.")
        if (!check.equals(checksum(linkId, body), ignoreCase = true)) return Result.Bad("The code looks cut short or changed. Copy it again and paste the whole thing.")
        val payload = runCatching { Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).decode(body).decodeToString(throwOnInvalidSequence = true) }
            .getOrNull() ?: return Result.Bad("The code could not be read. Copy it again.")
        return Result.Ok(Parsed(linkId, payload))
    }

    private fun label(linkId: String) = when (linkId) {
        "letterboxd" -> "Letterboxd"
        "serializd" -> "Serializd"
        else -> linkId
    }

    /** CRC-32 of "<integration>.<body>", as eight lower-case hex digits. */
    internal fun checksum(linkId: String, body: String): String = crc32Hex("$linkId.$body")

    /** The standard CRC-32 (the zip / PNG one) of [text]'s UTF-8 bytes. */
    internal fun crc32Hex(text: String): String {
        var crc = 0xFFFFFFFFL
        for (byte in text.encodeToByteArray()) {
            crc = crc xor (byte.toLong() and 0xFF)
            repeat(8) { crc = if (crc and 1L != 0L) (crc ushr 1) xor 0xEDB88320L else crc ushr 1 }
        }
        return (crc xor 0xFFFFFFFFL).toString(16).padStart(8, '0')
    }
}
