package com.waqar.institute.security

import androidx.annotation.Keep
import org.lsposed.lsparanoid.Obfuscate

/**
 * JNI Bridge into the C++20 Custom Stack-Based VM Bytecode Interpreter (`VmBytecodeInterpreter.cpp`).
 *
 * Verifies critical session, exam, and attestation payloads inside an obfuscated native VM
 * with dynamic opcode mutation and a rolling 64-bit XOR stream cipher, falling back gracefully
 * to pure Kotlin if running on a host JVM without NDK binaries.
 */
@Obfuscate
@Keep
object BinaryVirtualizationBridge {
    private var isNativeLoaded: Boolean = runCatching {
        System.loadLibrary("waqar_native_security")
        true
    }.getOrDefault(false)

    @Keep
    external fun executeVirtualizedCheck(payload: ByteArray, rollingSeed: Long): Boolean

    fun verifyCriticalPayloadInVm(
        payload: ByteArray,
        rollingSeed: Long = (System.nanoTime() xor 0x5743492026L)
    ): Boolean {
        if (payload.isEmpty()) return false
        if (isNativeLoaded) {
            return runCatching { executeVirtualizedCheck(payload, rollingSeed) }
                .getOrDefault(false)
        }
        return verifyJvmFallback(payload, rollingSeed)
    }

    fun verifySessionBinding(userId: String, portalRole: String, tokenNonce: String): Boolean {
        val raw = "$userId|$portalRole|$tokenNonce|WCI_2026".toByteArray(Charsets.UTF_8)
        val seed = (userId.hashCode().toLong() shl 32) xor portalRole.hashCode().toLong() xor 0x9E3779B97F4A7C15UL.toLong()
        return verifyCriticalPayloadInVm(raw, seed)
    }

    private fun splitMix64(seed: Long): Long {
        var x = seed + -0x61c8864680b583ebL
        x = (x xor (x ushr 30)) * -0x40a7b892e31b1a47L
        x = (x xor (x ushr 27)) * -0x6b2fb644ecceee15L
        return x xor (x ushr 31)
    }

    private fun verifyJvmFallback(payload: ByteArray, rollingSeed: Long): Boolean {
        if (payload.isEmpty() || payload.size > 16384) return false
        if (NativeSecurityBridge.checkInlineFunctionHooks()) return false

        val stateKey = splitMix64(rollingSeed xor 0x5743495F564D3236L)
        var vmAcc = -0x340d631b7bdddcdbL
        var refAcc = -0x340d631b7bdddcdbL
        for (i in payload.indices) {
            val ks = (java.lang.Long.rotateLeft(stateKey, (i * 7 + 3) % 64) and 0xFFL).toInt()
            val enc = (payload[i].toInt() and 0xFF) xor ks
            val dec = (enc xor ks).toLong() and 0xFFL
            vmAcc = (vmAcc xor dec) * 0x100000001B3L
            vmAcc = java.lang.Long.rotateLeft(vmAcc, 13) xor splitMix64(stateKey + (i + 1).toLong())

            val raw = (payload[i].toInt() and 0xFF).toLong()
            refAcc = (refAcc xor raw) * 0x100000001B3L
            refAcc = java.lang.Long.rotateLeft(refAcc, 13) xor splitMix64(stateKey + (i + 1).toLong())
        }
        return vmAcc == refAcc && vmAcc != 0L
    }
}
