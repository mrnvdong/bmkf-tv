package com.bmkf.tv.data.security

import java.security.MessageDigest

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data class WrongPin(val remainingAttempts: Int) : PinVerifyResult
    data class LockedOut(val remainingSeconds: Int) : PinVerifyResult
}

/**
 * Salted SHA-256 Parental Control 4-Digit PIN verifier + 5-attempt 30s brute-force lockout guard.
 */
object ParentalPinManager {

    const val PIN_LENGTH = 4
    const val MAX_FAILED_ATTEMPTS = 5
    const val LOCKOUT_DURATION_MS = 30_000L
    private const val PIN_SALT_PREFIX = "bmk_tv_parental_v1:"

    val defaultTracker = ParentalLockoutTracker()

    fun isValidPinFormat(pin: String): Boolean {
        return pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }
    }

    fun hashPin(pin: String): String {
        require(isValidPinFormat(pin)) { "Mã PIN phải gồm đúng 4 chữ số (0-9)." }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$PIN_SALT_PREFIX$pin".toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    fun verifyPin(pin: String, expectedHash: String): Boolean {
        val cleanHash = expectedHash.trim().lowercase()
        if (!isValidPinFormat(pin) || cleanHash.length != 64) return false
        val actualBytes = hashPin(pin).toByteArray(Charsets.UTF_8)
        val expectedBytes = cleanHash.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(actualBytes, expectedBytes)
    }
}

class ParentalLockoutTracker(
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private var failedAttempts: Int = 0
    private var lockedUntilEpochMs: Long = 0L

    fun remainingLockoutSeconds(nowMs: Long = clockMs()): Int = synchronized(lock) {
        val diff = lockedUntilEpochMs - nowMs
        if (diff <= 0L) 0 else ((diff + 999L) / 1000L).toInt()
    }

    fun isLockedOut(nowMs: Long = clockMs()): Boolean = remainingLockoutSeconds(nowMs) > 0

    fun reset() = synchronized(lock) {
        failedAttempts = 0
        lockedUntilEpochMs = 0L
    }

    fun attemptVerify(
        pin: String,
        expectedHash: String,
        nowMs: Long = clockMs()
    ): PinVerifyResult = synchronized(lock) {
        val activeLockSec = remainingLockoutSeconds(nowMs)
        if (activeLockSec > 0) {
            return PinVerifyResult.LockedOut(activeLockSec)
        }

        if (ParentalPinManager.verifyPin(pin, expectedHash)) {
            failedAttempts = 0
            lockedUntilEpochMs = 0L
            return PinVerifyResult.Success
        }

        failedAttempts += 1
        if (failedAttempts >= ParentalPinManager.MAX_FAILED_ATTEMPTS) {
            failedAttempts = 0
            lockedUntilEpochMs = nowMs + ParentalPinManager.LOCKOUT_DURATION_MS
            val sec = ((ParentalPinManager.LOCKOUT_DURATION_MS + 999L) / 1000L).toInt()
            return PinVerifyResult.LockedOut(sec)
        }

        return PinVerifyResult.WrongPin(
            remainingAttempts = ParentalPinManager.MAX_FAILED_ATTEMPTS - failedAttempts
        )
    }
}
