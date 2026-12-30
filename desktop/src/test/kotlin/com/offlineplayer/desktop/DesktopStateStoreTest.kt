package com.offlineplayer.desktop

import com.offlineplayer.core.model.ProtocolType
import com.offlineplayer.core.model.ServerConfig
import com.offlineplayer.core.model.ServerCredentials
import com.offlineplayer.core.model.SyncPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission

class DesktopStateStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun persistsStateAndOwnerOnlyCredentials() {
        val dir = tempFolder.newFolder("cfg")
        val store = DesktopStateStore(baseDir = dir)
        val srv = ServerConfig(
            id = "s1",
            name = "Home NAS",
            protocol = ProtocolType.SFTP,
            host = "192.168.1.10",
            credentialRef = "cred_s1",
        )
        store.saveState(
            DesktopPersistedState(
                servers = listOf(srv),
                policy = SyncPolicy(enabled = true, intervalHours = 6L, chargingOnly = true),
                downloadDir = "/tmp/movies",
            )
        )
        store.saveCredentials("cred_s1", ServerCredentials(password = "secret-pw"))

        val reloaded = store.loadState()
        assertEquals(1, reloaded.servers.size)
        assertEquals("Home NAS", reloaded.servers.first().name)
        assertEquals(6L, reloaded.policy.intervalHours)
        assertEquals("/tmp/movies", reloaded.downloadDir)
        assertEquals("secret-pw", store.getCredentials("cred_s1").password)

        val credFile = File(dir, "credentials.json")
        assertTrue(credFile.exists())
        runCatching {
            val perms = Files.getPosixFilePermissions(credFile.toPath())
            assertTrue(PosixFilePermission.GROUP_READ !in perms)
            assertTrue(PosixFilePermission.OTHERS_READ !in perms)
        }
    }
}
