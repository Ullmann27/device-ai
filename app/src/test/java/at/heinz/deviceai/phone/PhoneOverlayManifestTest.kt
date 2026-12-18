package at.heinz.deviceai.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Keeps the manifest overlay of the full edition and the ability table in step, and the published build free of all
 * of it. It reads the files as text and as XML; it does NOT merge manifests and proves nothing about what a build
 * with the overlay contains. The overlay is merged into debug and release only with -PcontinuumVollversion=true
 * (app/build.gradle.kts; pinned in NormalInstallManifestTest).
 */
class PhoneOverlayManifestTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private fun file(relative: String): File = listOf(File(relative), File("app", relative)).first { it.isFile }

    private fun elements(relative: String, tag: String): List<Element> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val nodes = factory.newDocumentBuilder().parse(file(relative)).getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun names(relative: String, tag: String): List<String> = elements(relative, tag).map { it.getAttributeNS(android, "name") }

    private val overlay = "src/vollversion/AndroidManifest.xml"
    private val main = "src/main/AndroidManifest.xml"

    @Test fun theOverlayDeclaresExactlyThePermissionsOfTheFullAbilities() {
        val declared = names(overlay, "uses-permission")
        assertEquals(declared.size, declared.toSet().size)
        assertEquals(PhoneAbilities.overlayPermissions, declared.toSet())
        // No permission is narrowed or widened by an attribute nobody would notice.
        for (element in elements(overlay, "uses-permission")) assertEquals(1, element.attributes.length)
        assertTrue(elements(overlay, "permission").isEmpty())
        assertTrue(elements(overlay, "uses-permission-sdk-23").isEmpty())
    }

    @Test fun telephonyHardwareStaysOptional() {
        val features = elements(overlay, "uses-feature")
        assertEquals(listOf("android.hardware.telephony"), features.map { it.getAttributeNS(android, "name") })
        assertEquals("false", features.single().getAttributeNS(android, "required"))
    }

    @Test fun theOverlayRepeatsTheNotificationListenerAndAddsNoOtherComponent() {
        val service = elements(overlay, "service").single()
        assertEquals("at.heinz.deviceai.notifications.ContinuumNotificationListener", service.getAttributeNS(android, "name"))
        assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", service.getAttributeNS(android, "permission"))
        assertEquals("true", service.getAttributeNS(android, "exported"))
        assertEquals(listOf("android.service.notification.NotificationListenerService"), names(overlay, "action"))
        for (tag in listOf("activity", "activity-alias", "receiver", "provider", "meta-data", "queries", "uses-library"))
            assertTrue(tag, elements(overlay, tag).isEmpty())
        // The same declaration as the existing optional overlay, so both builds announce through one service.
        val existing = elements("src/notificationAccess/AndroidManifest.xml", "service").single()
        for (attribute in listOf("name", "permission", "exported"))
            assertEquals(attribute, existing.getAttributeNS(android, attribute), service.getAttributeNS(android, attribute))
        assertTrue(File(file("src/main/AndroidManifest.xml").parentFile,
            "java/at/heinz/deviceai/notifications/ContinuumNotificationListener.kt").isFile)
    }

    @Test fun thePublishedBuildDeclaresNothingOfTheOverlay() {
        val declared = names(main, "uses-permission")
        for (permission in PhoneAbilities.overlayPermissions) assertFalse(permission, permission in declared)
        for (never in listOf("RECEIVE_SMS", "RECEIVE_MMS", "WRITE_SMS", "READ_PHONE_STATE", "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS"))
            assertFalse(never, "android.permission.$never" in declared)
        assertFalse(names(main, "service").any { it.endsWith("ContinuumNotificationListener") })
        // Every ability of the customer edition works with what the published build declares today: nothing.
        for (ability in PhoneAbilities.available(PhoneEdition.CUSTOMER)) assertTrue(ability.name, ability.permissions.isEmpty())
    }

    @Test fun theOverlayIsWiredForBothBuildTypesOnlyBehindItsSwitch() {
        val build = file("build.gradle.kts").readText()
        val switch = build.indexOf("if (continuumVollversionText == \"true\")")
        assertTrue(switch > 0)
        val wired = build.substring(switch, build.indexOf('}', switch))
        assertTrue(wired, wired.contains("listOf(\"debug\", \"release\")"))
        assertTrue(wired, wired.contains("manifest.srcFile(\"$overlay\")"))
        assertEquals(1, Regex(Regex.escape("src/vollversion/AndroidManifest.xml")).findAll(build).count())
    }

    @Test fun anInstallationWithExactlyTheOverlayIsTheFullEdition() {
        val declared = (names(main, "uses-permission") + names(overlay, "uses-permission")).toSet()
        val listener = names(overlay, "service").any { it.endsWith("ContinuumNotificationListener") }
        assertEquals(PhoneEdition.FULL, PhoneInstallation(declared, emptySet(), listener, emptySet(), telephony = true).edition)
        assertEquals(PhoneEdition.CUSTOMER,
            PhoneInstallation(names(main, "uses-permission").toSet(), emptySet(), listenerDeclared = false, accessOn = emptySet(), telephony = true).edition)
    }
}
