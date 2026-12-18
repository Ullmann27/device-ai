package at.heinz.deviceai.smarthome

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A television the owner has paired: how to reach it and what the pairing gave. */
internal data class PairedTv(
    val adapter: HomeAdapter,
    val address: LocalIpv4,
    /** Display name, bounded and free of the stage's separators. */
    val name: String,
    /** Hardware address for Wake-on-LAN (`AA:BB:CC:DD:EE:FF`), from the television's own report or the owner. */
    val mac: String? = null,
    /** SHA-256 of the television's TLS certificate as seen at pairing (Samsung, LG); later connections require it. */
    val pin: String? = null,
    /** Samsung's token or LG's client key; stored encrypted, never shown or logged. */
    val secret: String? = null,
    /** The station list as the television gave it (LG); Samsung and Sony give none over these interfaces. */
    val channels: List<TvChannel> = emptyList(),
    val inputs: List<TvInput> = emptyList(),
    /** The apps the television named, in its own order (no secret; read again when old or when a name is missing). */
    val apps: List<TvApp> = emptyList(),
    /** When [apps] was read, wall-clock milliseconds; 0 = never. */
    val appsAt: Long = 0L,
    val appsSource: TvAppSource = TvAppSource.NONE
) {
    val id: String get() = "${adapter.name.lowercase()}:${address.text}"
    val label: String get() = televisionLabel(adapter, name, address)
    override fun toString(): String = "PairedTv($id)"
}

/** „Samsung-Fernseher „Wohnzimmer“ (192.168.1.20)“; the name only where the television gave one of its own. */
internal fun televisionLabel(adapter: HomeAdapter, name: String?, address: LocalIpv4): String {
    val kind = "${adapter.label}-Fernseher"
    val own = name?.takeIf { it.isNotBlank() && it != kind && it != adapter.label }
    return if (own == null) "$kind (${address.text})" else "$kind „$own“ (${address.text})"
}

/** Where paired televisions are kept. The lane keeps at most [HomeTvRecords.MAX_TVS]. */
internal interface HomeTvStore {
    fun load(): List<PairedTv>
    fun save(tvs: List<PairedTv>)
}

/** The stored form of a paired television without its secret (the secret is encrypted apart from it). */
internal object HomeTvRecords {
    const val MAX_TVS = 4
    const val MAX_STORED_CHANNELS = 2_000

    fun toJson(tv: PairedTv): JSONObject = JSONObject()
        .put("adapter", tv.adapter.name).put("address", tv.address.text).put("name", tv.name)
        .put("mac", tv.mac ?: JSONObject.NULL).put("pin", tv.pin ?: JSONObject.NULL)
        .put("channels", JSONArray(tv.channels.take(MAX_STORED_CHANNELS).map {
            JSONObject().put("id", it.id).put("number", it.number).put("name", it.name)
        }))
        .put("inputs", JSONArray(tv.inputs.take(LgWebOsMessages.MAX_INPUTS).map { JSONObject().put("id", it.id).put("label", it.label) }))
        .put("apps", JSONArray(tv.apps.take(TvApps.MAX_APPS).map { app ->
            JSONObject().put("id", app.id).put("name", app.name).apply { app.kind?.let { put("kind", it) } }
        }))
        .put("appsAt", tv.appsAt).put("appsSource", tv.appsSource.name)

    /** Null for a record that is damaged or names something this build does not control. */
    fun fromJson(record: JSONObject?, secret: String?): PairedTv? {
        if (record == null) return null
        val adapter = runCatching { HomeAdapter.valueOf(record.optString("adapter")) }.getOrNull()
            ?.takeIf { it == HomeAdapter.SAMSUNG_TIZEN || it == HomeAdapter.LG_WEBOS || it == HomeAdapter.SONY_SIMPLE_IP } ?: return null
        val address = HomeDeviceCatalog.hostAddress(record.optString("address")) ?: return null
        val name = HomeDeviceCatalog.plain(record.optString("name"), 60).ifEmpty { adapter.label }
        val mac = (record.opt("mac") as? String)?.takeIf { WakeOnLan.hardwareAddress(it) != null }
        val pin = (record.opt("pin") as? String)?.takeIf(HomeCertificatePin::valid)
        val channels = record.optJSONArray("channels")?.let { list ->
            (0 until minOf(list.length(), MAX_STORED_CHANNELS)).mapNotNull { index ->
                val row = list.optJSONObject(index) ?: return@mapNotNull null
                val id = (row.opt("id") as? String)?.takeIf { it.isNotEmpty() && it.length <= 200 } ?: return@mapNotNull null
                val shown = HomeDeviceCatalog.plain(row.optString("name"), 80).ifEmpty { return@mapNotNull null }
                TvChannel(id, row.optString("number").take(16), shown)
            }
        }.orEmpty()
        val inputs = record.optJSONArray("inputs")?.let { list ->
            (0 until minOf(list.length(), LgWebOsMessages.MAX_INPUTS)).mapNotNull { index ->
                val row = list.optJSONObject(index) ?: return@mapNotNull null
                val id = (row.opt("id") as? String)?.takeIf { it.isNotEmpty() && it.length <= 80 } ?: return@mapNotNull null
                TvInput(id, HomeDeviceCatalog.plain(row.optString("label"), 80).ifEmpty { id })
            }
        }.orEmpty()
        val apps = record.optJSONArray("apps")?.let { list ->
            (0 until minOf(list.length(), TvApps.MAX_APPS)).mapNotNull { index ->
                val row = list.optJSONObject(index) ?: return@mapNotNull null
                val id = (row.opt("id") as? String)?.takeIf(TvApps::validId) ?: return@mapNotNull null
                val shown = HomeDeviceCatalog.plain(row.optString("name"), TvApps.MAX_NAME).ifEmpty { return@mapNotNull null }
                runCatching { TvApp(id, shown, (row.opt("kind") as? Int)?.takeIf { it in 0..99 }) }.getOrNull()
            }.distinctBy { it.id }
        }.orEmpty()
        val appsAt = (record.opt("appsAt") as? Number)?.toLong()?.takeIf { it > 0 && apps.isNotEmpty() } ?: 0L
        val source = runCatching { TvAppSource.valueOf(record.optString("appsSource")) }.getOrNull()
            ?.takeIf { apps.isNotEmpty() } ?: TvAppSource.NONE
        return PairedTv(adapter, address, name, mac, pin, secret?.takeIf { it.length in 1..128 }, channels, inputs, apps, appsAt, source)
    }
}

/**
 * Paired televisions in the app's private preferences. The secret of each (Samsung token, LG client key) is encrypted
 * with AES-GCM under a non-exportable Android Keystore key of its own, the pattern of `SecureTokenStore`; it never
 * leaves the phone.
 */
internal class AndroidHomeTvStore(context: Context) : HomeTvStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): List<PairedTv> {
        val list = runCatching { JSONArray(prefs.getString(KEY_TVS, "[]") ?: "[]") }.getOrNull() ?: return emptyList()
        return (0 until minOf(list.length(), HomeTvRecords.MAX_TVS)).mapNotNull { index ->
            val record = list.optJSONObject(index) ?: return@mapNotNull null
            val id = "${record.optString("adapter").lowercase()}:${record.optString("address")}"
            HomeTvRecords.fromJson(record, decrypt(id))
        }
    }

    override fun save(tvs: List<PairedTv>) {
        val kept = tvs.take(HomeTvRecords.MAX_TVS)
        val editor = prefs.edit().putString(KEY_TVS, JSONArray(kept.map(HomeTvRecords::toJson)).toString())
        prefs.all.keys.filter { it.startsWith(SECRET_PREFIX) && kept.none { tv -> it == SECRET_PREFIX + tv.id } }
            .forEach { editor.remove(it) }
        kept.forEach { tv ->
            val secret = tv.secret
            if (secret == null) editor.remove(SECRET_PREFIX + tv.id) else encrypt(secret)?.let { editor.putString(SECRET_PREFIX + tv.id, it) }
        }
        editor.apply()
    }

    private fun encrypt(secret: String): String? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(cipher.doFinal(secret.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(id: String): String? = runCatching {
        val stored = prefs.getString(SECRET_PREFIX + id, null) ?: return null
        val (iv, data) = stored.split(':', limit = 2).takeIf { it.size == 2 } ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        return generator.generateKey()
    }

    companion object {
        private const val PREFS = "continuum_home_devices"
        private const val KEY_TVS = "paired_tvs_v1"
        private const val SECRET_PREFIX = "secret_"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "continuum_home_pairing_v1"
    }
}
