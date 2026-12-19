package at.heinz.deviceai.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Owner finding (Fold7, Code64, 18.11.2026): Google Play Protect stopped the normal installation from browser and
 * file manager ("App wurde zum Schutz deines Geräts blockiert … Zugriff auf sensible Daten"). Its published rule
 * names SMS read/receive permissions, a notification listener and an accessibility service. The notification
 * listener was the only such declaration added since the builds that installed normally, so the normal owner build
 * no longer declares it; it stays available as an explicit build option. This test keeps it from coming back
 * unnoticed. (The accessibility service is older, is needed for device control and stays.)
 */
class NormalInstallManifestTest {
    private fun source(relative: String): String =
        listOf(File(relative), File("app", relative)).first { it.isFile }.readText()

    @Test fun theNormalBuildDeclaresNoNotificationListenerAndNoSmsAccess() {
        // Comments explain the absence; only real declarations count.
        val manifest = source("src/main/AndroidManifest.xml").replace(Regex("<!--[\\s\\S]*?-->"), "")
        assertFalse(manifest.contains("BIND_NOTIFICATION_LISTENER_SERVICE"))
        assertFalse(manifest.contains("NotificationListenerService"))
        assertFalse(manifest.contains("android.permission.READ_SMS"))
        assertFalse(manifest.contains("android.permission.RECEIVE_SMS"))
    }

    /**
     * Owner send orders („Schreib Anna auf WhatsApp …“) resolve a name in the address book. READ_CONTACTS is the one
     * permission added for them and is allowed; it is not in Play Protect's blocking rule. Sending itself goes through
     * WhatsApp and Gmail, so no SMS, call, account or contact-write permission may come with it. The exact set is
     * pinned: a further permission has to be added here deliberately.
     */
    @Test fun readContactsIsTheOnlyPermissionAddedForOwnerSendOrders() {
        val manifest = source("src/main/AndroidManifest.xml").replace(Regex("<!--[\\s\\S]*?-->"), "")
        val declared = Regex("<uses-permission\\s+android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toList()
        assertTrue(declared.count { it == "android.permission.READ_CONTACTS" } == 1)
        listOf("WRITE_CONTACTS", "SEND_SMS", "READ_SMS", "RECEIVE_SMS", "RECEIVE_MMS", "READ_CALL_LOG", "CALL_PHONE",
            "GET_ACCOUNTS", "READ_PHONE_STATE", "BIND_NOTIFICATION_LISTENER_SERVICE").forEach {
            assertFalse(it, declared.contains("android.permission.$it"))
        }
        assertTrue("unexpected permission set: $declared", declared.toSet() == setOf(
            "android.permission.INTERNET", "android.permission.RECORD_AUDIO", "android.permission.CAMERA",
            "android.permission.ACCESS_NETWORK_STATE", "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.POST_NOTIFICATIONS", "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION", "android.permission.QUERY_ALL_PACKAGES",
            "android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.READ_CONTACTS",
            // Added deliberately for the document desk (18.11.2026), see the test below.
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            // Added deliberately for the daily briefing (19.11.2026), see readCalendarIsTheOnlyPermissionAddedForTheBriefing.
            "android.permission.READ_CALENDAR",
            // Added deliberately for Continuum Navigation (18.12.2026), see locationIsAddedOnlyForTheNavigationInFront.
            "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION",
            // Added deliberately for Zuhause (18.12.2026), see wifiMulticastIsTheOnlyPermissionAddedForTheHomeLane.
            "android.permission.CHANGE_WIFI_MULTICAST_STATE",
            // Added deliberately for the car lane (18.12.2026), see bluetoothConnectIsTheOnlyPermissionAddedForTheCarLane.
            "android.permission.BLUETOOTH", "android.permission.BLUETOOTH_CONNECT",
            "com.termux.permission.RUN_COMMAND"))
    }

    /**
     * Zuhause („Such meine Geräte im WLAN“, „Schalte den Fernseher ein“, owner decision 18.12.2026): Android filters
     * multicast in the WLAN unless an app holds a WifiManager.MulticastLock, which needs CHANGE_WIFI_MULTICAST_STATE –
     * a normal permission granted at install, without a dialog (protection level „normal“ in Android's platform
     * manifest). The lane holds the lock only for one search. No location, no nearby-devices and no Wi-Fi state
     * permission comes with it: SSDP answers carry the sender's address, and sockets are bound to the WLAN through
     * ConnectivityManager (ACCESS_NETWORK_STATE, already declared).
     */
    @Test fun wifiMulticastIsTheOnlyPermissionAddedForTheHomeLane() {
        val manifest = source("src/main/AndroidManifest.xml").replace(Regex("<!--[\\s\\S]*?-->"), "")
        val declared = Regex("<uses-permission\\s+android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toList()
        assertTrue(declared.count { it == "android.permission.CHANGE_WIFI_MULTICAST_STATE" } == 1)
        listOf("ACCESS_WIFI_STATE", "CHANGE_WIFI_STATE", "NEARBY_WIFI_DEVICES",
            "ACCESS_BACKGROUND_LOCATION", "BLUETOOTH_SCAN").forEach {
            assertFalse(it, declared.contains("android.permission.$it"))
        }
        // ACCESS_FINE_LOCATION / ACCESS_COARSE_LOCATION are declared for the navigation (see
        // locationIsAddedOnlyForTheNavigationInFront) and BLUETOOTH / BLUETOOTH_CONNECT for the car lane (see
        // bluetoothConnectIsTheOnlyPermissionAddedForTheCarLane); the home lane itself uses neither.
        val transport = source("src/main/java/at/heinz/deviceai/smarthome/AndroidHomeTransport.kt")
        listOf("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "LocationManager", "Bluetooth").forEach {
            assertFalse(it, transport.contains(it))
        }
        // The lock is taken and released within one search; nothing listens in the background.
        assertTrue(transport.contains("createMulticastLock") && transport.contains("lock.release()"))
        assertTrue(transport.contains("setReferenceCounted(false)"))
    }

    /**
     * Car lane („Lies die Fehler vom Auto aus“, area auto, 18.12.2026): a serial Bluetooth connection to an OBD plug the
     * owner has already paired. BLUETOOTH_CONNECT is the one runtime permission added for it (Android 12+, Android asks
     * the owner the first time he asks for the car); BLUETOOTH, a normal permission, only up to Android 11
     * (maxSdkVersion 30). No scan, advertise, admin or privileged Bluetooth permission comes with it: the lane never
     * searches, pairs or switches Bluetooth on, so it needs no location either. Bluetooth is not required to install.
     * Whether Play Protect accepts a normally installed build with this declaration is NOT verified by this test –
     * only the device can show that.
     */
    @Test fun bluetoothConnectIsTheOnlyPermissionAddedForTheCarLane() {
        val manifest = source("src/main/AndroidManifest.xml").replace(Regex("<!--[\\s\\S]*?-->"), "")
        val declared = Regex("<uses-permission\\s+android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toList()
        assertTrue(declared.count { it == "android.permission.BLUETOOTH_CONNECT" } == 1)
        assertTrue(declared.count { it == "android.permission.BLUETOOTH" } == 1)
        listOf("BLUETOOTH_SCAN", "BLUETOOTH_ADMIN", "BLUETOOTH_ADVERTISE", "BLUETOOTH_PRIVILEGED", "ACCESS_BACKGROUND_LOCATION").forEach {
            assertFalse(it, declared.contains("android.permission.$it"))
        }
        // The legacy permission ends with Android 11, and the hardware is optional.
        assertTrue(Regex("<uses-permission\\s+android:name=\"android.permission.BLUETOOTH\"\\s+android:maxSdkVersion=\"30\"\\s*/>")
            .containsMatchIn(manifest))
        assertTrue(Regex("<uses-feature\\s+android:name=\"android.hardware.bluetooth\"\\s+android:required=\"false\"\\s*/>")
            .containsMatchIn(manifest))
        // A paired plug, the serial port profile, nothing else: no search, no pairing, no switching on.
        val transport = source("src/main/java/at/heinz/deviceai/car/AndroidObdTransport.kt")
        assertTrue(transport.contains("createRfcommSocketToServiceRecord(SERIAL_PORT)"))
        assertTrue(transport.contains("00001101-0000-1000-8000-00805F9B34FB"))
        assertTrue(transport.contains("bondedDevices"))
        listOf("startDiscovery", "cancelDiscovery", "createBond", "setPin", "ACTION_REQUEST_ENABLE", ".enable()",
            "createInsecureRfcomm", "getMethod(", "BluetoothLeScanner", "BLUETOOTH_SCAN").forEach {
            assertFalse(it, transport.contains(it))
        }
    }

    /**
     * Daily briefing („Was steht heute an?“, „Welche Termine habe ich heute?“, owner goal 19.11.2026): today's and
     * tomorrow morning's appointments come from the device calendar. READ_CALENDAR is the one permission added for
     * the briefing lane: a runtime permission Android asks the owner for, after a plain explanation, the first time
     * he asks for appointments. It is not in Play Protect's blocking rule (SMS, notification listener). The app can
     * only read: no calendar write, no call and no SMS permission comes with it – „Ruf Anna an“ opens the dialer
     * (ACTION_DIAL) and the weather uses a place the owner names. (The location permissions that exist since
     * 18.12.2026 belong to the navigation, see locationIsAddedOnlyForTheNavigationInFront.) Whether Play Protect
     * accepts a normally installed build with this declaration is NOT verified by this test – only the device can
     * show that.
     */
    @Test fun readCalendarIsTheOnlyPermissionAddedForTheBriefing() {
        val manifest = source("src/main/AndroidManifest.xml").replace(Regex("<!--[\\s\\S]*?-->"), "")
        val declared = Regex("<uses-permission\\s+android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toList()
        assertTrue(declared.count { it == "android.permission.READ_CALENDAR" } == 1)
        listOf("WRITE_CALENDAR", "CALL_PHONE", "READ_CALL_LOG", "READ_PHONE_STATE",
            "ACCESS_BACKGROUND_LOCATION", "SEND_SMS", "READ_SMS", "RECEIVE_SMS",
            "SCHEDULE_EXACT_ALARM", "USE_EXACT_ALARM", "SYSTEM_ALERT_WINDOW").forEach {
            assertFalse(it, declared.contains("android.permission.$it"))
        }
        // The calendar boundary only queries; the dialer is opened, a call is never placed.
        val boundary = source("src/main/java/at/heinz/deviceai/briefing/AndroidContinuumBriefing.kt")
        assertTrue(boundary.contains("CalendarContract.Instances.CONTENT_URI"))
        assertTrue(boundary.contains("Intent(Intent.ACTION_DIAL"))
        listOf("ACTION_CALL", ".insert(", ".update(", ".delete(", "CalendarContract.Events.CONTENT_URI", "WRITE_CALENDAR").forEach {
            assertFalse(it, boundary.contains(it))
        }
    }

    /**
     * Continuum Navigation („Navigiere nach Graz“, owner goal 18.12.2026) follows the car with the GPS of Android's
     * LocationManager. ACCESS_FINE_LOCATION (with ACCESS_COARSE_LOCATION, which Android 12+ asks for together) is the
     * one pair added for it: runtime permissions the lane asks for the first time the owner wants a route. No
     * background location and no location foreground service come with it – the guidance runs while Continuum is on
     * the screen, and the updates stop with the navigation. Whether Play Protect accepts a normally installed build
     * with this declaration is NOT verified by this test – only the device can show that.
     */
    @Test fun locationIsAddedOnlyForTheNavigationInFront() {
        val manifest = source("src/main/AndroidManifest.xml").replace(Regex("<!--[\\s\\S]*?-->"), "")
        val declared = Regex("<uses-permission\\s+android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toList()
        assertTrue(declared.count { it == "android.permission.ACCESS_FINE_LOCATION" } == 1)
        assertTrue(declared.count { it == "android.permission.ACCESS_COARSE_LOCATION" } == 1)
        listOf("ACCESS_BACKGROUND_LOCATION", "FOREGROUND_SERVICE_LOCATION", "ACCESS_LOCATION_EXTRA_COMMANDS",
            "ACCESS_MOCK_LOCATION").forEach {
            assertFalse(it, declared.contains("android.permission.$it"))
        }
        assertFalse(manifest.contains("foregroundServiceType=\"location\""))
        val device = source("src/main/java/at/heinz/deviceai/navigation/NavDevice.kt")
        assertTrue(device.contains("LocationManager.GPS_PROVIDER"))
        assertTrue(device.contains("removeUpdates"))
        assertFalse(device.contains("FusedLocationProviderClient"))
        val lane = source("src/main/java/at/heinz/deviceai/navigation/OwnerNavigationLane.kt")
        // askPermissions (18.12.2026) is the same runtime question; its answer also tells "Android asks another one" apart.
        assertTrue(lane.contains("host.askPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION"))
    }

    /**
     * Document desk („Öffne das PDF Argon4“, owner goal 18.11.2026): finding a PDF by name in the shared storage,
     * offline and inside the app, needs Android's „Zugriff auf alle Dateien“. It is the one permission added for it:
     * a special access the owner switches on himself in Android's settings and can switch off there – it is never
     * granted by an install or a dialog of this app. No media or legacy storage permission comes with it, and the
     * permissions Play Protect's blocking rule names (SMS, notification listener) stay absent. Whether Play Protect
     * accepts a normally installed build with this declaration is NOT verified by this test – only the device can show
     * that (see docs/handover/ARGON4-ABLAUF-GERAETECHECKLISTE-20261118.md).
     */
    @Test fun allFilesAccessIsTheOnlyPermissionAddedForTheDocumentDesk() {
        val manifest = source("src/main/AndroidManifest.xml").replace(Regex("<!--[\\s\\S]*?-->"), "")
        val declared = Regex("<uses-permission\\s+android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toList()
        assertTrue(declared.count { it == "android.permission.MANAGE_EXTERNAL_STORAGE" } == 1)
        listOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO",
            "READ_MEDIA_VISUAL_USER_SELECTED", "ACCESS_MEDIA_LOCATION", "MANAGE_MEDIA", "MANAGE_DOCUMENTS").forEach {
            assertFalse(it, declared.contains("android.permission.$it"))
        }
        assertFalse(manifest.contains("requestLegacyExternalStorage"))
        // The grant is asked for in Android's own settings page and checked before every walk; no Shizuku is involved.
        val library = source("src/main/java/at/heinz/deviceai/OwnerDeviceLibrary.kt")
        assertTrue(library.contains("Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION"))
        assertTrue(library.contains("Environment.isExternalStorageManager()"))
        assertFalse(library.contains("ShizukuBridge"))
    }

    @Test fun theListenerIsMergedOnlyOnExplicitRequest() {
        val overlay = source("src/notificationAccess/AndroidManifest.xml")
        assertTrue(overlay.contains("at.heinz.deviceai.notifications.ContinuumNotificationListener"))
        assertTrue(overlay.contains("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"))
        val build = source("build.gradle.kts")
        assertTrue(build.contains("providers.gradleProperty(\"continuumNotificationAccess\").orNull == \"true\""))
        assertTrue(build.contains("manifest.srcFile(\"src/notificationAccess/AndroidManifest.xml\")"))
    }

    /**
     * Full edition of the owner (area handy, 18.12.2026): call, call-log and SMS permissions plus the listener come only
     * from app/src/vollversion and only with -PcontinuumVollversion=true – never by default, never together with
     * continuumNotificationAccess (one manifest file per source set), and the switch touches no signing setting. The
     * normal build stays as pinned above. Whether Play Protect lets such an APK install outside adb is NOT verified here.
     */
    @Test fun theFullEditionIsMergedOnlyOnExplicitRequestAndNeverWithTheListenerSwitch() {
        val build = source("build.gradle.kts")
        assertTrue(build.contains("providers.gradleProperty(\"continuumVollversion\").orNull"))
        assertTrue(build.contains("if (continuumVollversionText == \"true\")"))
        assertTrue(build.contains("manifest.srcFile(\"src/vollversion/AndroidManifest.xml\")"))
        assertTrue(build.contains("require(continuumVollversionText == null || continuumVollversionText in setOf(\"true\", \"false\"))"))
        assertTrue(build.contains("require(continuumVollversionText != \"true\" || providers.gradleProperty(\"continuumNotificationAccess\").orNull != \"true\")"))
        val block = build.substring(build.indexOf("val continuumVollversionText"), build.indexOf("manifest.srcFile(\"src/vollversion/AndroidManifest.xml\")"))
        for (signing in listOf("signingConfig", "storeFile", "storePassword", "keyAlias", "keyPassword", "continuumLocalRenderUnsigned"))
            assertFalse(signing, block.contains(signing))
        val overlay = source("src/vollversion/AndroidManifest.xml").replace(Regex("<!--[\\s\\S]*?-->"), "")
        for (permission in listOf("CALL_PHONE", "ANSWER_PHONE_CALLS", "READ_CALL_LOG", "READ_SMS", "SEND_SMS"))
            assertTrue(permission, overlay.contains("android.permission.$permission"))
        for (never in listOf("RECEIVE_SMS", "WRITE_SMS", "READ_PHONE_STATE", "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS"))
            assertFalse(never, overlay.contains("android.permission.$never"))
    }

    @Test fun theSettingsSayHonestlyWhenAnnouncementsAreNotPartOfTheInstallation() {
        val activity = source("src/main/java/at/heinz/deviceai/AgentActivity.kt")
        assertTrue(activity.contains("NotificationAnnouncementSettings.isSupported(this)"))
        assertTrue(activity.contains("store.UNSUPPORTED_NOTICE"))
        assertTrue(NotificationAnnouncementSettings.UNSUPPORTED_NOTICE.contains("nicht enthalten"))
    }
}
