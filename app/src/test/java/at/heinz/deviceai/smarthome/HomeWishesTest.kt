package at.heinz.deviceai.smarthome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The home lane's own sentences besides television orders; addresses are invented examples. */
class HomeWishesTest {
    private fun wish(text: String) = HomeWishes.parse(text)
    private fun local(text: String) = LocalIpv4.parse(text)!!

    @Test fun searchingTheWlan() {
        listOf("Such meine Geräte im WLAN", "Suche alle Geräte im Netzwerk", "Finde die Geräte", "Welche Geräte sind im WLAN?",
            "Was für Geräte gibt es im Heimnetz", "Zeig mir alle Geräte im WLAN", "Geräte im WLAN suchen", "Such den Fernseher",
            "Such nach Geräten im Wi-Fi").forEach { assertEquals(it, HomeWish.Discover, wish(it)) }
    }

    @Test fun pairingForgettingAndAskingWhichIsPaired() {
        assertEquals(HomeWish.Pair(false), wish("Koppel den Fernseher"))
        assertEquals(HomeWish.Pair(false), wish("Verbinde dich mit dem Fernseher"))
        assertEquals(HomeWish.Pair(true), wish("Koppel den Fernseher neu"))
        assertEquals(HomeWish.Pair(true), wish("Den Fernseher neu koppeln"))
        assertEquals(HomeWish.Forget, wish("Vergiss den Fernseher"))
        assertEquals(HomeWish.Forget, wish("Entkopple dich vom Fernseher".replace("vom", "von dem")))
        assertEquals(HomeWish.Status, wish("Welcher Fernseher ist gekoppelt?"))
        assertEquals(HomeWish.Status, wish("Ist der Fernseher gekoppelt?"))
        // An order is no question: the question mark makes it not this lane's.
        assertNull(wish("Koppel den Fernseher?"))
    }

    @Test fun theOwnerNamesAnAddressOrAHardwareAddress() {
        assertEquals(HomeWish.OwnerAddress(null, local("192.168.1.20")), wish("Mein Fernseher hat die Adresse 192.168.1.20"))
        assertEquals(HomeWish.OwnerAddress(HomeAdapter.SONY_SIMPLE_IP, local("192.168.1.20")),
            wish("Mein Fernseher ist ein Sony mit der Adresse 192.168.1.20"))
        assertEquals(HomeWish.OwnerAddress(HomeAdapter.SAMSUNG_TIZEN, local("10.0.0.7")), wish("Mein Samsung Fernseher ist unter 10.0.0.7"))
        assertEquals(HomeWish.OwnerMac("A0:B1:C2:D3:E4:F5"), wish("Die MAC-Adresse vom Fernseher ist a0-b1-c2-d3-e4-f5"))
        // Not a device in the home network, not one device, not a hardware address of one device.
        listOf("Mein Fernseher hat die Adresse 8.8.8.8", "Mein Fernseher hat die Adresse 192.168.1.255",
            "Mein Fernseher hat die Adresse 192.168.1.20.5", "Mein Fernseher hat die Adresse 192.168.1.20 und 192.168.1.21",
            "Die MAC-Adresse vom Fernseher ist ff:ff:ff:ff:ff:ff", "Die MAC-Adresse vom Fernseher ist 01:00:5e:00:00:01",
            "Die MAC-Adresse vom Fernseher ist a0:b1:c2:d3:e4").forEach { assertNull(it, wish(it)) }
    }

    @Test fun neighbourSentencesAreNotWishesOfThisLane() {
        listOf("Ruf Anna an", "Schreib Anna auf WhatsApp, dass ich später komme", "Fass mir die Nachrichten zusammen",
            "Wo ist Anna", "Wie wird das Wetter morgen", "Welche Termine habe ich heute", "Spiel Musik von YouTube",
            "Navigiere nach Hause", "Öffne das PDF Argon4", "Such im Internet nach Fernsehern", "Such mir einen neuen Fernseher",
            "Verbinde dich mit dem Auto", "Koppel das Handy mit dem Auto", "Wie viel Akku hat das Auto",
            "Such meine Geräte nicht", "Zeig mir die Akte", "Welche Geräte kann ich kaufen?", "Mach ein Foto",
            "Starte die Figur", "Erklär mir den Fernseher").forEach { assertNull(it, wish(it)) }
    }
}
