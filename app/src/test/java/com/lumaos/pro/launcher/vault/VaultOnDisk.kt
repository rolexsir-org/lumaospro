package com.lumaos.pro.launcher.vault

import android.content.Context
import android.content.ContextWrapper
import com.lumaos.pro.launcher.vault.core.VaultGuardAuthenticator
import com.lumaos.pro.launcher.vault.core.VaultItem
import com.lumaos.pro.launcher.vault.core.VaultKeyFile
import com.lumaos.pro.launcher.vault.core.VaultKeyring
import com.lumaos.pro.launcher.vault.platform.VaultManager
import org.junit.Assert.assertTrue
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The real [VaultManager] over a temporary folder.
 *
 * Only the Android edges are missing: stand-ins replace the Keystore, and the media
 * decoder and content resolver answer with defaults on a JVM. Keys, files, the lane and
 * every lock path are the shipped code, which is the point: the bugs these tests exist
 * for were in how those parts worked together, not in any one of them.
 */
internal class VaultOnDisk(
    val phone: FakePhone = FakePhone(),
    val root: File = Files.createTempDirectory("vault-manager").toFile()
) : Closeable {

    val manager = VaultManager(FolderContext(root), phone.pinKey, phone.throttleKey)

    val keyRing: VaultKeyFile get() = VaultKeyring.fromJson(manager.paths.keyRing.readText())

    fun create(): String {
        val created = manager.createVault(PIN, biometricEnabled = false)
        assertTrue("the vault was not created: $created", created is VaultManager.CreateResult.Success)
        return (created as VaultManager.CreateResult.Success).recoveryCode
    }

    fun unlock(pin: String = PIN): VaultManager.UnlockResult = onLane { manager.unlockWithPin(pin) }

    fun idleTooLong() {
        assertTrue(manager.session.tick(System.currentTimeMillis() + 3_600_000L))
    }

    /** Runs [work] where the app runs it, after everything that was queued before. */
    fun <T> onLane(work: () -> T): T =
        manager.ioExecutor.submit<T> { work() }.get(PATIENCE_SECONDS, TimeUnit.SECONDS)

    fun read(item: VaultItem): ByteArray =
        ByteArrayOutputStream().also { manager.copyTo(item, it) }.toByteArray()

    override fun close() {
        manager.ioExecutor.shutdownNow()
        root.deleteRecursively()
    }

    private class FolderContext(private val root: File) : ContextWrapper(null) {
        override fun getNoBackupFilesDir(): File = File(root, "no_backup").apply { mkdirs() }
        override fun getApplicationContext(): Context = this
    }

    companion object {
        const val PIN = "48193027"
        const val PATIENCE_SECONDS = 60L
    }
}

/** The two keys the Vault keeps in a phone's Keystore. They stay behind when its files are copied. */
internal class FakePhone(
    val pinKey: VaultGuardAuthenticator = FakeGuardAuthenticator(),
    val throttleKey: VaultGuardAuthenticator = FakeGuardAuthenticator()
)

/** A source that stops halfway until the test lets it continue: a save caught by a lock. */
internal class PausingStream(private val data: ByteArray) : InputStream() {

    private val halfway = CountDownLatch(1)
    private val released = CountDownLatch(1)
    private var position = 0

    fun awaitHalfway() = assertTrue(halfway.await(VaultOnDisk.PATIENCE_SECONDS, TimeUnit.SECONDS))

    fun release() = released.countDown()

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (position >= data.size) return -1
        val middle = data.size / 2
        if (position >= middle) {
            halfway.countDown()
            released.await(VaultOnDisk.PATIENCE_SECONDS, TimeUnit.SECONDS)
        }
        val limit = if (position < middle) middle else data.size
        val count = minOf(length, limit - position)
        data.copyInto(buffer, offset, position, position + count)
        position += count
        return count
    }
}
