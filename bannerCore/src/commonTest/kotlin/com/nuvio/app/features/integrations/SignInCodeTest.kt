package com.nuvio.app.features.integrations

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SignInCodeTest {
    private val payload = """{"cookies":{"letterboxd.user.CSRF":"abc","com.xk72.webparts.csrf":"x=y; z"},"userAgent":"Mozilla/5.0 (iPhone) é","username":"zoë"}"""

    private fun ok(result: SignInCode.Result): SignInCode.Parsed = (result as SignInCode.Result.Ok).parsed

    @Test
    fun aCodeCarriesTheSignInUnchanged() {
        val code = SignInCode.encode("letterboxd", payload)
        assertTrue(code.startsWith("BTV1.letterboxd."))
        val parsed = ok(SignInCode.decode(code))
        assertEquals("letterboxd", parsed.linkId)
        assertEquals(payload, parsed.payload)
    }

    @Test
    fun pastedWhitespaceQuotesAndWrappingAreIgnored() {
        val code = SignInCode.encode("serializd", payload)
        val wrapped = "  \"" + code.chunked(40).joinToString("\n") + "\"  \n"
        assertEquals(payload, ok(SignInCode.decode(wrapped, expectedLinkId = "serializd")).payload)
    }

    @Test
    fun aCutShortOrChangedCodeIsRefusedWithAMessage() {
        val code = SignInCode.encode("letterboxd", payload)
        val cut = SignInCode.decode(code.dropLast(12))
        assertIs<SignInCode.Result.Bad>(cut)
        val changed = code.replaceFirst("letterboxd.", "letterboxd.A")
        assertIs<SignInCode.Result.Bad>(SignInCode.decode(changed))
    }

    @Test
    fun aCodeForAnotherServiceIsRefusedByName() {
        val result = SignInCode.decode(SignInCode.encode("serializd", payload), expectedLinkId = "letterboxd")
        val bad = assertIs<SignInCode.Result.Bad>(result)
        assertTrue("Serializd" in bad.reason && "Letterboxd" in bad.reason)
    }

    @Test
    fun anythingElseIsNotACode() {
        assertIs<SignInCode.Result.Bad>(SignInCode.decode(""))
        assertIs<SignInCode.Result.Bad>(SignInCode.decode("https://letterboxd.com/zoe/"))
        assertIs<SignInCode.Result.Bad>(SignInCode.decode("BTV1.letterboxd.!!!.00000000"))
    }

    @Test
    fun theChecksumIsTheStandardCrc32() {
        // The published check value of CRC-32 is cbf43926 for "123456789".
        assertEquals("cbf43926", SignInCode.crc32Hex("123456789"))
    }
}
