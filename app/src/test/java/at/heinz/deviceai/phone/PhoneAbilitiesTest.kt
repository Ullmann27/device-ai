package at.heinz.deviceai.phone

import at.heinz.deviceai.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneAbilitiesTest {
    private val overlay = setOf("android.permission.CALL_PHONE", "android.permission.ANSWER_PHONE_CALLS",
        "android.permission.READ_CALL_LOG", "android.permission.READ_SMS", "android.permission.SEND_SMS")

    private fun full(
        granted: Set<String> = overlay,
        access: Set<PhoneAccess> = PhoneAccess.entries.toSet(),
        telephony: Boolean = true
    ) = PhoneInstallation(overlay, granted, listenerDeclared = true, accessOn = access, telephony = telephony)

    private fun customer(telephony: Boolean = true) =
        PhoneInstallation(emptySet(), emptySet(), listenerDeclared = false, accessOn = emptySet(), telephony = telephony)

    private fun unavailable(ability: PhoneAbility, installation: PhoneInstallation): PhoneAbilityStatus.Unavailable =
        PhoneAbilities.status(ability, installation) as? PhoneAbilityStatus.Unavailable ?: error("$ability is ready")

    @Test fun theOverlayIsExactlyTheFivePermissionsOfTheFullAbilities() {
        assertEquals(overlay, PhoneAbilities.overlayPermissions)
        // Deliberately not part of it: incoming SMS come through the notification path, call state through the audio mode.
        for (absent in listOf("RECEIVE_SMS", "RECEIVE_MMS", "WRITE_SMS", "READ_PHONE_STATE", "WRITE_CALL_LOG",
            "WRITE_CONTACTS", "PROCESS_OUTGOING_CALLS", "READ_PHONE_NUMBERS", "MODIFY_PHONE_STATE"))
            assertFalse(absent, "android.permission.$absent" in PhoneAbilities.overlayPermissions)
    }

    @Test fun theCustomerEditionNeedsNoPermissionAndReachesNothingOutside() {
        val customer = PhoneAbilities.available(PhoneEdition.CUSTOMER)
        assertEquals(listOf(PhoneAbility.DIAL, PhoneAbility.SMS_DRAFT), customer)
        for (ability in customer) {
            assertTrue(ability.name, ability.permissions.isEmpty())
            assertNull(ability.name, ability.access)
            assertFalse(ability.name, ability.outward)
            assertEquals(ability.name, PhoneReveal.NOTHING, ability.reveals)
        }
        assertEquals(PhoneAbility.entries.toList(), PhoneAbilities.available(PhoneEdition.FULL))
        // Everything that needs a permission, special access or acts outside belongs to the full edition.
        for (ability in PhoneAbility.entries.filter { it.permissions.isNotEmpty() || it.access != null || it.outward })
            assertEquals(ability.name, PhoneEdition.FULL, ability.edition)
    }

    @Test fun everyAbilityIsConfirmedEveryTime() {
        for (ability in PhoneAbility.entries) {
            assertTrue(ability.name, ability.confirmation != PhoneConfirmation.NONE)
            assertTrue(ability.name, ability.confirmation.risk != Risk.READ_ONLY)
        }
        assertEquals(Risk.READ_ONLY, PhoneConfirmation.NONE.risk)
        assertEquals(Risk.CONFIRM, PhoneConfirmation.EACH_TIME.risk)
        assertEquals(Risk.DESTRUCTIVE, PhoneConfirmation.STRONG.risk)
        // What reads private content says so, for the cloud-consent rule of the tool policy.
        assertEquals(PhoneReveal.CONTENT, PhoneAbility.CALL_LOG.reveals)
        assertEquals(PhoneReveal.CONTENT, PhoneAbility.SMS_READ.reveals)
    }

    @Test fun toolNamesAreUniquePlainAndFound() {
        val names = PhoneAbility.entries.map { it.tool }
        assertEquals(names.size, names.toSet().size)
        for (name in names) assertTrue(name, Regex("phone_[a-z]+(?:_[a-z]+)*").matches(name))
        for (ability in PhoneAbility.entries) assertEquals(ability, PhoneAbilities.byTool(ability.tool))
        for (unknown in listOf("", "phone_", "PHONE_DIAL", "phone_dial ", "launch_app", "phone_dial\u0000", "x".repeat(1_000_000)))
            assertNull(PhoneAbilities.byTool(unknown))
    }

    @Test fun theEditionFollowsFromTheInstalledManifestAlone() {
        assertEquals(PhoneEdition.FULL, full().edition)
        assertEquals(PhoneEdition.CUSTOMER, customer().edition)
        // Granted permissions say nothing about the edition; declared ones do.
        assertEquals(PhoneEdition.FULL, full(granted = emptySet(), access = emptySet(), telephony = false).edition)
        assertEquals(PhoneEdition.CUSTOMER,
            PhoneInstallation(emptySet(), overlay, listenerDeclared = false, accessOn = PhoneAccess.entries.toSet(), telephony = true).edition)
        // A build that lost any part of the overlay is a customer installation, never half a full one.
        for (missing in overlay)
            assertEquals(missing, PhoneEdition.CUSTOMER,
                PhoneInstallation(overlay - missing, overlay, listenerDeclared = true, accessOn = emptySet(), telephony = true).edition)
        assertEquals(PhoneEdition.CUSTOMER,
            PhoneInstallation(overlay, overlay, listenerDeclared = false, accessOn = emptySet(), telephony = true).edition)
        assertEquals(PhoneEdition.FULL,
            PhoneInstallation(overlay + "android.permission.INTERNET", emptySet(), listenerDeclared = true, accessOn = emptySet(), telephony = true).edition)
    }

    @Test fun aFullAbilityIsNotInACustomerInstallationWhateverIsGranted() {
        val lookalike = PhoneInstallation(overlay - "android.permission.SEND_SMS", overlay, listenerDeclared = true,
            accessOn = PhoneAccess.entries.toSet(), telephony = true)
        for (ability in PhoneAbility.entries.filter { it.edition == PhoneEdition.FULL }) {
            assertEquals(ability.name, PhoneUnavailable.NOT_IN_INSTALLATION, unavailable(ability, customer()).reason)
            assertEquals(ability.name, PhoneUnavailable.NOT_IN_INSTALLATION, unavailable(ability, lookalike).reason)
        }
        assertEquals(PhoneAbilityStatus.Ready, PhoneAbilities.status(PhoneAbility.DIAL, customer()))
        assertEquals(PhoneAbilityStatus.Ready, PhoneAbilities.status(PhoneAbility.SMS_DRAFT, customer()))
    }

    @Test fun withEverythingInPlaceEveryAbilityIsReady() {
        for (ability in PhoneAbility.entries) assertEquals(ability.name, PhoneAbilityStatus.Ready, PhoneAbilities.status(ability, full()))
    }

    @Test fun aDeviceWithoutTelephonyCanStillReadButNotPhone() {
        for (ability in PhoneAbility.entries) {
            val status = PhoneAbilities.status(ability, full(telephony = false))
            if (ability.telephony) assertEquals(ability.name, PhoneUnavailable.NO_TELEPHONY, (status as PhoneAbilityStatus.Unavailable).reason)
            else assertEquals(ability.name, PhoneAbilityStatus.Ready, status)
        }
        assertEquals(PhoneUnavailable.NO_TELEPHONY, unavailable(PhoneAbility.DIAL, customer(telephony = false)).reason)
        assertTrue(setOf(PhoneAbility.DIAL, PhoneAbility.SMS_DRAFT, PhoneAbility.CALL, PhoneAbility.CALL_CONTROL, PhoneAbility.SMS_SEND)
            .all { it.telephony })
    }

    @Test fun aMissingPermissionIsNamedInTheOwnersWords() {
        for (ability in PhoneAbility.entries.filter { it.permissions.isNotEmpty() }) {
            val status = unavailable(ability, full(granted = overlay - ability.permissions))
            assertEquals(ability.name, PhoneUnavailable.PERMISSION_MISSING, status.reason)
            for (permission in ability.permissions) {
                assertTrue(ability.name, status.sentence.contains(PhonePermissions.label(permission)))
                assertFalse(ability.name, status.sentence.contains("android.permission"))
            }
            // The other abilities are not touched by it.
            for (other in PhoneAbility.entries.filter { it.permissions.intersect(ability.permissions).isEmpty() })
                assertEquals(other.name, PhoneAbilityStatus.Ready, PhoneAbilities.status(other, full(granted = overlay - ability.permissions)))
        }
        assertEquals("FOO", PhonePermissions.label("vendor.permission.FOO"))
    }

    @Test fun switchedOffAccessIsNamedWithThePlaceToSwitchItOn() {
        val reply = unavailable(PhoneAbility.NOTIFICATION_REPLY, full(access = setOf(PhoneAccess.ACCESSIBILITY)))
        assertEquals(PhoneUnavailable.ACCESS_OFF, reply.reason)
        assertTrue(reply.sentence.contains("Benachrichtigungszugriff"))
        val script = unavailable(PhoneAbility.APP_SCRIPT, full(access = setOf(PhoneAccess.NOTIFICATION_LISTENER)))
        assertEquals(PhoneUnavailable.ACCESS_OFF, script.reason)
        assertTrue(script.sentence.contains("Bedienungshilfen"))
        assertTrue(script.sentence.contains("Eingeschränkte Einstellungen"))
        assertEquals(PhoneAbilityStatus.Ready, PhoneAbilities.status(PhoneAbility.CALL, full(access = emptySet())))
    }

    @Test fun theFirstThingInTheWayIsTheOneReported() {
        // Not in the installation beats everything; then the device; then the permission.
        val nothing = PhoneInstallation(emptySet(), emptySet(), listenerDeclared = false, accessOn = emptySet(), telephony = false)
        assertEquals(PhoneUnavailable.NOT_IN_INSTALLATION, unavailable(PhoneAbility.CALL, nothing).reason)
        assertEquals(PhoneUnavailable.NO_TELEPHONY, unavailable(PhoneAbility.CALL, full(granted = emptySet(), telephony = false)).reason)
        assertEquals(PhoneUnavailable.PERMISSION_MISSING, unavailable(PhoneAbility.CALL, full(granted = emptySet())).reason)
    }
}
