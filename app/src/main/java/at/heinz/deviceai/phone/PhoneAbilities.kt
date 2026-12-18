package at.heinz.deviceai.phone

import at.heinz.deviceai.Risk

/** The two editions of the app. The customer edition is the published one; the full edition is the owner's own. */
enum class PhoneEdition { CUSTOMER, FULL }

/** Access the owner switches on himself in Android's settings; no dialog of the app can grant it. */
enum class PhoneAccess(val label: String, val where: String) {
    ACCESSIBILITY("die Continuum-Bedienungshilfe", "Einstellungen → Bedienungshilfen"),
    NOTIFICATION_LISTENER("der Benachrichtigungszugriff", "Einstellungen → Benachrichtigungen → Benachrichtigungszugriff")
}

/** How the owner agrees before an ability runs. Maps onto the risk classes of the existing tool gate. */
enum class PhoneConfirmation(val risk: Risk) {
    /** Nothing leaves the phone and nothing private is read. */
    NONE(Risk.READ_ONLY),
    /** One clear yes to exactly what is shown. */
    EACH_TIME(Risk.CONFIRM),
    /** The gate's strong, second confirmation. */
    STRONG(Risk.DESTRUCTIVE)
}

/** What an ability's result shows to the brain that asked for it; the cloud-consent rule of the tool policy keys on it. */
enum class PhoneReveal { NOTHING, NAMES, CONTENT }

/**
 * Every phone ability of this area, with everything that decides whether it may run: the edition it belongs to, the
 * Android permissions and special access it needs, how the owner confirms it, and what its result reveals.
 *
 * [tool] is the name proposed for the tool registry; nothing is registered from here. A [PhoneEdition.CUSTOMER]
 * ability needs no permission and no special access at all (checked in [PhoneAbilities]); everything that does belongs
 * to the full edition, whose manifest overlay declares exactly [PhoneAbilities.overlayPermissions].
 *
 * Not listed because they exist elsewhere: announcing and reading incoming messages (notifications package), sending
 * through WhatsApp and Gmail (sending package), opening the dialer for "Ruf Anna an" (briefing package), music and
 * media keys (media area).
 */
enum class PhoneAbility(
    val tool: String,
    val label: String,
    val edition: PhoneEdition,
    val permissions: Set<String>,
    val access: PhoneAccess?,
    val confirmation: PhoneConfirmation,
    val reveals: PhoneReveal,
    /** Needs a device that can phone or text. */
    val telephony: Boolean,
    /** Has an effect outside the phone: a call, a message, a press in another app. */
    val outward: Boolean
) {
    DIAL("phone_dial", "Wähltastatur mit einer Nummer öffnen", PhoneEdition.CUSTOMER, emptySet(), null,
        PhoneConfirmation.EACH_TIME, PhoneReveal.NOTHING, telephony = true, outward = false),
    SMS_DRAFT("phone_sms_draft", "SMS-Entwurf in der SMS-App öffnen", PhoneEdition.CUSTOMER, emptySet(), null,
        PhoneConfirmation.EACH_TIME, PhoneReveal.NOTHING, telephony = true, outward = false),
    CALL("phone_call", "Direkt anrufen", PhoneEdition.FULL, setOf(PhonePermissions.CALL_PHONE), null,
        PhoneConfirmation.EACH_TIME, PhoneReveal.NOTHING, telephony = true, outward = true),
    CALL_CONTROL("phone_call_control", "Anruf annehmen oder beenden", PhoneEdition.FULL,
        setOf(PhonePermissions.ANSWER_PHONE_CALLS), null,
        PhoneConfirmation.EACH_TIME, PhoneReveal.NOTHING, telephony = true, outward = true),
    CALL_LOG("phone_call_log", "Anrufliste lesen", PhoneEdition.FULL, setOf(PhonePermissions.READ_CALL_LOG), null,
        PhoneConfirmation.EACH_TIME, PhoneReveal.CONTENT, telephony = false, outward = false),
    SMS_READ("phone_sms_read", "SMS lesen", PhoneEdition.FULL, setOf(PhonePermissions.READ_SMS), null,
        PhoneConfirmation.EACH_TIME, PhoneReveal.CONTENT, telephony = false, outward = false),
    SMS_SEND("phone_sms_send", "SMS direkt senden", PhoneEdition.FULL, setOf(PhonePermissions.SEND_SMS), null,
        PhoneConfirmation.EACH_TIME, PhoneReveal.NOTHING, telephony = true, outward = true),
    NOTIFICATION_REPLY("phone_notification_reply", "Über die Antwort-Aktion einer Benachrichtigung antworten",
        PhoneEdition.FULL, emptySet(), PhoneAccess.NOTIFICATION_LISTENER,
        PhoneConfirmation.EACH_TIME, PhoneReveal.NOTHING, telephony = false, outward = true),
    APP_SCRIPT("phone_app_script", "Feste Schrittfolge in einer anderen App ausführen", PhoneEdition.FULL, emptySet(),
        PhoneAccess.ACCESSIBILITY, PhoneConfirmation.EACH_TIME, PhoneReveal.NOTHING, telephony = false, outward = true)
}

/** The Android permission names this area uses, with what the owner calls them. Values from Android's reference. */
object PhonePermissions {
    const val CALL_PHONE = "android.permission.CALL_PHONE"
    const val ANSWER_PHONE_CALLS = "android.permission.ANSWER_PHONE_CALLS"
    const val READ_CALL_LOG = "android.permission.READ_CALL_LOG"
    const val READ_SMS = "android.permission.READ_SMS"
    const val SEND_SMS = "android.permission.SEND_SMS"

    /** The name Android's settings show for the permission group, as far as the owner needs it to find the switch. */
    fun label(permission: String): String = when (permission) {
        CALL_PHONE -> "Telefon (Anrufe starten)"
        ANSWER_PHONE_CALLS -> "Telefon (Anrufe annehmen und beenden)"
        READ_CALL_LOG -> "Anrufliste"
        READ_SMS -> "SMS (lesen)"
        SEND_SMS -> "SMS (senden)"
        else -> permission.substringAfterLast('.')
    }
}

/**
 * What this installation is, as Android reports it at run time. Plain values, so the decision is host-testable; the
 * app fills them from the package manager (requested and granted permissions, the declared listener service), the
 * settings (which access is switched on) and the telephony feature.
 */
data class PhoneInstallation(
    /** Permissions the installed package declares in its manifest. */
    val declaredPermissions: Set<String>,
    /** Permissions Android has granted right now. */
    val grantedPermissions: Set<String>,
    /** The notification listener service is declared in the installed manifest. */
    val listenerDeclared: Boolean,
    /** Special access the owner has switched on. */
    val accessOn: Set<PhoneAccess>,
    val telephony: Boolean
) {
    /**
     * The edition follows from the installed manifest alone, as the existing announcement feature already does for
     * its listener: full only when every permission of the overlay and the listener service are declared. Anything
     * missing means customer, so a build that lost a part of the overlay never half-offers the full abilities.
     */
    val edition: PhoneEdition
        get() = if (listenerDeclared && declaredPermissions.containsAll(PhoneAbilities.overlayPermissions)) PhoneEdition.FULL
        else PhoneEdition.CUSTOMER
}

enum class PhoneUnavailable { NOT_IN_INSTALLATION, NO_TELEPHONY, PERMISSION_MISSING, ACCESS_OFF }

sealed interface PhoneAbilityStatus {
    data object Ready : PhoneAbilityStatus
    /** [sentence] tells the owner plainly what is missing and where he changes it. */
    data class Unavailable(val reason: PhoneUnavailable, val sentence: String) : PhoneAbilityStatus
}

object PhoneAbilities {
    /** Exactly what the manifest overlay of the full edition declares as `uses-permission`; sorted for stable output. */
    val overlayPermissions: Set<String> = PhoneAbility.entries.filter { it.edition == PhoneEdition.FULL }
        .flatMap { it.permissions }.toSortedSet()

    init {
        // A customer ability that needed a permission or special access would quietly widen the published build.
        check(PhoneAbility.entries.none { it.edition == PhoneEdition.CUSTOMER && (it.permissions.isNotEmpty() || it.access != null) })
        check(PhoneAbility.entries.map { it.tool }.toSet().size == PhoneAbility.entries.size)
    }

    fun byTool(tool: String): PhoneAbility? = PhoneAbility.entries.firstOrNull { it.tool == tool }

    fun available(edition: PhoneEdition): List<PhoneAbility> =
        PhoneAbility.entries.filter { edition == PhoneEdition.FULL || it.edition == PhoneEdition.CUSTOMER }

    /**
     * Whether [ability] can run in [installation], tested in a fixed order so the owner hears the first thing that is
     * really in the way: the edition, the device, a permission, the special access. Asked before the owner is asked to
     * confirm, so that he never approves what cannot run.
     */
    fun status(ability: PhoneAbility, installation: PhoneInstallation): PhoneAbilityStatus {
        if (ability.edition == PhoneEdition.FULL && installation.edition != PhoneEdition.FULL)
            return PhoneAbilityStatus.Unavailable(PhoneUnavailable.NOT_IN_INSTALLATION,
                "„${ability.label}“ ist in dieser Installation nicht enthalten.")
        if (ability.telephony && !installation.telephony)
            return PhoneAbilityStatus.Unavailable(PhoneUnavailable.NO_TELEPHONY,
                "„${ability.label}“ geht auf diesem Gerät nicht: Es kann nicht telefonieren und keine SMS senden.")
        val missing = ability.permissions.filterNot { it in installation.grantedPermissions }.sorted()
        if (missing.isNotEmpty())
            return PhoneAbilityStatus.Unavailable(PhoneUnavailable.PERMISSION_MISSING,
                "Für „${ability.label}“ fehlt die Android-Berechtigung " +
                    missing.joinToString(" und ") { PhonePermissions.label(it) } +
                    ". Du erteilst sie in den Android-Einstellungen unter Apps → Continuum → Berechtigungen.")
        val access = ability.access
        if (access != null && access !in installation.accessOn)
            return PhoneAbilityStatus.Unavailable(PhoneUnavailable.ACCESS_OFF,
                "Für „${ability.label}“ ist ${access.label} nicht eingeschaltet (${access.where}). Sperrt Android den " +
                    "Schalter, erlaubst du zuerst in den App-Infos von Continuum über das Menü „Eingeschränkte Einstellungen zulassen“.")
        return PhoneAbilityStatus.Ready
    }
}
