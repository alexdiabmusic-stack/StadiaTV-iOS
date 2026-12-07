package com.nuvio.app.features.family

import kotlinx.serialization.Serializable

/**
 * The household parental PIN, as stored on a device. Only a PBKDF2-HMAC-SHA256 verifier is kept (never the PIN), in the
 * platform's secure store (Keychain on Apple platforms). The family server keeps its own bcrypt verifier and is the authority
 * for administrative changes; the local verifier lets a parent unlock the device while it is offline.
 */
@Serializable
data class PinVerifier(val saltHex: String, val hashHex: String, val iterations: Int = ParentalPin.ITERATIONS)

/** Failed-attempt state, kept next to the verifier. */
@Serializable
data class PinAttemptState(val failures: Int = 0, val lockedUntilMs: Long = 0)

object ParentalPin {
    const val ITERATIONS = 60_000
    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 8

    /** PINs a parent may not choose (too easy to guess). */
    private val weak = setOf("0000", "1111", "1234", "4321", "2222", "3333", "4444", "5555", "6666", "7777", "8888", "9999", "1212", "0123", "123456", "000000", "111111", "654321")

    fun validate(pin: String): String? = when {
        pin.length !in MIN_LENGTH..MAX_LENGTH || pin.any { !it.isDigit() } -> "Use $MIN_LENGTH to $MAX_LENGTH digits"
        pin in weak -> "Choose a less obvious PIN"
        else -> null
    }

    fun create(pin: String, salt: ByteArray): PinVerifier =
        PinVerifier(salt.toHex(), Pbkdf2.sha256(pin.encodeToByteArray(), salt, ITERATIONS, 32).toHex())

    fun verify(pin: String, verifier: PinVerifier): Boolean {
        val salt = verifier.saltHex.hexToBytes()
        val actual = Pbkdf2.sha256(pin.encodeToByteArray(), salt, verifier.iterations, 32)
        return constantTimeEquals(actual, verifier.hashHex.hexToBytes())
    }

    /**
     * Lockout after repeated failures: 5 free tries, then 1, 5, 15 and 60 minutes. Returns the new state; when
     * [PinAttemptState.lockedUntilMs] is in the future no attempt may be checked.
     */
    fun afterAttempt(state: PinAttemptState, success: Boolean, nowMs: Long): PinAttemptState {
        if (success) return PinAttemptState()
        val failures = state.failures + 1
        val lockMinutes = when {
            failures < 5 -> 0
            failures == 5 -> 1
            failures == 6 -> 5
            failures == 7 -> 15
            else -> 60
        }
        return PinAttemptState(failures, if (lockMinutes > 0) nowMs + lockMinutes * 60_000L else 0)
    }

    fun isLocked(state: PinAttemptState, nowMs: Long): Boolean = nowMs < state.lockedUntilMs

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}

fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
fun String.hexToBytes(): ByteArray = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }

/** SHA-256, HMAC-SHA256 and PBKDF2 in plain Kotlin, so every platform hashes the same way. Checked against RFC test vectors. */
object Sha256 {
    private val K = longArrayOf(
        0x428a2f98L, 0x71374491L, 0xb5c0fbcfL, 0xe9b5dba5L, 0x3956c25bL, 0x59f111f1L, 0x923f82a4L, 0xab1c5ed5L,
        0xd807aa98L, 0x12835b01L, 0x243185beL, 0x550c7dc3L, 0x72be5d74L, 0x80deb1feL, 0x9bdc06a7L, 0xc19bf174L,
        0xe49b69c1L, 0xefbe4786L, 0x0fc19dc6L, 0x240ca1ccL, 0x2de92c6fL, 0x4a7484aaL, 0x5cb0a9dcL, 0x76f988daL,
        0x983e5152L, 0xa831c66dL, 0xb00327c8L, 0xbf597fc7L, 0xc6e00bf3L, 0xd5a79147L, 0x06ca6351L, 0x14292967L,
        0x27b70a85L, 0x2e1b2138L, 0x4d2c6dfcL, 0x53380d13L, 0x650a7354L, 0x766a0abbL, 0x81c2c92eL, 0x92722c85L,
        0xa2bfe8a1L, 0xa81a664bL, 0xc24b8b70L, 0xc76c51a3L, 0xd192e819L, 0xd6990624L, 0xf40e3585L, 0x106aa070L,
        0x19a4c116L, 0x1e376c08L, 0x2748774cL, 0x34b0bcb5L, 0x391c0cb3L, 0x4ed8aa4aL, 0x5b9cca4fL, 0x682e6ff3L,
        0x748f82eeL, 0x78a5636fL, 0x84c87814L, 0x8cc70208L, 0x90befffaL, 0xa4506cebL, 0xbef9a3f7L, 0xc67178f2L,
    ).let { arr -> IntArray(arr.size) { arr[it].toInt() } }

    fun digest(message: ByteArray): ByteArray {
        val h = longArrayOf(0x6a09e667L, 0xbb67ae85L, 0x3c6ef372L, 0xa54ff53aL, 0x510e527fL, 0x9b05688cL, 0x1f83d9abL, 0x5be0cd19L).let { arr -> IntArray(8) { arr[it].toInt() } }
        val bitLen = message.size.toLong() * 8
        val padLen = ((message.size + 9 + 63) / 64) * 64
        val padded = message.copyOf(padLen)
        padded[message.size] = 0x80.toByte()
        for (i in 0 until 8) padded[padLen - 1 - i] = (bitLen ushr (8 * i)).toByte()
        val w = IntArray(64)
        for (chunk in 0 until padLen / 64) {
            for (i in 0 until 16) {
                val o = chunk * 64 + i * 4
                w[i] = ((padded[o].toInt() and 0xff) shl 24) or ((padded[o + 1].toInt() and 0xff) shl 16) or
                    ((padded[o + 2].toInt() and 0xff) shl 8) or (padded[o + 3].toInt() and 0xff)
            }
            for (i in 16 until 64) {
                val s0 = w[i - 15].rotateRight(7) xor w[i - 15].rotateRight(18) xor (w[i - 15] ushr 3)
                val s1 = w[i - 2].rotateRight(17) xor w[i - 2].rotateRight(19) xor (w[i - 2] ushr 10)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }
            var a = h[0]; var b = h[1]; var c = h[2]; var d = h[3]; var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
            for (i in 0 until 64) {
                val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
                val ch = (e and f) xor (e.inv() and g)
                val t1 = hh + s1 + ch + K[i] + w[i]
                val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val t2 = s0 + maj
                hh = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2
            }
            h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
        }
        return ByteArray(32) { (h[it / 4] ushr (24 - 8 * (it % 4))).toByte() }
    }

    fun hmac(key: ByteArray, message: ByteArray): ByteArray {
        val k = (if (key.size > 64) digest(key) else key).copyOf(64)
        val inner = ByteArray(64) { (k[it].toInt() xor 0x36).toByte() }
        val outer = ByteArray(64) { (k[it].toInt() xor 0x5c).toByte() }
        return digest(outer + digest(inner + message))
    }
}

object Pbkdf2 {
    fun sha256(password: ByteArray, salt: ByteArray, iterations: Int, length: Int): ByteArray {
        val out = ByteArray(length)
        var block = 1
        var offset = 0
        while (offset < length) {
            var u = Sha256.hmac(password, salt + byteArrayOf((block ushr 24).toByte(), (block ushr 16).toByte(), (block ushr 8).toByte(), block.toByte()))
            val t = u.copyOf()
            repeat(iterations - 1) {
                u = Sha256.hmac(password, u)
                for (i in t.indices) t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
            }
            val n = minOf(32, length - offset)
            t.copyInto(out, offset, 0, n)
            offset += n
            block++
        }
        return out
    }
}
