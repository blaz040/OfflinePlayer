package com.offlineplayer.core.protocols

import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.Security

class CryptoProviderSetupTest {
    @Test
    fun registersFullBouncyCastleProviderAtPriorityOne() {
        CryptoProviderSetup.ensureBouncyCastle()
        val first = Security.getProviders().firstOrNull()
        assertEquals(BouncyCastleProvider.PROVIDER_NAME, first?.name)
    }
}
