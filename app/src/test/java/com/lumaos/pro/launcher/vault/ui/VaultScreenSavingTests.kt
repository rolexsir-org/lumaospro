package com.lumaos.pro.launcher.vault.ui

import com.lumaos.pro.launcher.vault.resolveModuleDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How the Vault screens hand over their work.
 *
 * Read from the source, because these are rules about the screens themselves and the
 * suite has no device to run them on. What the manager does with the work is tested for
 * real in `VaultLockDuringWriteTests` and `VaultNoteDraftTests`.
 */
class VaultScreenSavingTests {

    private val screens = resolveModuleDir().resolve("src/main/java/com/lumaos/pro/launcher/vault/ui")

    private fun source(name: String) = screens.resolve("$name.kt").readText()

    /** The work of an `io({ ... })` or `save("...", { ... })` call, up to its closing bracket. */
    private fun workOf(call: String, source: String): List<String> =
        Regex("\\b$call\\(").findAll(source).mapNotNull { match ->
            val open = source.indexOf('{', match.range.last)
            if (open < 0) return@mapNotNull null
            var depth = 0
            val end = (open until source.length).firstOrNull { i ->
                when (source[i]) {
                    '{' -> depth++
                    '}' -> depth--
                }
                depth == 0
            } ?: return@mapNotNull null
            source.substring(open, end)
        }.toList()

    /** `io` is dropped when the Vault locks before it runs; `save` is not. */
    @Test
    fun nothingThatChangesTheVaultCanBeDroppedByALock() {
        val changes = Regex(
            "manager\\.(addStream|addNote|updateNote|importUri|rename|delete|backupTo|changePin|" +
                "setPinAfterRecovery|replaceRecoveryKey|confirmRecoverySaved)\\("
        )
        val files = screens.listFiles().orEmpty().filter { it.extension == "kt" }
        val dropped = files.flatMap { file ->
            workOf("io", file.readText()).flatMap { changes.findAll(it) }.map { "${file.name}: ${it.value}" }
        }
        assertEquals(emptyList<String>(), dropped)
        assertTrue("the rule still finds the calls it is about", files.sumOf { file ->
            workOf("save", file.readText()).count { changes.containsMatchIn(it) }
        } >= 8)
    }

    /**
     * Wiping the PINs right after queueing the change made it fail every time: the work
     * runs later and found two PINs made of zeros.
     */
    @Test
    fun changedPinsAreWipedByTheWorkThatUsesThem() {
        val change = source("VaultSecurityActivity").substringAfter("private fun changePin(").substringBefore("\n    }\n")
        val work = workOf("save", change).single()
        assertTrue(work.contains("manager.changePin(current, next)"))
        for (pin in listOf("current", "next")) {
            assertTrue("$pin is wiped", work.substringAfter("finally").contains("$pin.fill("))
            assertEquals("and nowhere else", 1, Regex("$pin\\.fill\\(").findAll(change).count())
        }
    }

    @Test
    fun aNoteIsSavedByEveryWayOfLeavingIt() {
        val notes = source("VaultNotesActivity")
        assertTrue("system Back", notes.contains("interceptBack { saveAndClose() }"))
        assertTrue("another app", notes.substringAfter("override fun onStop()").substringBefore("super.onStop()").contains("keepText()"))
        assertTrue("a lock", notes.substringAfter("override fun onVaultLocking()").substringBefore("}").contains("keepText()"))
    }

    /** One of the two never fires on any given version of Android. */
    @Test
    fun backIsHandledOnOldAndNewAndroidVersions() {
        val base = source("VaultScreenActivity")
        assertTrue(base.contains("registerOnBackInvokedCallback("))
        assertTrue(base.contains("override fun onBackPressed()"))
    }

    @Test
    fun recordingsAndScansAreHandedOverWhenTheVaultLocks() {
        fun whenLocking(name: String) = source(name).substringAfter("override fun onVaultLocking()").substringBefore("\n    }\n")
        assertTrue(whenLocking("VaultRecorderActivity").contains("stopRecording()"))
        assertTrue(whenLocking("VaultCaptureActivity").contains("savePdf()"))
    }
}
