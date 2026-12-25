package com.lumaos.pro.launcher.vault.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Physical layout of a vault.
 *
 * ```
 * <root>/                       noBackupFilesDir/vault  (never in an Android backup)
 *   keyring.json                wrapped copies of the master key (ciphertext only)
 *   guard.json                  failed-attempt counters and lockout deadlines
 *   launch.migrated             which one-time launch migrations have run
 *   meta.bin                    encrypted metadata index (names, kinds, settings)
 *   meta.bin.bak                previous generation, used if a commit was interrupted
 *   objects/<id>.obj            encrypted object payloads, opaque names
 *   staging/                    in-flight writes and capture scratch, always wiped
 * ```
 *
 * Every name in here is deliberately opaque: no original file name, extension or
 * folder structure is ever visible on the filesystem. Original names live only
 * inside the encrypted metadata index.
 */
class VaultPaths(val root: File) {

    val keyRing: File get() = File(root, VaultKeyring.FILE_NAME)

    /**
     * The previous key ring, which older versions kept.
     *
     * It still opens with a PIN or recovery key that has been replaced since, so it is
     * no longer written and is removed at the first unlock.
     */
    val oldKeyRing: File get() = File(root, VaultKeyring.FILE_NAME + ".bak")
    val metadata: File get() = File(root, "meta.bin")
    val metadataBackup: File get() = File(root, "meta.bin.bak")
    val guard: File get() = File(root, "guard.json")

    /**
     * Marker for one-time launch migrations that are *not* secrets.
     *
     * It records only that a migration ran ("legacy hidden apps imported"), never
     * what was migrated, so it is deliberately outside the encrypted index: it has
     * to be readable before the vault is unlocked, and it must survive a lock.
     */
    val launchMigration: File get() = File(root, "launch.migrated")
    val objects: File get() = File(root, "objects")
    val staging: File get() = File(root, "staging")

    /**
     * Path of one object payload.
     *
     * Ids are opaque 128-bit hex strings generated here. The guard is defence in
     * depth: even if a caller ever passed a name read out of a backup, no id can
     * escape `objects/`.
     */
    fun objectFile(id: String): File {
        require(OBJECT_ID.matches(id)) { "Object id is not a canonical identifier" }
        return File(objects, "$id.obj")
    }

    fun stagingFile(suffix: String = ".tmp"): File {
        ensureDirectories()
        return File(staging, VaultEncoding.newId() + suffix)
    }

    fun ensureDirectories() {
        if (!root.exists() && !root.mkdirs() && !root.isDirectory) {
            throw IOException("Vault directory could not be created")
        }
        for (dir in listOf(objects, staging)) {
            if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
                throw IOException("Vault subdirectory could not be created")
            }
        }
    }

    /**
     * Removes every in-flight file; called at unlock and after a lock, once the saves
     * that were still running are done.
     *
     * Staging can hold the only plaintext Vault ever writes (a PDF handed to the
     * system renderer, a recorder scratch file), so it is shredded rather than
     * simply unlinked. That is best effort - flash wear levelling can keep old
     * blocks - and nothing in the UI claims more than that.
     */
    fun clearStaging() {
        val children = staging.listFiles() ?: return
        for (child in children) {
            runCatching {
                when {
                    child.isDirectory -> VaultFiles.deleteRecursively(child)
                    child.extension in CIPHERTEXT -> VaultFiles.shredCiphertext(child)
                    else -> VaultFiles.shred(child)
                }
            }
        }
    }

    fun exists(): Boolean = keyRing.isFile

    companion object {
        private val OBJECT_ID = Regex("^[0-9a-f]{32}$")

        /** Staging files that are encrypted already: half an import, half a backup. */
        private val CIPHERTEXT = setOf("obj", "lvbk")
    }

    /** Bytes currently occupied by encrypted objects. */
    fun objectBytes(): Long = objects.listFiles()?.sumOf { it.length() } ?: 0L
}

/**
 * Durable file helpers.
 *
 * Every write that matters is: write a sibling temp file, flush it to the
 * physical device, then rename over the destination. `renameTo` within a
 * directory is atomic on Android's filesystems, so a crash leaves either the old
 * file or the new one - never a half file.
 */
object VaultFiles {

    fun writeAtomically(target: File, write: (FileOutputStream) -> Unit) {
        val temp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(temp).use { out ->
            write(out)
            out.flush()
            out.fd.sync()
        }
        if (target.exists()) {
            // Keep one previous copy for the metadata index; harmless elsewhere.
            runCatching { target.copyTo(File(target.parentFile, target.name + ".bak"), overwrite = true) }
        }
        replace(temp, target)
    }

    fun writeBytesAtomically(target: File, bytes: ByteArray) =
        writeAtomically(target) { it.write(bytes) }

    /**
     * Atomic write that deliberately keeps **no** copy of the previous content.
     *
     * `writeAtomically` snapshots the old file to `<name>.bak` before replacing
     * it, which is exactly what the metadata index wants for crash recovery - and
     * exactly what a deletion must not do, because that snapshot would still name
     * the item that was just removed. This variant writes the temp file, syncs it,
     * and renames over the target without preserving the old bytes.
     */
    fun writeReplacingNoBackup(target: File, bytes: ByteArray) {
        val temp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(temp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        replace(temp, target)
    }

    /**
     * Moves [temp] over [target] in one step.
     *
     * `Files.move` rather than `File.renameTo`, because it replaces an existing file
     * on every platform. When it fails the old file is still there: this is how the
     * key ring is written, and losing both copies of that loses the vault.
     */
    private fun replace(temp: File, target: File) {
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            temp.delete()
            throw IOException("Could not commit ${target.name}", e)
        }
    }

    fun readBytes(file: File): ByteArray = file.readBytes()

    /**
     * Best-effort shred of a plaintext scratch file: overwrite with zeros, sync,
     * then delete. Flash storage may retain the physical blocks, so this reduces
     * the window rather than guaranteeing erasure - which is stated plainly in
     * the Privacy notes instead of being claimed.
     */
    fun shred(file: File) = shred(file, Long.MAX_VALUE)

    /**
     * [shred] for a file that is encrypted anyway.
     *
     * Its data key is what makes it unreadable, so overwriting the start is enough;
     * rewriting all of a long video would only keep the user waiting.
     */
    fun shredCiphertext(file: File) = shred(file, CIPHERTEXT_SHRED_BYTES)

    private fun shred(file: File, limit: Long) {
        if (!file.isFile) {
            file.delete()
            return
        }
        runCatching {
            // Opened in place. A plain output stream would empty the file first, which
            // frees the old blocks instead of overwriting them.
            RandomAccessFile(file, "rw").use { out ->
                val length = minOf(out.length(), limit)
                val zeros = ByteArray(64 * 1024)
                var written = 0L
                while (written < length) {
                    val chunk = minOf(zeros.size.toLong(), length - written).toInt()
                    out.write(zeros, 0, chunk)
                    written += chunk
                }
                out.fd.sync()
            }
        }
        runCatching { file.delete() }
    }

    /** Recursive delete used for staged restores and vault wipes. */
    fun deleteRecursively(file: File) {
        if (file.isDirectory) file.listFiles()?.forEach { deleteRecursively(it) }
        file.delete()
    }

    private const val CIPHERTEXT_SHRED_BYTES = 8L * 1024 * 1024
}
