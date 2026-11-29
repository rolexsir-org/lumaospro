package com.lumaos.pro.launcher.focus

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the accessibility-free Focus Protection design at the source level:
 * no AccessibilityService subclass, no accessibility service declaration or
 * configuration, no Accessibility settings deep link, no foreground-app
 * inference and no overlay/device-admin substitutes. The merged release
 * manifest is verified separately at build time (see docs/FOCUS_PROTECTION.md).
 */
class NoAccessibilityServiceTest {

    private val module: File = listOf(File("."), File("app")).first { File(it, "src/main/AndroidManifest.xml").isFile }

    private fun mainKotlin(): List<File> =
        File(module, "src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test fun `no source declares or talks to an accessibility service`() {
        val forbidden = listOf(
            "android.accessibilityservice",
            "AccessibilityService()",
            ": AccessibilityService",
            "ACTION_ACCESSIBILITY_SETTINGS",
            "ENABLED_ACCESSIBILITY_SERVICES",
            "onAccessibilityEvent",
            "performGlobalAction",
            "GLOBAL_ACTION_HOME"
        )
        // Note: views announcing themselves to screen readers
        // (View.sendAccessibilityEvent, AccessibilityNodeInfo) are ordinary
        // accessibility support for TalkBack users, not a service, and are allowed.
        val sources = mainKotlin()
        assertTrue(sources.size > 100)
        for (file in sources) {
            val text = file.readText()
            for (token in forbidden) {
                assertFalse("${file.path} contains $token", text.contains(token))
            }
        }
    }

    @Test fun `focus code uses no overlay, device admin or foreground-app inference`() {
        val focus = mainKotlin().filter { it.path.contains("/focus/") || it.path.contains("/context/") }
        val forbidden = listOf("TYPE_APPLICATION_OVERLAY", "SYSTEM_ALERT_WINDOW", "DevicePolicyManager", "getRunningTasks", "getRunningAppProcesses")
        for (file in focus) {
            val text = file.readText()
            for (token in forbidden) assertFalse("${file.path} contains $token", text.contains(token))
        }
    }

    @Test fun `manifest and resources carry no accessibility service`() {
        val manifest = File(module, "src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("BIND_ACCESSIBILITY_SERVICE"))
        assertFalse(manifest.contains("android.accessibilityservice"))
        assertFalse(manifest.contains("isAccessibilityTool"))
        assertFalse(manifest.contains("SYSTEM_ALERT_WINDOW"))
        assertFalse(manifest.contains("SCHEDULE_EXACT_ALARM"))
        assertFalse(manifest.contains("USE_EXACT_ALARM"))
        val xmlDir = File(module, "src/main/res/xml")
        val configs = xmlDir.listFiles().orEmpty().filter { it.readText().contains("accessibility-service") }
        assertTrue("accessibility configs: $configs", configs.isEmpty())
    }

    @Test fun `the focus alarm receiver is declared and not exported`() {
        val manifest = File(module, "src/main/AndroidManifest.xml").readText()
        val section = manifest.substringAfter("android:name=\".focus.FocusAlarmReceiver\"").substringBefore("</receiver>")
        assertTrue(section.contains("android:exported=\"false\""))
    }
}
