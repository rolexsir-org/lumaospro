package com.lumaos.pro.launcher.icons

import com.lumaos.pro.launcher.backup.MiniJson
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the physical integrity, SHA-256 digests, WebP size and transparency
 * headers, and manifest consistency of all 30 bundled LumaOS Pro Living Icons.
 */
class LivingIconsAssetIntegrityTest {

    private fun assetsRoot(): File {
        val candidates = listOf(
            File("src/main/assets/living_icons"),
            File("app/src/main/assets/living_icons")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate src/main/assets/living_icons from ${File(".").absolutePath}")
    }

    @Test
    fun `all 30 Living Icons exist as 1024x1024 WebP with transparency matching verified SHA-256`() {
        val dir = assetsRoot()
        assertEquals(30, LivingIconId.entries.size)
        assertEquals(20, LivingIconId.byCategory(LivingIconCategory.CORE).size)
        assertEquals(10, LivingIconId.byCategory(LivingIconCategory.POPULAR).size)

        for (icon in LivingIconId.entries) {
            val file = File(dir, icon.filename)
            assertTrue("Missing Living Icon asset: ${file.path}", file.isFile)
            val bytes = file.readBytes()
            assertTrue("Asset unexpectedly small: ${icon.filename}", bytes.size > 20_000)

            // 'RIFF' [size:4] 'WEBP' 'VP8X' [chunk size:4] [flags:1] [reserved:3] [width-1:3] [height-1:3]
            assertEquals("Not a WebP: ${icon.filename}", "RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
            assertEquals("WEBPVP8X", String(bytes, 8, 8, Charsets.US_ASCII))
            assertEquals("Truncated: ${icon.filename}", bytes.size - 8, littleEndian(bytes, 4, 4))
            assertTrue("Expected transparency in ${icon.filename}", bytes[20].toInt() and 0x10 != 0)
            assertEquals("Expected 1024px width for ${icon.filename}", 1024, littleEndian(bytes, 24, 3) + 1)
            assertEquals("Expected 1024px height for ${icon.filename}", 1024, littleEndian(bytes, 27, 3) + 1)

            val actualSha = sha256Hex(bytes)
            assertEquals("SHA-256 mismatch for ${icon.filename}", icon.sha256, actualSha)

            // Optical silhouette bounds sanity
            assertTrue(icon.visibleLeft in 80..140)
            assertTrue(icon.visibleTop in 80..140)
            assertTrue(icon.visibleRight in 884..944)
            assertTrue(icon.visibleBottom in 884..944)
            assertEquals(0.5f, icon.centerXFraction, 0.005f)
            assertEquals(0.5f, icon.centerYFraction, 0.005f)
            assertTrue(icon.visibleSpanFraction in 0.78f..0.82f)
        }
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `manifest json matches LivingIconId catalog 1-to-1`() {
        val dir = assetsRoot()
        val manifestFile = File(dir, "manifest.json")
        assertTrue("Missing manifest.json", manifestFile.isFile)
        val root = MiniJson.parse(manifestFile.readText(Charsets.UTF_8)) as Map<String, Any?>
        assertEquals("complete-30", root["release"])

        val assets = root["assets"] as List<Map<String, Any?>>
        assertEquals(30, assets.size)

        val seenIds = HashSet<LivingIconId>()
        for (entry in assets) {
            val filename = entry["filename"] as String
            val idStr = filename.removeSuffix(".webp")
            val catalogEntry = LivingIconId.fromStorageKey(idStr)
            assertNotNull("Manifest asset '$filename' missing from LivingIconId", catalogEntry)
            catalogEntry!!
            assertTrue("Duplicate manifest asset '$filename'", seenIds.add(catalogEntry))
            assertEquals(filename, catalogEntry.filename)
            assertEquals(entry["sha256"], catalogEntry.sha256)
            assertEquals(
                entry["category"],
                catalogEntry.category.name.lowercase()
            )
            val diskSize = File(dir, filename).length()
            assertEquals((entry["size_bytes"] as Number).toLong(), diskSize)
        }
        assertEquals(LivingIconId.entries.toSet(), seenIds)
    }

    /** As PNG they were most of the download: 28 of the app's 34 MB of resources. */
    @Test
    fun `the icon set stays small`() {
        val files = assetsRoot().listFiles().orEmpty()
        assertEquals(LivingIconId.entries.map { it.filename }.toSet() + "manifest.json", files.map { it.name }.toSet())
        assertTrue("${files.sumOf { it.length() }} bytes", files.sumOf { it.length() } < 3_000_000)
    }

    private fun littleEndian(bytes: ByteArray, offset: Int, count: Int): Int =
        (count - 1 downTo 0).fold(0) { value, i -> value shl 8 or (bytes[offset + i].toInt() and 0xFF) }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }
}
