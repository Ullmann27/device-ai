package at.heinz.deviceai.smarthome

import java.util.Locale

/** What the owner asks of the home lane besides a television order. */
internal sealed interface HomeWish {
    /** „Such meine Geräte im WLAN“, „Welche Geräte sind im WLAN?“, „Such den Fernseher“. */
    data object Discover : HomeWish
    /** „Koppel den Fernseher“, „Verbinde dich mit dem Fernseher“; [again]: „… neu“ drops the old pairing first. */
    data class Pair(val again: Boolean) : HomeWish
    /** „Mein Fernseher hat die Adresse 192.168.1.20“, „Mein Fernseher ist ein Samsung mit der Adresse …“. */
    data class OwnerAddress(val adapter: HomeAdapter?, val address: LocalIpv4) : HomeWish
    /** „Die MAC-Adresse vom Fernseher ist AA:BB:CC:DD:EE:FF“ – needed to switch a television on over the network. */
    data class OwnerMac(val mac: String) : HomeWish
    /** „Vergiss den Fernseher“, „Entkopple den Fernseher“. */
    data object Forget : HomeWish
    /** „Welcher Fernseher ist gekoppelt?“, „Ist der Fernseher gekoppelt?“ – a question of this lane. */
    data object Status : HomeWish
}

/**
 * The home lane's own sentences besides television orders ([HomeCommandParser]): searching the WLAN, pairing,
 * an address or hardware address the owner gives, forgetting a pairing, asking which television is paired.
 *
 * Pure and fail closed like the order parser: the whole utterance must fit one fixed form; a negation, an unknown
 * word, a public address or a malformed hardware address means: not a wish of this lane.
 */
internal object HomeWishes {
    const val MAX_TEXT = 160

    private val fillers = setOf("bitte", "mal", "doch", "jetzt", "kurz", "einmal", "hey", "ok", "okay", "danke", "gerne", "gern")
    private val televisions = setOf("fernseher", "fernsehers", "fernsehgerät", "fernsehgeraet", "fernsehgeräts",
        "fernsehgeraets", "tv", "glotze")
    private val brands = mapOf("samsung" to HomeAdapter.SAMSUNG_TIZEN, "lg" to HomeAdapter.LG_WEBOS,
        "sony" to HomeAdapter.SONY_SIMPLE_IP)

    private val ADDRESS = Regex("(?<![0-9.])(\\d{1,3}(?:\\.\\d{1,3}){3})(?![0-9.]*\\d)")
    private val MAC = Regex("(?i)(?<![0-9a-f:-])([0-9a-f]{2}(?:[:-][0-9a-f]{2}){5})(?![0-9a-f:-])")

    private const val NET = "(?:wlan|wifi|wi fi|netz|netzwerk|heimnetz|heimnetzwerk)"
    private const val IN_NET = "(?:im|in meinem|in unserem) $NET"
    private val discover = listOf(
        Regex("(?:such|suche|finde|find) (?:mir )?(?:alle |meine |die |unsere )?(?:geräte|geraete)(?: $IN_NET)?"),
        Regex("(?:such|suche) (?:nach )?(?:geräten|geraeten)(?: $IN_NET)?"),
        Regex("(?:zeig|zeige|liste) (?:mir )?(?:alle |meine |die |unsere )?(?:geräte|geraete) $IN_NET"),
        Regex("(?:welche|was für|was fuer) (?:geräte|geraete) (?:sind|gibt es|hast du|findest du|siehst du) $IN_NET"),
        Regex("(?:geräte|geraete) $IN_NET(?: suchen| finden| anzeigen| zeigen)?"),
        Regex("(?:such|suche|finde|find) (?:meinen |den |unseren )?<tv>(?: $IN_NET)?"))
    private val pair = listOf(
        Regex("(?:koppel|koppele|kopple|koppeln|verbinde|verbind) (?:dich )?(?:mit )?(?:dem |den |meinem |meinen |unserem |unseren )?<tv>( neu| erneut| nochmal| noch mal)?"),
        Regex("(?:den |meinen )?<tv> (neu |erneut )?(?:koppeln|verbinden)"))
    private const val OWNER = "(?:mein|der|unser)"
    private const val ADDRESS_WORD = "(?:ip )?adresse"
    private val ownerAddress = listOf(
        Regex("$OWNER (?:(samsung|lg|sony) )?<tv> (?:hat (?:die )?$ADDRESS_WORD|ist unter(?: der $ADDRESS_WORD)?|ist auf|steht auf|läuft auf|laeuft auf) <ip>"),
        Regex("$OWNER <tv> ist ein (samsung|lg|sony)(?: <tv>)? (?:mit (?:der )?$ADDRESS_WORD|unter(?: der $ADDRESS_WORD)?) <ip>"),
        Regex("(?:die )?$ADDRESS_WORD (?:vom|von meinem|von unserem|des|meines|unseres) (?:(samsung|lg|sony) )?<tv> ist <ip>"))
    private const val MAC_WORD = "(?:mac|hardware) adresse"
    private val ownerMac = listOf(
        Regex("(?:die )?$MAC_WORD (?:vom|von meinem|von unserem|von dem|des|meines|unseres) <tv> (?:ist|lautet) <mac>"),
        Regex("$OWNER <tv> hat (?:die )?$MAC_WORD <mac>"))
    private val forget = listOf(
        Regex("(?:vergiss|entkopple|entkoppel|entkoppele|trenne|trenn) (?:dich )?(?:von )?(?:den |dem |meinen |meinem )?<tv>"),
        Regex("(?:den |meinen )?<tv> (?:vergessen|entkoppeln|trennen)"))
    private val status = listOf(
        Regex("(?:welcher|welchen) <tv> (?:ist|hast du) (?:gekoppelt|verbunden|eingetragen)"),
        Regex("(?:ist|bist du mit) (?:der|dem|mein|meinem|unser|unserem) <tv> (?:gekoppelt|verbunden)"),
        Regex("mit welchem <tv> bist du (?:gekoppelt|verbunden)"))

    fun parse(raw: String?): HomeWish? {
        if (raw == null || raw.length > MAX_TEXT) return null
        if (raw.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }) return null
        var text = raw.lowercase(Locale.GERMAN)
        // An address and a hardware address keep their dots and colons; they become placeholders before the rest is cut.
        val addresses = ADDRESS.findAll(text).map { it.groupValues[1] }.toList()
        val macs = MAC.findAll(text).map { it.groupValues[1] }.toList()
        if (addresses.size > 1 || macs.size > 1) return null
        addresses.firstOrNull()?.let { text = text.replace(it, " <ip> ") }
        macs.firstOrNull()?.let { text = text.replace(it, " <mac> ") }
        val words = text.replace(Regex("[.,!?;:\"„“”‚‘’'()]"), " ").replace('-', ' ').trim()
            .split(Regex("\\s+")).filter { it.isNotEmpty() && it !in fillers }
            .map { if (it in televisions) "<tv>" else it }
        if (words.isEmpty() || words.size > 20) return null
        if (words.any { it == "nicht" || it == "kein" || it == "keinen" || it == "nie" }) return null
        if (words.any { word -> word != "<tv>" && word != "<ip>" && word != "<mac>" && word.any { !it.isLetterOrDigit() } }) return null
        val sentence = words.joinToString(" ")
        // A question mark belongs only to this lane's own questions.
        val question = raw.contains('?')
        if (discover.any { it.matches(sentence) }) return HomeWish.Discover
        if (status.any { it.matches(sentence) }) return HomeWish.Status
        if (question) return null
        pair.firstNotNullOfOrNull { it.matchEntire(sentence) }?.let { match ->
            return HomeWish.Pair(again = match.groupValues.drop(1).any { it.isNotBlank() })
        }
        if (forget.any { it.matches(sentence) }) return HomeWish.Forget
        ownerAddress.firstNotNullOfOrNull { it.matchEntire(sentence) }?.let { match ->
            val address = addresses.singleOrNull()?.let(HomeDeviceCatalog::hostAddress) ?: return null
            val brand = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }
            return HomeWish.OwnerAddress(brand?.let(brands::get), address)
        }
        if (ownerMac.any { it.matches(sentence) }) {
            val mac = macs.singleOrNull()?.replace('-', ':')?.uppercase() ?: return null
            return WakeOnLan.hardwareAddress(mac)?.let { HomeWish.OwnerMac(mac) }
        }
        return null
    }
}
