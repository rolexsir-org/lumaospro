package com.lumaos.pro.launcher

import com.lumaos.pro.launcher.vault.resolveModuleDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

/** The README tells users what the app may do, so it has to say what the manifest says. */
class ProjectPermissionsTest {

    private val module = resolveModuleDir()

    private val declared: List<String> by lazy {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(module.resolve("src/main/AndroidManifest.xml"))
        val permissions = manifest.getElementsByTagName("uses-permission")
        (0 until permissions.length).map {
            permissions.item(it).attributes.getNamedItem("android:name").nodeValue.substringAfterLast('.')
        }
    }

    @Test
    fun theReadmeListsEveryDeclaredPermission() {
        val readme = module.parentFile.resolve("README.md").readText()
        val section = readme.substringAfter("### Every permission the manifest declares").substringBefore("\n### ")
        val listed = Regex("^\\| `([A-Z_]+)` \\|", RegexOption.MULTILINE).findAll(section).map { it.groupValues[1] }.toList()

        assertEquals(declared.sorted(), listed.sorted())
        assertEquals("and says how many", "Nineteen.", section.trim().substringBefore(' '))
        assertEquals(19, declared.size)
    }

    /** It was declared without any code that used it. Only adb or a system image can grant it. */
    @Test
    fun secureSettingsAreNotAskedFor() {
        assertFalse("WRITE_SECURE_SETTINGS" in declared)
    }
}
