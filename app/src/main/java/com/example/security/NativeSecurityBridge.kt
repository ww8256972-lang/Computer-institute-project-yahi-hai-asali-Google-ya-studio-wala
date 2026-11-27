package com.example.security

import android.content.Context
import androidx.annotation.Keep
import com.waqar.institute.security.NativeSecurityBridge as WaqarNativeSecurityBridge
import org.lsposed.lsparanoid.Obfuscate

/**
 * Dynamic JNI `RegisterNatives` Bridge (`com.example.security.NativeSecurityBridge`).
 *
 * All native methods in this object are bound dynamically inside C++20 `JNI_OnLoad`
 * (`app/src/main/cpp/native-security.cpp`) with `-fvisibility=hidden -s -flto`,
 * leaving zero exported `Java_com_example_...` symbols in `.dynsym` when inspected
 * in IDA Pro, Ghidra, or MT Manager.
 */
@Obfuscate
@Keep
object NativeSecurityBridge {
    private var nativeLoaded = false

    init {
        nativeLoaded = runCatching {
            System.loadLibrary("waqar_native_security")
            true
        }.getOrDefault(false)
    }

    @Keep
    @JvmStatic
    external fun verifyEnvironmentIntegrity(context: Context): Boolean

    @Keep
    @JvmStatic
    external fun deriveKeyMaterial(): ByteArray

    fun isEnvironmentIntact(context: Context): Boolean {
        return if (nativeLoaded) {
            runCatching { verifyEnvironmentIntegrity(context.applicationContext) }
                .getOrDefault(false)
        } else {
            WaqarNativeSecurityBridge.initializeDefenseGradeSecurity(context).apkSignatureIntact
        }
    }

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val FALLBACK_MASK_ALIAS = "wci_native_bridge_hw_mask_v1"

    private val processEphemeralMask: ByteArray by lazy {
        ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
    }

    fun getHardwareDerivedKeyMask(): ByteArray {
        if (nativeLoaded) {
            val nativeMask = runCatching { deriveKeyMaterial() }.getOrNull()
            if (nativeMask != null && nativeMask.isNotEmpty()) {
                return nativeMask
            }
        }
        return runCatching {
            val ks = java.security.KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val secretKey = (ks.getEntry(FALLBACK_MASK_ALIAS, null) as? java.security.KeyStore.SecretKeyEntry)?.secretKey
                ?: run {
                    val kg = javax.crypto.KeyGenerator.getInstance(
                        android.security.keystore.KeyProperties.KEY_ALGORITHM_HMAC_SHA256,
                        ANDROID_KEYSTORE
                    )
                    kg.init(
                        android.security.keystore.KeyGenParameterSpec.Builder(
                            FALLBACK_MASK_ALIAS,
                            android.security.keystore.KeyProperties.PURPOSE_SIGN
                        )
                            .setKeySize(256)
                            .build()
                    )
                    kg.generateKey()
                }
            val mac = javax.crypto.Mac.getInstance("HmacSHA256")
            mac.init(secretKey)
            mac.doFinal(
                "${android.os.Build.BOARD}|${android.os.Build.HARDWARE}|${android.os.Build.MODEL}"
                    .toByteArray(Charsets.UTF_8)
            )
        }.getOrElse {
            processEphemeralMask.copyOf()
        }
    }
}
