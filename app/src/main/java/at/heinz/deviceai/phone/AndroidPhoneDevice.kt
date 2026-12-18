package at.heinz.deviceai.phone

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import android.telecom.TelecomManager
import android.telephony.SmsManager
import at.heinz.deviceai.ScreenObservationBus
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.notifications.NotificationAnnouncementSettings
import at.heinz.deviceai.sending.AndroidOwnerSendContacts
import at.heinz.deviceai.sending.OwnerContactPhone
import java.time.ZonedDateTime
import java.util.UUID

/**
 * The Android side of the phone lane. Everything it starts goes through the Activity ([OwnerAreaHost.launch]); every
 * read is one bounded query that is neither cached nor stored nor logged. Permissions are never assumed: a call
 * without one ends in Android's SecurityException, which is reported as „did not work“, never as success.
 *
 * Sources (Android reference, read 2026-12-18): AudioManager.getMode() (no permission); CallLog.Calls (READ_CALL_LOG);
 * Telephony.Sms.Inbox (READ_SMS); SmsManager.divideMessage / sendTextMessage / sendMultipartTextMessage with a sent
 * PendingIntent per part (SEND_SMS); TelecomManager.acceptRingingCall() and endCall() (ANSWER_PHONE_CALLS, deprecated
 * since API 29 – whether they still act on the owner's phone is not verified); Intent.ACTION_VIEW with
 * CallLog.Calls.CONTENT_TYPE for the phone app's call log; Intent.CATEGORY_APP_MESSAGING for the SMS app.
 */
internal class AndroidPhoneDevice(private val host: OwnerAreaHost) : PhoneDevice {
    private val context: Context get() = host.context

    override fun installation(): PhoneInstallation {
        val manager = context.packageManager
        val declared = requestedPermissions(manager)
        val granted = declared.filter { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }.toSet()
        val access = buildSet {
            if (runCatching { NotificationAnnouncementSettings.isAccessGranted(context) }.getOrDefault(false))
                add(PhoneAccess.NOTIFICATION_LISTENER)
            if (ScreenObservationBus.liveAccess() != null) add(PhoneAccess.ACCESSIBILITY)
        }
        return PhoneInstallation(declared, granted, NotificationAnnouncementSettings.isSupported(context), access,
            manager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY))
    }

    override fun callState(): PhoneCallState {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return PhoneCallState.UNKNOWN
        return runCatching { PhoneCallStates.of(audio.mode) }.getOrDefault(PhoneCallState.UNKNOWN)
    }

    override fun now(): ZonedDateTime = ZonedDateTime.now()

    override fun start(launch: PhoneLaunch): Boolean {
        val intent = Intent(launch.action, Uri.parse(launch.uri))
        if (launch.packageName.isNotEmpty()) intent.setPackage(launch.packageName)
        launch.extras.forEach { (key, value) -> intent.putExtra(key, value) }
        return host.launch(intent)
    }

    override fun openCallLog(): Boolean = host.launch(Intent(Intent.ACTION_VIEW).setType(CallLog.Calls.CONTENT_TYPE))

    override fun openMessages(): Boolean {
        if (host.launch(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING))) return true
        // Some phones register their SMS app only as the default SMS package.
        val name = runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull() ?: return false
        val start = context.packageManager.getLaunchIntentForPackage(name) ?: return false
        return host.launch(start)
    }

    override fun contacts(): List<OwnerContactPhone> = AndroidOwnerSendContacts(context).phones()

    override fun callLog(filter: PhoneCallFilter, limit: Int): List<PhoneCallEntry> {
        val types = when (filter) {
            PhoneCallFilter.ALL -> null
            PhoneCallFilter.MISSED -> listOf(CallLog.Calls.MISSED_TYPE)
            PhoneCallFilter.INCOMING -> listOf(CallLog.Calls.INCOMING_TYPE, CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE)
            PhoneCallFilter.OUTGOING -> listOf(CallLog.Calls.OUTGOING_TYPE)
        }
        // Built from constants only; nothing the owner or a third party said goes into the selection.
        val selection = types?.joinToString(",", "${CallLog.Calls.TYPE} IN (", ")")
        val rows = ArrayList<PhoneCallEntry>()
        val cursor = context.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.CACHED_NAME,
            CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION,
            CallLog.Calls.NUMBER_PRESENTATION), selection, null, "${CallLog.Calls.DATE} DESC")
            ?: throw IllegalStateException("Anrufliste nicht verfügbar")
        cursor.use {
            while (it.moveToNext() && rows.size < limit) {
                val shown = it.isNull(5) || it.getInt(5) == CallLog.Calls.PRESENTATION_ALLOWED
                rows += PhoneCallEntry(it.getString(0)?.takeIf { name -> name.isNotBlank() },
                    it.getString(1)?.takeIf { number -> shown && number.isNotBlank() }, kind(it.getInt(2)),
                    it.getLong(3), if (it.isNull(4)) 0L else it.getLong(4))
            }
        }
        return rows
    }

    override fun smsInbox(unreadOnly: Boolean, limit: Int): List<PhoneSmsEntry> {
        val names = HashMap<String, String?>()
        val contactsReadable = context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val rows = ArrayList<PhoneSmsEntry>()
        val cursor = context.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.READ), if (unreadOnly) "${Telephony.Sms.READ} = 0" else null,
            null, "${Telephony.Sms.DATE} DESC") ?: throw IllegalStateException("SMS-Eingang nicht verfügbar")
        cursor.use {
            while (it.moveToNext() && rows.size < limit) {
                val address = it.getString(0)?.trim().orEmpty()
                val name = if (contactsReadable && address.isNotEmpty()) names.getOrPut(address) { contactName(address) } else null
                rows += PhoneSmsEntry(name ?: address, it.getString(1).orEmpty(), it.getLong(2), !it.isNull(3) && it.getInt(3) != 0)
            }
        }
        return rows
    }

    override fun smsParts(text: String): Int? = runCatching { smsManager().divideMessage(text).size }.getOrNull()

    override fun sendSms(number: PhoneNumber, text: String, done: (PhoneSmsOutcome) -> Unit) {
        val app = context.applicationContext
        val manager = runCatching { smsManager() }.getOrElse { done(PhoneSmsOutcome.Failed("der SMS-Dienst ist nicht verfügbar")); return }
        val parts = runCatching { manager.divideMessage(text) }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: run { done(PhoneSmsOutcome.Failed("Android konnte die Nachricht nicht aufteilen")); return }
        // Without a way to hear Android's report nothing is sent (fail closed, no crash on the UI thread).
        val watch = try { SentWatch(app, parts.size, done) } catch (_: RuntimeException) {
            done(PhoneSmsOutcome.Failed("Android ließ die Sendemeldung nicht zu"))
            return
        }
        try {
            val sent = parts.indices.map { part ->
                PendingIntent.getBroadcast(app, part, Intent(watch.action).setPackage(app.packageName).putExtra(EXTRA_PART, part),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
            }
            if (parts.size == 1) manager.sendTextMessage(number.dial, null, parts[0], sent[0], null)
            else manager.sendMultipartTextMessage(number.dial, null, parts, ArrayList(sent), null)
        } catch (_: SecurityException) {
            watch.finish(PhoneSmsOutcome.Failed("Android hat das Senden nicht erlaubt"))
            return
        } catch (error: RuntimeException) {
            watch.finish(PhoneSmsOutcome.Failed("Android meldet ${error.javaClass.simpleName}"))
            return
        }
        // Android's own timer, not the Activity's: the receiver is removed also when the Activity is gone meanwhile.
        watch.giveUpAfter(SEND_WAIT_MILLIS)
    }

    @Suppress("DEPRECATION")
    override fun answerCall(): Boolean = try {
        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        if (telecom == null) false else { telecom.acceptRingingCall(); true }
    } catch (_: SecurityException) {
        false
    } catch (_: RuntimeException) {
        false
    }

    @Suppress("DEPRECATION")
    override fun endCall(): Boolean {
        // TelecomManager.endCall() exists from API 28; below it there is no public way, and nothing is pretended.
        if (Build.VERSION.SDK_INT < 28) return false
        return try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            telecom != null && telecom.endCall()
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    /** The permissions the INSTALLED manifest declares – the edition follows from them, not from a build constant. */
    @Suppress("DEPRECATION")
    private fun requestedPermissions(manager: PackageManager): Set<String> {
        val info = if (Build.VERSION.SDK_INT >= 33)
            manager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        else manager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        return info.requestedPermissions?.filterNotNull()?.toSet().orEmpty()
    }

    @Suppress("DEPRECATION")
    private fun smsManager(): SmsManager =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) else SmsManager.getDefault()

    private fun contactName(address: String): String? = runCatching {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
        context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0)?.takeIf { name -> name.isNotBlank() } else null
        }
    }.getOrNull()

    private fun kind(type: Int): PhoneCallKind = when (type) {
        CallLog.Calls.INCOMING_TYPE -> PhoneCallKind.INCOMING
        CallLog.Calls.OUTGOING_TYPE -> PhoneCallKind.OUTGOING
        CallLog.Calls.MISSED_TYPE -> PhoneCallKind.MISSED
        CallLog.Calls.REJECTED_TYPE -> PhoneCallKind.REJECTED
        CallLog.Calls.BLOCKED_TYPE -> PhoneCallKind.BLOCKED
        CallLog.Calls.VOICEMAIL_TYPE -> PhoneCallKind.VOICEMAIL
        else -> PhoneCallKind.OTHER
    }

    /**
     * Waits for Android's report on every part of one SMS: all parts sent = sent, the first failure = failed. The
     * receiver is the app's own (not exported) and is removed after the report or the waiting time. Everything runs on
     * the main thread (receiver, timer, send).
     */
    private class SentWatch(private val app: Context, parts: Int, private val done: (PhoneSmsOutcome) -> Unit) {
        val action = app.packageName + ".PHONE_SMS_SENT." + UUID.randomUUID()
        private val results = IntArray(parts) { PENDING }
        private var finished = false
        private val timer = Handler(Looper.getMainLooper())
        private val giveUp = Runnable { finish(PhoneSmsOutcome.Unknown) }
        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val part = intent.getIntExtra(EXTRA_PART, -1)
                if (finished || part !in results.indices) return
                results[part] = resultCode
                if (resultCode != PhoneSmsResults.OK) finish(PhoneSmsOutcome.Failed(PhoneSmsResults.reason(resultCode)))
                else if (results.all { it == PhoneSmsResults.OK }) finish(PhoneSmsOutcome.Sent)
            }
        }

        init {
            val filter = IntentFilter(action)
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(receiver, filter)
        }

        fun giveUpAfter(millis: Long) {
            if (!finished) timer.postDelayed(giveUp, millis)
        }

        fun finish(outcome: PhoneSmsOutcome) {
            if (finished) return
            finished = true
            timer.removeCallbacks(giveUp)
            runCatching { app.unregisterReceiver(receiver) }
            done(outcome)
        }

        private companion object { const val PENDING = Int.MIN_VALUE }
    }

    private companion object {
        const val EXTRA_PART = "part"
        const val SEND_WAIT_MILLIS = 90_000L
    }
}
