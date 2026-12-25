package com.lumaos.pro.launcher.vault

import com.lumaos.pro.launcher.vault.core.VaultAutoLock
import com.lumaos.pro.launcher.vault.core.VaultItem
import com.lumaos.pro.launcher.vault.core.VaultItemKind
import com.lumaos.pro.launcher.vault.core.VaultSession
import com.lumaos.pro.launcher.vault.platform.VaultManager
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * A lock that arrives while the vault is writing.
 *
 * The idle timer and lock-on-leave used to lock the session only. That wiped the
 * master key the manager was still encrypting with, so a save in progress, and
 * every save after it, was stored under a key of zeros and reported as saved.
 */
class VaultLockDuringWriteTests {

    private val vault = VaultOnDisk()
    private val manager get() = vault.manager
    private val data = ByteArray(300_000) { (it * 31).toByte() }

    @Before
    fun setUp() {
        vault.create()
    }

    @After
    fun tearDown() = vault.close()

    @Test
    fun aFileBeingSavedWhenTheIdleTimerFiresStillOpens() =
        survivesALock { vault.idleTooLong() }

    @Test
    fun aFileBeingSavedWhenTheUserLeavesStillOpens() {
        manager.updateLockSettings(VaultAutoLock.TEN_MINUTES, lockOnLeave = true)
        survivesALock { manager.session.conceal() }
    }

    @Test
    fun aFileBeingSavedWhenTheScreenGoesOffStillOpens() =
        survivesALock { manager.lock(VaultSession.LockReason.SCREEN_OFF) }

    /** The screen-off broadcast arrives on the main thread, which must not wait for a long import. */
    @Test
    fun lockingDoesNotWaitForASaveToFinish() {
        val source = PausingStream(data)
        val saving = save(source)
        source.awaitHalfway()

        val locking = thread { manager.lock(VaultSession.LockReason.SCREEN_OFF) }
        locking.join(5_000)
        val returned = !locking.isAlive
        val unlocked = manager.session.isUnlocked
        source.release()
        saving.get(VaultOnDisk.PATIENCE_SECONDS, TimeUnit.SECONDS)
        locking.join()

        assertTrue("lock() waited for the import", returned)
        assertFalse("the vault stayed open", unlocked)
    }

    @Test
    fun everyLockForgetsTheDecryptedIndex() {
        vault.onLane { manager.addNote("title", "body") }
        assertEquals(1, manager.items().size)

        vault.idleTooLong()

        assertNull(manager.index())
        assertTrue(manager.items().isEmpty())
    }

    @Test
    fun nothingNewIsSavedAfterALock() {
        vault.idleTooLong()

        assertThrows(IllegalStateException::class.java) { manager.addNote("late", "text") }

        assertEquals(VaultManager.UnlockResult.Success, vault.unlock())
        assertTrue("a refused save must leave nothing behind", manager.items().isEmpty())
    }

    @Test
    fun aPinChangeAfterALockIsRefusedAndTheOldPinStillWorks() {
        vault.idleTooLong()

        val outcome = manager.changePin(VaultOnDisk.PIN, "73920518")

        assertTrue("$outcome", outcome is VaultManager.PinChangeResult.Failed)
        assertEquals(VaultManager.UnlockResult.Success, vault.unlock())
    }

    /** Pressing "Save" on a note while a long import runs, then the screen goes off. */
    @Test
    fun workAcceptedBeforeALockIsDoneAfterIt() {
        val source = PausingStream(data)
        val importing = save(source)
        source.awaitHalfway()
        manager.accept { manager.addNote("shopping", "milk") }
        assertTrue(manager.isSaving)

        manager.lock(VaultSession.LockReason.SCREEN_OFF)
        source.release()
        importing.get(VaultOnDisk.PATIENCE_SECONDS, TimeUnit.SECONDS)

        assertEquals(VaultManager.UnlockResult.Success, vault.unlock())
        val note = manager.items(setOf(VaultItemKind.NOTE)).single()
        assertEquals("milk", manager.readNote(note))
        assertFalse(manager.isSaving)
    }

    /** What the recorder does: it stops and hands over its file while the vault is locking. */
    @Test
    fun aRecordingHandedOverWhileLockingIsEncryptedAndItsFileIsRemoved() {
        val scratch = manager.paths.stagingFile(".m4a").apply { writeBytes(data) }
        val abandoned = manager.paths.stagingFile(".pdf").apply { writeText("plaintext of a closed viewer") }
        manager.session.addListener(object : VaultSession.Listener {
            override fun onLocking(reason: VaultSession.LockReason) = manager.accept {
                manager.addStream(scratch.inputStream(), VaultItemKind.AUDIO, "Recording", "audio/mp4")
            }
        })

        manager.lock(VaultSession.LockReason.TIMEOUT)
        vault.onLane {}

        assertEquals("nothing readable stays behind", emptyList<File>(), listOf(scratch, abandoned).filter { it.exists() })
        assertEquals(VaultManager.UnlockResult.Success, vault.unlock())
        assertArrayEquals(data, vault.read(manager.items().single()))
    }

    @Test
    fun theKeysAreWipedAsSoonAsTheLastSaveIsDone() {
        val masterKey = manager.session.currentKeys()!!.masterKey
        val running = CountDownLatch(1)
        val finish = CountDownLatch(1)
        manager.accept {
            running.countDown()
            finish.await(VaultOnDisk.PATIENCE_SECONDS, TimeUnit.SECONDS)
        }
        running.await(VaultOnDisk.PATIENCE_SECONDS, TimeUnit.SECONDS)

        manager.lock()
        assertFalse("the save still needs them", masterKey.all { it == 0.toByte() })
        finish.countDown()
        vault.onLane {}

        assertTrue("and then they go", masterKey.all { it == 0.toByte() })
    }

    /** The lane keeps the order, but a save must not depend on that alone. */
    @Test
    fun aLateSaveKeepsWhatWasChangedSinceTheLock() {
        val blocked = CountDownLatch(1)
        manager.accept {
            blocked.await(VaultOnDisk.PATIENCE_SECONDS, TimeUnit.SECONDS)
            manager.addNote("late", "from before the lock")
        }
        manager.lock()
        // Not on the lane, so this overtakes the save.
        assertEquals(VaultManager.UnlockResult.Success, manager.unlockWithPin(VaultOnDisk.PIN))
        manager.addNote("newer", "from the second visit")
        manager.lock()
        blocked.countDown()

        assertEquals(VaultManager.UnlockResult.Success, vault.unlock())
        assertEquals(setOf("late", "newer"), manager.items().map { it.name }.toSet())
    }

    @Test
    fun aPinThatIsStillBeingCheckedWhenTheScreenGoesOffDoesNotOpenTheVault() {
        manager.lock()
        val asked = manager.session.lockCount
        manager.lock(VaultSession.LockReason.SCREEN_OFF)

        val result = manager.unlockWithPin(VaultOnDisk.PIN.toCharArray(), asked)

        assertEquals(VaultManager.UnlockResult.LockedMeanwhile, result)
        assertFalse(manager.session.isUnlocked)
        assertNull(manager.index())
        assertEquals(VaultManager.UnlockResult.Success, vault.unlock())
    }

    private fun survivesALock(lock: () -> Unit) {
        val source = PausingStream(data)
        val saving = save(source)
        source.awaitHalfway()
        // A lock that waits for the save would deadlock this test, so let the save go on by itself.
        val locking = thread { lock() }
        locking.join(2_000)
        source.release()
        val item = saving.get(VaultOnDisk.PATIENCE_SECONDS, TimeUnit.SECONDS)
        locking.join()

        assertFalse("the vault must be locked", manager.session.isUnlocked)
        assertEquals(VaultManager.UnlockResult.Success, vault.unlock())
        assertEquals("the saved file is listed", listOf(item.id), manager.items().map { it.id })
        assertArrayEquals("and opens with its own content", data, vault.read(item))
    }

    private fun save(source: PausingStream): Future<VaultItem> = manager.ioExecutor.submit<VaultItem> {
        manager.addStream(source, VaultItemKind.DOCUMENT, "report.bin", "application/octet-stream")
    }
}
