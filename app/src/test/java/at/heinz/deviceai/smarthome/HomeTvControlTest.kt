package at.heinz.deviceai.smarthome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The television drivers alone, against invented televisions: every outcome is a true sentence. */
class HomeTvControlTest {
    private val net = FakeHomeNet()
    private val control = HomeTvControl(net)
    private fun address(text: String) = LocalIpv4.parse(text)!!

    @Test fun lgPairingThatTheOwnerDeclinesPairsNothing() {
        val lg = FakeLgTv("192.168.1.21", ownerAllows = false)
        net.devices[lg.address] = lg
        val pairing = control.pair(HomeAdapter.LG_WEBOS, address(lg.address), "", null)
        assertEquals(HomePairing.NotPaired("Der LG-Fernseher hat die Kopplung abgelehnt: 403 User denied access."), pairing)
    }

    @Test fun lgAsksForANewPairingWhenTheStoredKeyIsNoLongerKnown() {
        val lg = FakeLgTv("192.168.1.21")
        net.devices[lg.address] = lg
        val tv = PairedTv(HomeAdapter.LG_WEBOS, address(lg.address), "", null, lg.pin, "anotherkey0001")
        val outcome = control.run(tv, HomeCommand.VolumeUp)
        assertTrue(outcome.pairingLost)
        assertFalse(outcome.sent)
        assertTrue(lg.uris.isEmpty())
    }

    @Test fun samsungThatRefusesTheStoredTokenNeedsANewPairing() {
        val samsung = FakeSamsungTv("192.168.1.20", ownerAllows = false)
        net.devices[samsung.address] = samsung
        val tv = PairedTv(HomeAdapter.SAMSUNG_TIZEN, address(samsung.address), "", samsung.mac, samsung.pin, "11111111")
        val outcome = control.run(tv, HomeCommand.VolumeUp)
        assertTrue(outcome.pairingLost)
        assertTrue(samsung.keys.isEmpty())
    }

    @Test fun samsungLearnsANewTokenAndSaysWhenKeysAreOnlySent() {
        val samsung = FakeSamsungTv("192.168.1.20", reportsState = false)
        net.devices[samsung.address] = samsung
        val tv = PairedTv(HomeAdapter.SAMSUNG_TIZEN, address(samsung.address), "", samsung.mac, samsung.pin, null)
        val outcome = control.run(tv, HomeCommand.ChannelUp)
        assertEquals(HomeTvOutcome("Gesendet: einen Sender weiter.", true, tv.copy(secret = samsung.token)), outcome)
        // Without a reported power state the aus-key is only reported as sent.
        assertEquals("Ich habe die Aus-Taste gesendet.", control.run(tv.copy(secret = samsung.token), HomeCommand.PowerOff).sentence)
    }

    @Test fun samsungOffThatIsAlreadyOffAndOnWithoutAHardwareAddress() {
        val samsung = FakeSamsungTv("192.168.1.20", state = "off")
        net.devices[samsung.address] = samsung
        val tv = PairedTv(HomeAdapter.SAMSUNG_TIZEN, address(samsung.address), "", null, samsung.pin, samsung.token)
        assertEquals("Der Fernseher antwortet nicht – er ist wohl schon aus oder nicht im WLAN.", control.run(tv, HomeCommand.PowerOff).sentence)
        assertEquals(HomeTvControl.NEEDS_MAC, control.run(tv, HomeCommand.PowerOn).sentence)
        assertTrue(net.wakes.isEmpty())
        // With the address the set is woken; it reports „on“ once it is up.
        val woken = control.run(tv.copy(mac = samsung.mac), HomeCommand.PowerOn)
        assertEquals("Der Fernseher ist an.", woken.sentence)
        assertEquals(1, net.wakes.size)
    }

    @Test fun samsungThatNeverWakesIsReportedHonestly() {
        val samsung = FakeSamsungTv("192.168.1.20", state = "off", mac = "A0:B1:C2:D3:E4:F5")
        net.devices[samsung.address] = samsung
        val tv = PairedTv(HomeAdapter.SAMSUNG_TIZEN, address(samsung.address), "", "02:00:00:00:00:01", samsung.pin, samsung.token)
        val outcome = control.run(tv, HomeCommand.PowerOn)
        assertFalse(outcome.sent)
        assertTrue(outcome.sentence.startsWith("Ich habe das Aufweck-Signal geschickt, aber der Fernseher hat sich nicht gemeldet."))
        assertEquals(HomeTvControl.WAKE_CHECKS * HomeTvControl.POWER_CHECK_GAP_MS, net.paused)
    }

    @Test fun sonyWithoutSimpleIpControlIsNotPaired() {
        val sony = FakeSonyTv("192.168.1.30", enabled = false)
        net.devices[sony.address] = sony
        val pairing = control.pair(HomeAdapter.SONY_SIMPLE_IP, address(sony.address), "", null)
        assertTrue(pairing is HomePairing.NotPaired)
    }

    @Test fun withoutWlanNothingIsTried() {
        net.noWlan = true
        val tv = PairedTv(HomeAdapter.SAMSUNG_TIZEN, address("192.168.1.20"), "", null, "ab".repeat(32), "55555555")
        assertEquals(HomeTvOutcome(HomeTvControl.NO_WLAN, false), control.run(tv, HomeCommand.VolumeUp))
        assertEquals(HomePairing.NotPaired(HomeTvControl.NO_WLAN), control.pair(HomeAdapter.LG_WEBOS, address("192.168.1.21"), "", null))
    }

    @Test fun theSearchOnlyAsksForKnownTargetsAndReadsSamsungInformation() {
        val samsung = FakeSamsungTv("192.168.1.20")
        net.devices[samsung.address] = samsung
        net.answers = listOf(ssdpAnswer(samsung.address, HomeDeviceCatalog.SAMSUNG_REMOTE),
            ssdpAnswer("192.168.1.50", HomeDeviceCatalog.ROKU_TARGET))
        val search = control.search()
        assertEquals(HomeTvControl.SEARCH_TARGETS, net.searches.single())
        assertEquals(2, search.devices.size)
        val tv = search.televisions.single()
        assertEquals("TV Wohnzimmer", tv.name)
        assertEquals("A0:B1:C2:D3:E4:F5", tv.info?.wlanMac)
        // Roku is shown, never controlled.
        assertFalse(search.televisions.any { it.adapter == HomeAdapter.ROKU_ECP })
    }
}
