package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.cognitive.ConversationalLatencyCue
import at.heinz.deviceai.voice.ElevenLabsSpec
import at.heinz.deviceai.voice.SpeechTextShaper
import at.heinz.deviceai.voice.VoiceFallbackNotice
import at.heinz.deviceai.voice.VoiceProfiles
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/**
 * The fixed voice as a store of rendered sentences – as a MODEL only: under which key a sentence is kept, which
 * sentences are rendered ahead of time, and what happens to a reply when a sentence is not there. No audio, no
 * network and no file is touched here; nothing calls this yet.
 *
 * Why a store and not an offline copy of the voice: the voice service allows keeping and replaying its output, and
 * forbids using that output to train or improve any model. A sentence that was never rendered therefore cannot be
 * spoken in this voice without the network. The store makes the sentences the assistant says again and again sound
 * the same with and without network; everything else falls back to the device voice, audibly announced.
 *
 * Two rules the plan never breaks:
 *  - One reply is spoken in ONE voice. Either every piece comes from the fixed voice (store or network), or the
 *    whole reply goes to the substitute voice. Half a reply in each never happens.
 *  - A reply that must not leave the device ([VoiceFallbackNotice.Cause.EXTERNAL_SPEECH_FORBIDDEN]) is never sent
 *    for rendering. It can still sound in the fixed voice when every piece of it is already stored.
 */
object VoiceStore {
    /** Part of every key; raised whenever the request to the voice service changes in a way the key does not see. */
    const val KEY_VERSION = 1
    /** The format the existing speech path requests (`AndroidMayaSpeech`, `output_format=pcm_24000`). */
    const val OUTPUT_FORMAT = "pcm_24000"
    /** Longer text is not keyed: fixed sentences are short, and a key must never cost real time. */
    const val MAX_SPOKEN_CHARACTERS = 600
    /** Pieces of one reply that are looked up; pieces beyond it count as not stored. */
    const val MAX_PIECES = 200
    const val MAX_EXTRA_PHRASES = 40

    /** Everything in the request that changes how a sentence sounds. Device-only prosody is deliberately absent. */
    data class Rendering(
        val voiceId: String,
        val modelId: String,
        val stability: Double,
        val similarityBoost: Double,
        val style: Double,
        val useSpeakerBoost: Boolean,
        /** Null: the field is not sent (the former voice's request). That is a different request than 1.0. */
        val speed: Double?,
        val outputFormat: String = OUTPUT_FORMAT,
    ) {
        /** Inside the ranges the voice service documents; anything else is never keyed or stored. */
        val valid: Boolean
            get() = VoiceProfiles.validVoiceId(voiceId) && TOKEN.matches(modelId) && TOKEN.matches(outputFormat) &&
                stability in 0.0..1.0 && similarityBoost in 0.0..1.0 && style in 0.0..1.0 &&
                (speed == null || speed in 0.7..1.2)

        companion object {
            private val TOKEN = Regex("[A-Za-z0-9_.-]{1,64}")

            /** The request the existing speech path would send for [spec]. */
            fun of(spec: ElevenLabsSpec, outputFormat: String = OUTPUT_FORMAT): Rendering = Rendering(
                spec.voiceId, spec.modelId, spec.prosody.stability, spec.prosody.similarityBoost, spec.prosody.style,
                spec.prosody.useSpeakerBoost, spec.prosody.speed, outputFormat)
        }
    }

    /**
     * The key of [spoken] (the exact text that is sent, already shaped) in [rendering]: SHA-256 over a versioned,
     * length-prefixed encoding of every field, as 64 hexadecimal characters. Null when the text or the rendering
     * cannot be stored (empty, too long, control characters, broken Unicode, values outside the documented ranges).
     * Same input, same key – on every device and in every run.
     */
    fun key(spoken: String, rendering: Rendering): String? {
        if (!rendering.valid || spoken.length > MAX_SPOKEN_CHARACTERS) return null
        val text = spoken.trim()
        if (text.isEmpty() || text.any { it.isISOControl() }) return null
        val digest = MessageDigest.getInstance("SHA-256")
        val fields = listOf("continuum-voice-store", KEY_VERSION.toString(), rendering.outputFormat, rendering.voiceId,
            rendering.modelId, thousandths(rendering.stability), thousandths(rendering.similarityBoost),
            thousandths(rendering.style), if (rendering.useSpeakerBoost) "1" else "0",
            rendering.speed?.let(::thousandths) ?: "-", text)
        for (field in fields) {
            val bytes = utf8(field) ?: return null
            digest.update(byteArrayOf((bytes.size ushr 24).toByte(), (bytes.size ushr 16).toByte(),
                (bytes.size ushr 8).toByte(), bytes.size.toByte()))
            digest.update(bytes)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /** The text of [sentence] as it is spoken (and billed): shaped exactly like a reply. */
    fun spoken(sentence: String): String = SpeechTextShaper.shape(sentence).trim()

    // ------------------------------------------------------------------ sentences rendered ahead of time

    enum class Group {
        /** "Wie bitte?", "War das schon alles?" – the questions of [AskBackWording] without inserted text. */
        ASK_BACK,
        /** The announcement of the substitute voice ([notice]). */
        VOICE_NOTICE,
        /** "Mhm, Moment." – the existing signs of life while the model works. */
        LATENCY_CUE,
        /** The existing sentence of "Mit Continuum-Satz testen". */
        VOICE_TEST,
        /** Fixed sentences another part of the app hands in (for example the lead-in of an announcement). */
        EXTRA,
    }

    data class Phrase(val group: Group, val text: String, val spoken: String)

    /**
     * Every fixed sentence worth rendering once, in a stable order and without duplicates. Only sentences without
     * inserted names, numbers or content: a sentence with a gap cannot be rendered ahead of time. Wording that
     * belongs to other parts of the app is not copied here; they hand it in as [extra] (bounded).
     */
    fun phrasePack(extra: List<String> = emptyList()): List<Phrase> {
        val pack = LinkedHashMap<String, Phrase>()
        fun add(group: Group, text: String) {
            if (text.length > MAX_SPOKEN_CHARACTERS) return
            val shaped = spoken(text)
            if (shaped.isEmpty() || shaped.length > MAX_SPOKEN_CHARACTERS || shaped.any { it.isISOControl() }) return
            if (shaped !in pack) pack[shaped] = Phrase(group, text, shaped)
        }
        AskBackWording.FIXED.forEach { add(Group.ASK_BACK, it) }
        VoiceFallbackNotice.Cause.entries.forEach { add(Group.VOICE_NOTICE, notice(it)) }
        ConversationalLatencyCue.ALL.forEach { add(Group.LATENCY_CUE, it) }
        add(Group.VOICE_TEST, VoiceProfiles.TEST_SENTENCE)
        extra.asSequence().take(MAX_EXTRA_PHRASES).forEach { add(Group.EXTRA, it) }
        return pack.values.toList()
    }

    data class RenderJob(val phrases: List<Phrase>, val characters: Int)

    /**
     * What still has to be rendered so that [pack] is complete for [rendering], and how many characters the voice
     * service bills for it. After a change of voice or preset every key is new, so the whole pack is due again.
     */
    fun toRender(pack: List<Phrase>, rendering: Rendering, stored: (String) -> Boolean): RenderJob {
        val due = pack.filter { phrase -> key(phrase.spoken, rendering)?.let { !stored(it) } ?: false }
        return RenderJob(due, due.sumOf { it.spoken.length })
    }

    /** The keys of [pack] in [rendering]: a freshly rendered piece with one of these keys is worth keeping. */
    fun packKeys(pack: List<Phrase>, rendering: Rendering): Set<String> =
        pack.mapNotNullTo(LinkedHashSet()) { key(it.spoken, rendering) }

    // ------------------------------------------------------------------ one reply

    enum class Source { STORE, ONLINE }

    data class Piece(
        val spoken: String,
        /** Null: this piece cannot be stored (too long, or beyond [MAX_PIECES]). */
        val key: String?,
        val source: Source,
        /** Rendered now and part of the pack: keep it. */
        val keep: Boolean,
    )

    data class Request(
        /** The spoken pieces of ONE reply, in order, as they would be sent. */
        val pieces: List<String>,
        /** The fixed voice the owner selected; null when the device voice is the owner's own choice. */
        val rendering: Rendering?,
        /** Why the voice service cannot be used for this reply right now; null when it can. */
        val unavailable: VoiceFallbackNotice.Cause?,
        val speechOn: Boolean = true,
        /** The cause the substitute voice was last announced for ([VoiceFallbackNotice] keeps that state today). */
        val announced: VoiceFallbackNotice.Cause? = null,
    )

    sealed interface Plan {
        /** Nothing is spoken: voice output is off or there is nothing to say. */
        data object Silent : Plan
        /** The device voice speaks because the owner chose it. No announcement. */
        data object DeviceVoice : Plan
        /** The whole reply in the fixed voice. [charactersToRender] 0: it works without network and costs nothing. */
        data class FixedVoice(val pieces: List<Piece>, val charactersToRender: Int) : Plan {
            val withoutNetwork: Boolean get() = charactersToRender == 0
        }
        /**
         * The whole reply in the device voice. [notice] is spoken first when this cause was not announced yet (null
         * otherwise); [noticeKey] is set when that sentence itself is stored, so the fixed voice can say it.
         */
        data class Substitute(val cause: VoiceFallbackNotice.Cause, val notice: String?, val noticeKey: String?) : Plan
    }

    fun plan(request: Request, stored: (String) -> Boolean, packKeys: Set<String> = emptySet()): Plan {
        if (!request.speechOn) return Plan.Silent
        val spokenPieces = request.pieces.map { it.trim() }.filter { it.isNotEmpty() }
        if (spokenPieces.isEmpty()) return Plan.Silent
        val rendering = request.rendering?.takeIf { it.valid } ?: return Plan.DeviceVoice
        val pieces = spokenPieces.mapIndexed { index, spoken ->
            val key = if (index < MAX_PIECES) key(spoken, rendering) else null
            val inStore = key != null && stored(key)
            Piece(spoken, key, if (inStore) Source.STORE else Source.ONLINE, keep = !inStore && key != null && key in packKeys)
        }
        val toRender = pieces.filter { it.source == Source.ONLINE }
        if (toRender.isEmpty()) return Plan.FixedVoice(pieces, 0)
        val cause = request.unavailable ?: return Plan.FixedVoice(pieces, toRender.sumOf { it.spoken.length })
        // The fixed voice cannot say all of it: the whole reply goes to the substitute voice, announced once per cause.
        if (request.announced == cause) return Plan.Substitute(cause, notice = null, noticeKey = null)
        val sentence = notice(cause)
        return Plan.Substitute(cause, sentence, key(spoken(sentence), rendering)?.takeIf(stored))
    }

    /**
     * The spoken announcement of the substitute voice: short, per Du, and true for the cause. The existing
     * [VoiceFallbackNotice] keeps the visible status line and the "say it once" state; this is only what is heard.
     */
    fun notice(cause: VoiceFallbackNotice.Cause): String = when (cause) {
        VoiceFallbackNotice.Cause.NO_KEY ->
            "Für meine Stimme fehlt gerade der Schlüssel. Das hier liest dir die Gerätestimme vor."
        VoiceFallbackNotice.Cause.INTERNET_NOT_ALWAYS_ON, VoiceFallbackNotice.Cause.REQUEST_FAILED ->
            "Meine Stimme erreiche ich gerade nicht. Das hier liest dir die Gerätestimme vor."
        VoiceFallbackNotice.Cause.EXTERNAL_SPEECH_FORBIDDEN ->
            "Das bleibt auf dem Gerät. Deshalb liest es dir die Gerätestimme vor."
    }

    private fun thousandths(value: Double): String = Math.round(value * 1000.0).toString()

    /** Strict UTF-8: broken surrogates are refused instead of being replaced, so two broken texts cannot share a key. */
    private fun utf8(value: String): ByteArray? = try {
        val buffer = Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(value))
        ByteArray(buffer.remaining()).also { buffer.get(it) }
    } catch (_: CharacterCodingException) {
        null
    }
}
