package com.lumaos.pro.launcher.vault

import com.lumaos.pro.launcher.vault.core.VaultBackup
import com.lumaos.pro.launcher.vault.core.VaultSession
import com.lumaos.pro.launcher.vault.platform.VaultManager.RestoreResult
import com.lumaos.pro.launcher.vault.platform.VaultManager.UnlockResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit

/** Restoring through the real manager: which vault is there afterwards, and what opens it. */
class VaultRestoreTests {

    private val vault = VaultOnDisk()
    private val manager get() = vault.manager
    private lateinit var code: String
    private lateinit var backup: File

    @Before
    fun setUp() {
        code = vault.create()
        manager.addNote("in the backup", "old text")
        backup = File(vault.root, "backup.lvb")
        VaultBackup.writeToFile(
            paths = manager.paths,
            vaultId = vault.keyRing.vaultId,
            recoveryWrapper = vault.keyRing.recovery!!,
            requiredObjectIds = manager.items().map { it.id }.toSet(),
            file = backup
        )
        manager.addNote("after the backup", "new text")
    }

    @After
    fun tearDown() = vault.close()

    private fun restore(recoveryCode: String = code, source: () -> InputStream? = { backup.inputStream() }) =
        manager.restore("backup", recoveryCode, NEW_PIN, source)

    private fun names() = manager.items().map { it.name }.toSet()

    @Test
    fun aRestoredVaultIsOpenAndTakesTheNewPin() {
        assertEquals(RestoreResult.Success(1), restore())

        assertTrue(manager.session.isUnlocked)
        assertEquals(setOf("in the backup"), names())
        manager.lock()
        assertTrue(vault.unlock() is UnlockResult.WrongPin)
        assertEquals(UnlockResult.Success, vault.unlock(NEW_PIN))
    }

    /** A long restore outlasts the screen. It has to finish, and the vault has to stay locked. */
    @Test
    fun aScreenThatGoesOffDuringARestoreDoesNotStopIt() {
        val source = PausingStream(backup.readBytes())
        val restoring = manager.ioExecutor.submit<RestoreResult> { restore(source = { source }) }
        source.awaitHalfway()
        manager.lock(VaultSession.LockReason.SCREEN_OFF)
        source.release()

        assertEquals(RestoreResult.Success(1), restoring.get(VaultOnDisk.PATIENCE_SECONDS, TimeUnit.SECONDS))

        assertFalse("a dark screen means a locked vault", manager.session.isUnlocked)
        assertEquals("the new PIN is not held up", 0L, manager.pinRetryDelayMs())
        assertEquals(UnlockResult.Success, vault.unlock(NEW_PIN))
        assertEquals(setOf("in the backup"), names())
    }

    /** It used to be reported as a damaged backup, which invites deleting a good one. */
    @Test
    fun aWrongRecoveryKeyIsNotCalledADamagedBackup() {
        assertEquals(RestoreResult.WrongRecoveryKey, restore(recoveryCode = manager.newRecoveryCode()))
        theVaultIsAsItWas()
    }

    @Test
    fun aDamagedBackupLeavesTheVaultAlone() {
        val bytes = backup.readBytes().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }

        assertEquals(RestoreResult.Corrupt, restore(source = { bytes.inputStream() }))
        theVaultIsAsItWas()
    }

    private fun theVaultIsAsItWas() {
        assertEquals(UnlockResult.Success, vault.unlock())
        assertEquals(setOf("in the backup", "after the backup"), names())
    }

    private companion object {
        const val NEW_PIN = "73920518"
    }
}
