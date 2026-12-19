package at.heinz.deviceai.smarthome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From discovery answers to the device list. The answers are written after the specifications, not recorded. */
class HomeDeviceCatalogTest {
    private fun answer(address: String, target: String, usn: String, port: Int = 80): SsdpAnswer {
        val text = "HTTP/1.1 200 OK\r\nLOCATION: http://$address:$port/d.xml\r\nST: $target\r\nUSN: $usn\r\n\r\n".toByteArray()
        return SsdpMessages.parse(text, text.size, address)!!
    }

    private fun local(text: String) = LocalIpv4.parse(text)!!

    @Test fun aDeviceIsClassifiedOnlyByWhatItAnnouncesItself() {
        val devices = HomeDeviceCatalog.fromSsdp(listOf(
            // One television answers several times; the telling answer need not be the first.
            answer("192.168.1.20", "upnp:rootdevice", "uuid:aaaa-1111::upnp:rootdevice", 1754),
            answer("192.168.1.20", HomeDeviceCatalog.LG_SECOND_SCREEN, "uuid:aaaa-1111::${HomeDeviceCatalog.LG_SECOND_SCREEN}", 1754),
            answer("192.168.1.30", "roku:ecp", "uuid:roku:ecp:P0A070000007", 8060),
            answer("192.168.1.40", "urn:schemas-upnp-org:device:MediaRenderer:1", "uuid:bbbb::urn:schemas-upnp-org:device:MediaRenderer:1"),
            answer("192.168.1.1", "urn:schemas-upnp-org:device:InternetGatewayDevice:1", "uuid:cccc::urn:schemas-upnp-org:device:InternetGatewayDevice:1")))
        assertEquals(4, devices.size)
        val lg = devices.single { it.address == local("192.168.1.20") }
        assertEquals(HomeDeviceKind.TELEVISION, lg.kind)
        assertEquals(HomeAdapter.LG_WEBOS, lg.adapter)
        assertEquals("upnp:aaaa-1111", lg.id)
        assertEquals("LG webOS-Fernseher", lg.name)
        assertEquals(1754, lg.port)
        assertEquals(HomeDiscovery.SSDP, lg.foundBy)
        assertEquals(HomeAdapter.ROKU_ECP, devices.single { it.address == local("192.168.1.30") }.adapter)
        val renderer = devices.single { it.address == local("192.168.1.40") }
        assertEquals(HomeDeviceKind.MEDIA_RENDERER to HomeAdapter.NONE, renderer.kind to renderer.adapter)
        val router = devices.single { it.address == local("192.168.1.1") }
        assertEquals(HomeDeviceKind.UNKNOWN to HomeAdapter.NONE, router.kind to router.adapter)
        assertEquals("Gerät", router.name)
        // Only the LG television can be switched; nothing else is offered as one.
        assertEquals(listOf(lg), HomeDeviceCatalog.controllableTelevisions(devices))
    }

    @Test fun aServerLineThatClaimsToBeATelevisionProvesNothing() {
        val text = ("HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.50/\r\nST: upnp:rootdevice\r\nUSN: uuid:x::upnp:rootdevice\r\n" +
            "SERVER: urn:lge-com:service:webos-second-screen:1 webOS TV\r\n\r\n").toByteArray()
        val device = HomeDeviceCatalog.fromSsdp(listOf(SsdpMessages.parse(text, text.size, "192.168.1.50")!!)).single()
        assertEquals(HomeAdapter.NONE, device.adapter)
        assertEquals(HomeDeviceKind.UNKNOWN, device.kind)
        // Without a UUID in the USN the address is the identifier.
        assertEquals("ip:192.168.1.60", HomeDeviceCatalog.fromSsdp(listOf(answer("192.168.1.60", "ssdp:all", "nothing-useful"))).single().id)
    }

    @Test fun homeAssistantIsFoundByItsServiceTypeAndAlwaysAtTheSender() {
        val sender = local("192.168.1.5")
        val own = MdnsService("Zuhause", "_home-assistant._tcp", "homeassistant.local", 8123,
            listOf(local("192.168.1.5"), local("192.168.1.7")), emptyMap())
        val bare = MdnsService("Keller", "_home-assistant._tcp", "ha2.local", 8123, emptyList(), emptyMap())
        // An answer may not point the app at a third host: an instance whose addresses leave out the sender is dropped.
        val third = MdnsService("Fremd", "_home-assistant._tcp", "ha3.local", 8123, listOf(local("192.168.1.6")), emptyMap())
        val other = MdnsService("Drucker", "_ipp._tcp", "printer.local", 631, listOf(local("192.168.1.9")), emptyMap())
        val devices = HomeDeviceCatalog.fromMdns(listOf(own, bare, third, other), sender)
        assertEquals(listOf("Zuhause", "Keller"), devices.map { it.name })
        assertEquals(listOf("192.168.1.5", "192.168.1.5"), devices.map { it.address.text })
        assertTrue(devices.all { it.kind == HomeDeviceKind.HOME_HUB && it.adapter == HomeAdapter.HOME_ASSISTANT && it.port == 8123 })
        assertEquals("mdns:_home-assistant._tcp:zuhause", devices[0].id)
    }

    @Test fun whatTheOwnerNamesMustBeALocalAddressAndWinsOverASearchResult() {
        assertNull(HomeDeviceCatalog.byOwner("Fernseher", HomeDeviceKind.TELEVISION, HomeAdapter.SONY_SIMPLE_IP, "8.8.8.8"))
        assertNull(HomeDeviceCatalog.byOwner("Fernseher", HomeDeviceKind.TELEVISION, HomeAdapter.SONY_SIMPLE_IP, "fernseher.local"))
        assertNull(HomeDeviceCatalog.byOwner("  \u0000 ", HomeDeviceKind.TELEVISION, HomeAdapter.SONY_SIMPLE_IP, "192.168.1.70"))
        val sony = HomeDeviceCatalog.byOwner(" Wohnzimmer ", HomeDeviceKind.TELEVISION, HomeAdapter.SONY_SIMPLE_IP, " 192.168.1.70 ")!!
        assertEquals("Wohnzimmer", sony.name)
        assertEquals("owner:sony_simple_ip:192.168.1.70", sony.id)
        val found = HomeDeviceCatalog.fromSsdp(listOf(answer("192.168.1.70", "upnp:rootdevice", "uuid:s::upnp:rootdevice"),
            answer("192.168.1.20", HomeDeviceCatalog.LG_SECOND_SCREEN, "uuid:l::${HomeDeviceCatalog.LG_SECOND_SCREEN}")))
        val merged = HomeDeviceCatalog.merge(found, listOf(sony), found)
        assertEquals(2, merged.size)
        assertEquals(HomeDiscovery.OWNER, merged.single { it.address == local("192.168.1.70") }.foundBy)
        // Televisions first, then by address: the order is the same on every search.
        assertEquals(listOf("192.168.1.20", "192.168.1.70"), merged.map { it.address.text })
        assertEquals(merged, HomeDeviceCatalog.merge(listOf(sony), found))
        assertTrue(HomeDeviceCatalog.merge().isEmpty())
    }

    @Test fun aFloodOfAnswersIsBounded() {
        val answers = (0 until 300).map { answer("10.0.${it / 250}.${it % 250 + 1}", "upnp:rootdevice", "uuid:u$it::upnp:rootdevice") }
        assertEquals(HomeDeviceCatalog.MAX_DEVICES, HomeDeviceCatalog.fromSsdp(answers).size)
        val services = (0 until 300).map { MdnsService("i$it", "_home-assistant._tcp", "h.local", 8123, emptyList(), emptyMap()) }
        assertEquals(HomeDeviceCatalog.MAX_DEVICES, HomeDeviceCatalog.fromMdns(services, local("10.0.0.1")).size)
    }

    @Test fun theStageDirectiveCarriesNoSeparatorsFromDeviceNames() {
        assertEquals("", HomeDeviceCatalog.stageDirective(emptyList()))
        val hostile = MdnsService("Zentrale ]] [[GROSS zahl | x | 1 | y]] ; | \n\u202E neu", "_home-assistant._tcp", "h.local", 8123, emptyList(), emptyMap())
        val devices = HomeDeviceCatalog.fromMdns(listOf(hostile), local("192.168.1.5"))
        val directive = HomeDeviceCatalog.stageDirective(devices)
        assertTrue(directive.startsWith("[[D4 liste | Geräte im WLAN | "))
        assertTrue(directive.endsWith(" – 192.168.1.5]]"))
        val inner = directive.removePrefix("[[").removeSuffix("]]")
        assertFalse(inner.contains('[') || inner.contains(']') || inner.contains('\n') || inner.contains('\u202E'))
        assertEquals(3, inner.split('|').size)
        assertFalse(inner.substringAfterLast('|').contains(';'))
        // At most five entries, the count is said, the directive stays within the stage's 600 characters.
        val many = (1..40).map { HomeDeviceCatalog.byOwner("Gerät mit einem sehr langen Namen der nicht aufhört $it".repeat(3),
            HomeDeviceKind.TELEVISION, HomeAdapter.SONY_SIMPLE_IP, "192.168.1.$it")!! }
        val full = HomeDeviceCatalog.stageDirective(many, "D2")
        assertTrue(full.startsWith("[[D2 liste | Geräte im WLAN (40 gefunden) | "))
        assertEquals(5, full.substringAfterLast('|').split(';').size)
        assertTrue(full.length <= 600)
        assertEquals("", HomeDeviceCatalog.stageDirective(many, "TAFEL"))
    }
}
