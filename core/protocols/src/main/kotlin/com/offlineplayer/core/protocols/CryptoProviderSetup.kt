package com.offlineplayer.core.protocols

import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

/**
 * Replaces Android's stripped built-in BouncyCastle provider with the full bundled
 * bcprov-jdk18on provider so SSHJ supports modern key exchanges, ciphers, and Ed25519.
 */
object CryptoProviderSetup {
    @Volatile
    private var initialized = false

    fun ensureBouncyCastle() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            runCatching {
                Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
                Security.insertProviderAt(BouncyCastleProvider(), 1)
            }
            initialized = true
        }
    }
}
