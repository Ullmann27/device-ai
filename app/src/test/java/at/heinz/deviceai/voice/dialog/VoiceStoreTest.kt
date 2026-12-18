package at.heinz.deviceai.voice.dialog

import at.heinz.deviceai.cognitive.ConversationalLatencyCue
import at.heinz.deviceai.voice.ElevenLabsSpec
import at.heinz.deviceai.voice.ProsodyPreset
import at.heinz.deviceai.voice.VoiceFallbackNotice.Cause
import at.heinz.deviceai.voice.VoiceProfileSelection
import at.heinz.deviceai.voice.VoiceProfiles
import at.heinz.deviceai.voice.dialog.VoiceStore.Group
import at.heinz.deviceai.voice.dialog.VoiceStore.Plan
import at.heinz.deviceai.voice.dialog.VoiceStore.Rendering
import at.heinz.deviceai.voice.dialog.VoiceStore.Request
import at.heinz.deviceai.voice.dialog.VoiceStore.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceStoreTest {
    /** The requests the app would send today for the former voice and for another preset. */
    private val former = Rendering.of(VoiceProfiles.elevenLabs(VoiceProfileSelection()))
    private val calm = Rendering.of(VoiceProfiles.elevenLabs(VoiceProfileSelection(preset = ProsodyPreset.SOUVERAEN)))
    /** Literal values only, so the pinned keys do not move when a voice or a setting of the app changes. */
    private val golden = Rendering("AbCdEfGhIjKlMnOpQrSt", "speech-model-a", 0.5, 0.75, 0.0, true, null, "pcm_24000")
    private val goldenSlow = golden.copy(stability = 0.7, similarityBoost = 0.8, speed = 0.94)
    private val hex = Regex("[0-9a-f]{64}")

    private fun key(text: String, rendering: Rendering = former): String = VoiceStore.key(text, rendering)!!

    @Test fun theKeyIsTheSameEverywhereAndInEveryRun() {
        // Computed independently: SHA-256 over 4-byte big-endian length + UTF-8 bytes of each field in order.
        assertEquals("2659e1c9fd0252b92cddf446f9186da50fc1d6782b334effd6bef4ed801421d5", key("Wie bitte?", golden))
        assertEquals("c1ba8405dc61bcee9d97bb4a26d3553c9b52b5b4450195898c1d7f2e288a0b21", key("Größe: 1 € – „ja“ 😀", golden))
        assertEquals("1e7acd95e5375f4941207f92994cf224d52e2504e9667e0a22a4f233c7b96f5e", key("Wie bitte?", goldenSlow))
        assertEquals(key("Wie bitte?", golden), key("  Wie bitte?\u0020 ", golden))
        assertTrue(hex.matches(key("Wie bitte?", golden)))
        // What the app sends today can be keyed, and two presets never share a key.
        assertTrue(former.valid && calm.valid)
        assertEquals(VoiceStore.OUTPUT_FORMAT, former.outputFormat)
        assertNotEquals(key("Wie bitte?", former), key("Wie bitte?", calm))
    }

    @Test fun everythingThatChangesTheSoundChangesTheKey() {
        val base = key("Wie bitte?", golden)
        val variants = listOf(
            VoiceStore.key("Wie bitte", golden), VoiceStore.key("wie bitte?", golden), VoiceStore.key("Wie  bitte?", golden),
            VoiceStore.key("Wie bitte?", golden.copy(voiceId = "AbCdEfGhIjKlMnOpQrSu")),
            VoiceStore.key("Wie bitte?", golden.copy(modelId = "speech-model-b")),
            VoiceStore.key("Wie bitte?", golden.copy(stability = 0.501)),
            VoiceStore.key("Wie bitte?", golden.copy(similarityBoost = 0.8)),
            VoiceStore.key("Wie bitte?", golden.copy(style = 0.1)),
            VoiceStore.key("Wie bitte?", golden.copy(useSpeakerBoost = false)),
            // "not sent" and "1.0" are different requests.
            VoiceStore.key("Wie bitte?", golden.copy(speed = 1.0)),
            VoiceStore.key("Wie bitte?", golden.copy(speed = 0.94)),
            VoiceStore.key("Wie bitte?", golden.copy(speed = 0.95)),
            VoiceStore.key("Wie bitte?", golden.copy(outputFormat = "mp3_44100_128")),
            VoiceStore.key("Wie bitte?", goldenSlow))
        assertTrue(variants.all { it != null && hex.matches(it) })
        assertEquals(variants.size + 1, (variants + base).toSet().size)
    }

    @Test fun fieldsCannotRunIntoEachOther() {
        val one = VoiceStore.key("Hallo", former.copy(voiceId = "abcdefgh1", modelId = "x"))
        val other = VoiceStore.key("Hallo", former.copy(voiceId = "abcdefgh", modelId = "1x"))
        assertNotNull(one)
        assertNotNull(other)
        assertNotEquals(one, other)
        // A value moved from one number field to the next is a different key as well.
        assertNotEquals(VoiceStore.key("Hallo", former.copy(stability = 0.075, similarityBoost = 0.0)),
            VoiceStore.key("Hallo", former.copy(stability = 0.0, similarityBoost = 0.75)))
        assertNotEquals(key("1 0"), key("10"))
    }

    @Test fun whatOnlyTheDeviceVoiceUsesDoesNotChangeTheKey() {
        val spec = VoiceProfiles.elevenLabs(VoiceProfileSelection(preset = ProsodyPreset.WARM))
        val otherDevice = ElevenLabsSpec(spec.voiceId, spec.modelId,
            spec.prosody.copy(deviceRate = 0.6f, devicePitch = 1.3f, pausePercent = 140))
        assertEquals(VoiceStore.key("Wie bitte?", Rendering.of(spec)), VoiceStore.key("Wie bitte?", Rendering.of(otherDevice)))
        // Arithmetic noise of the spoken steps does not split the store.
        assertEquals(key("Wie bitte?", former.copy(stability = 0.58)), key("Wie bitte?", former.copy(stability = 0.5 + 0.08)))
        assertEquals(key("Wie bitte?", former.copy(stability = 0.58)), key("Wie bitte?", former.copy(stability = 0.5800000000000001)))
    }

    @Test fun whatCannotBeStoredGetsNoKey() {
        for (text in listOf("", "   ", "\n", "Zeile eins\nZeile zwei", "Piep\u0007", "\u0000", "a".repeat(VoiceStore.MAX_SPOKEN_CHARACTERS + 1),
            "x".repeat(1_000_000), "halb \uD83D", "\uDE00 halb", "\uD800\uD800"))
            assertNull("text of length ${text.length}", VoiceStore.key(text, former))
        assertNotNull(VoiceStore.key("a".repeat(VoiceStore.MAX_SPOKEN_CHARACTERS), former))
        val broken = listOf(
            former.copy(voiceId = ""), former.copy(voiceId = "../../etc/passwd"), former.copy(voiceId = "abc def ghi"),
            former.copy(voiceId = "a".repeat(41)), former.copy(modelId = ""), former.copy(modelId = "model v2"),
            former.copy(modelId = "a/b"), former.copy(modelId = "m".repeat(65)), former.copy(outputFormat = "pcm/24000"),
            former.copy(outputFormat = ""), former.copy(stability = Double.NaN), former.copy(stability = -0.001),
            former.copy(stability = 1.001), former.copy(similarityBoost = Double.POSITIVE_INFINITY),
            former.copy(similarityBoost = -1.0), former.copy(style = 2.0), former.copy(style = Double.NaN),
            former.copy(speed = 0.69), former.copy(speed = 1.21), former.copy(speed = Double.NaN),
            former.copy(speed = Double.NEGATIVE_INFINITY))
        for (rendering in broken) {
            assertFalse("$rendering", rendering.valid)
            assertNull("$rendering", VoiceStore.key("Wie bitte?", rendering))
        }
        // The limits of the documented ranges themselves are fine.
        for (rendering in listOf(former.copy(stability = 0.0), former.copy(stability = 1.0), former.copy(speed = 0.7),
            former.copy(speed = 1.2), former.copy(style = 1.0)))
            assertNotNull("$rendering", VoiceStore.key("Wie bitte?", rendering))
    }

    @Test fun thePackHoldsEveryFixedSentenceOnceAndInAStableOrder() {
        val pack = VoiceStore.phrasePack()
        assertEquals(pack, VoiceStore.phrasePack())
        assertEquals(pack.size, pack.map { it.spoken }.toSet().size)
        val texts = pack.map { it.text }.toSet()
        assertTrue(texts.containsAll(AskBackWording.FIXED))
        assertTrue(texts.containsAll(ConversationalLatencyCue.ALL))
        assertTrue(VoiceProfiles.TEST_SENTENCE in texts)
        assertTrue(Cause.entries.all { VoiceStore.notice(it) in texts })
        assertEquals(AskBackWording.FIXED.size, pack.count { it.group == Group.ASK_BACK })
        assertEquals(Cause.entries.map { VoiceStore.notice(it) }.toSet().size, pack.count { it.group == Group.VOICE_NOTICE })
        assertEquals(1, pack.count { it.group == Group.VOICE_TEST })
        assertEquals(0, pack.count { it.group == Group.EXTRA })
        assertEquals(VoiceProfiles.testSpoken.trim(), pack.single { it.group == Group.VOICE_TEST }.spoken)
        for (phrase in pack) {
            assertEquals(phrase.text, VoiceStore.spoken(phrase.text), phrase.spoken)
            assertTrue(phrase.text, phrase.spoken.length in 3..160)
            assertFalse(phrase.text, phrase.spoken.any { it.isISOControl() })
            // No gaps and no inserted content: only then can it be rendered ahead of time.
            assertFalse(phrase.text, phrase.text.contains("%") || phrase.text.contains("„") || phrase.text.contains("…"))
            assertNotNull(phrase.text, VoiceStore.key(phrase.spoken, former))
        }
        // The lead-in of announcements is worded elsewhere (IncomingMessageWording) and is not copied into this pack.
        assertTrue(pack.none { it.text.contains("stören", ignoreCase = true) })
        // Rendering the pack once is a small, known amount of billed characters.
        val job = VoiceStore.toRender(pack, former) { false }
        assertEquals(pack, job.phrases)
        assertEquals(pack.sumOf { it.spoken.length }, job.characters)
        assertTrue("characters ${job.characters}", job.characters in 600..2_500)
    }

    @Test fun otherPartsHandTheirFixedSentencesInBoundedAndChecked() {
        val base = VoiceStore.phrasePack()
        val withExtra = VoiceStore.phrasePack(listOf("Hey, darf ich dich kurz stören?", "Wie bitte?", "", "  ",
            "y".repeat(100_000), "Hey, darf ich dich kurz stören?"))
        assertEquals(base.size + 1, withExtra.size)
        assertEquals(base, withExtra.dropLast(1))
        assertEquals(Group.EXTRA, withExtra.last().group)
        assertEquals("Hey, darf ich dich kurz stören?", withExtra.last().text)
        // Only the first forty entries are looked at.
        val many = VoiceStore.phrasePack(List(10_000) { "Satz Nummer $it." })
        assertEquals(base.size + VoiceStore.MAX_EXTRA_PHRASES, many.size)
    }

    @Test fun afterAChangeOfVoiceOrPresetThePackIsDueAgain() {
        val pack = VoiceStore.phrasePack()
        val store = VoiceStore.packKeys(pack, former).toMutableSet()
        assertEquals(pack.size, store.size)
        assertEquals(VoiceStore.RenderJob(emptyList(), 0), VoiceStore.toRender(pack, former) { it in store })
        val removed = store.first()
        store.remove(removed)
        val one = VoiceStore.toRender(pack, former) { it in store }
        assertEquals(1, one.phrases.size)
        assertEquals(removed, VoiceStore.key(one.phrases.single().spoken, former))
        assertEquals(one.phrases.single().spoken.length, one.characters)
        // Another preset: not one stored sentence fits.
        assertEquals(pack, VoiceStore.toRender(pack, calm) { it in store }.phrases)
        assertTrue(VoiceStore.packKeys(pack, calm).none { it in VoiceStore.packKeys(pack, former) })
        // A rendering that cannot be keyed has nothing to render.
        assertEquals(VoiceStore.RenderJob(emptyList(), 0), VoiceStore.toRender(pack, former.copy(speed = 9.0)) { false })
    }

    private val reply = listOf("Gern.", "Es ist halb drei.", "Soll ich dich erinnern?")

    @Test fun nothingToSayOrSpeechOffIsSilentAndTheOwnersDeviceVoiceNeedsNoNotice() {
        assertEquals(Plan.Silent, VoiceStore.plan(Request(reply, former, null, speechOn = false), { true }))
        assertEquals(Plan.Silent, VoiceStore.plan(Request(emptyList(), former, null), { true }))
        assertEquals(Plan.Silent, VoiceStore.plan(Request(listOf("", "  ", "\n"), former, Cause.REQUEST_FAILED), { true }))
        assertEquals(Plan.DeviceVoice, VoiceStore.plan(Request(reply, null, null), { true }))
        assertEquals(Plan.DeviceVoice, VoiceStore.plan(Request(reply, null, Cause.NO_KEY), { false }))
        // A selection that cannot be keyed is treated like no fixed voice; nothing is looked up.
        var lookups = 0
        assertEquals(Plan.DeviceVoice, VoiceStore.plan(Request(reply, former.copy(voiceId = "x"), null), { lookups++; true }))
        assertEquals(0, lookups)
    }

    @Test fun aReplyThatIsWhollyStoredSoundsInTheFixedVoiceWithoutNetworkWhateverTheCause() {
        val store = reply.map { key(it) }.toSet()
        for (cause in listOf<Cause?>(null) + Cause.entries) {
            val plan = VoiceStore.plan(Request(reply, former, cause), { it in store }) as Plan.FixedVoice
            assertTrue("$cause", plan.withoutNetwork)
            assertEquals("$cause", 0, plan.charactersToRender)
            assertEquals("$cause", reply, plan.pieces.map { it.spoken })
            assertTrue("$cause", plan.pieces.all { it.source == Source.STORE && !it.keep && it.key in store })
        }
    }

    @Test fun missingPiecesAreRenderedOnlineAndOnlyPackSentencesAreKept() {
        val pack = VoiceStore.phrasePack()
        val packKeys = VoiceStore.packKeys(pack, former)
        val pieces = listOf("Wie bitte?", "Es ist halb drei.", "War das schon alles?")
        val store = setOf(key("War das schon alles?"))
        val plan = VoiceStore.plan(Request(pieces, former, null), { it in store }, packKeys) as Plan.FixedVoice
        assertFalse(plan.withoutNetwork)
        assertEquals("Wie bitte?".length + "Es ist halb drei.".length, plan.charactersToRender)
        assertEquals(listOf(Source.ONLINE, Source.ONLINE, Source.STORE), plan.pieces.map { it.source })
        // The fixed question is kept after rendering, the free sentence is not, the stored one needs nothing.
        assertEquals(listOf(true, false, false), plan.pieces.map { it.keep })
        assertEquals(pieces.map { key(it) }, plan.pieces.map { it.key })
    }

    @Test fun whenTheFixedVoiceCannotSayAllOfItTheWholeReplyGoesToTheSubstituteVoiceAnnouncedOnce() {
        val store = setOf(key("Gern."))
        val first = VoiceStore.plan(Request(reply, former, Cause.REQUEST_FAILED), { it in store }) as Plan.Substitute
        assertEquals(Cause.REQUEST_FAILED, first.cause)
        assertEquals(VoiceStore.notice(Cause.REQUEST_FAILED), first.notice)
        assertNull(first.noticeKey)
        // Already announced for this cause: no second announcement.
        assertEquals(Plan.Substitute(Cause.REQUEST_FAILED, null, null),
            VoiceStore.plan(Request(reply, former, Cause.REQUEST_FAILED, announced = Cause.REQUEST_FAILED), { it in store }))
        // Another cause is news again.
        val other = VoiceStore.plan(Request(reply, former, Cause.NO_KEY, announced = Cause.REQUEST_FAILED), { it in store })
        assertEquals(Plan.Substitute(Cause.NO_KEY, VoiceStore.notice(Cause.NO_KEY), null), other)
        // When the announcement itself is stored, the fixed voice can say it.
        val noticeKey = key(VoiceStore.spoken(VoiceStore.notice(Cause.REQUEST_FAILED)))
        val spokenByFixedVoice = VoiceStore.plan(Request(reply, former, Cause.REQUEST_FAILED), { it in store + noticeKey })
        assertEquals(Plan.Substitute(Cause.REQUEST_FAILED, VoiceStore.notice(Cause.REQUEST_FAILED), noticeKey), spokenByFixedVoice)
    }

    @Test fun oneReplyIsNeverSplitBetweenTwoVoicesAndAPrivateReplyIsNeverSentOut() {
        val pieces = listOf("Eins.", "Zwei.", "Drei.", "Vier.")
        val keys = pieces.map { key(it) }
        var checked = 0
        for (mask in 0 until 16) for (cause in listOf<Cause?>(null) + Cause.entries) {
            val store = keys.filterIndexed { index, _ -> mask and (1 shl index) != 0 }.toSet()
            val plan = VoiceStore.plan(Request(pieces, former, cause), { it in store })
            val label = "mask $mask cause $cause"
            when (plan) {
                is Plan.FixedVoice -> {
                    assertEquals(label, pieces, plan.pieces.map { it.spoken })
                    // Without the service only a wholly stored reply stays in the fixed voice.
                    if (cause != null) assertTrue(label, plan.pieces.all { it.source == Source.STORE })
                    assertEquals(label, plan.pieces.filter { it.source == Source.ONLINE }.sumOf { it.spoken.length },
                        plan.charactersToRender)
                }
                is Plan.Substitute -> {
                    assertNotNull(label, cause)
                    assertEquals(label, cause, plan.cause)
                    assertTrue(label, mask != 15)
                }
                else -> org.junit.Assert.fail("$label: $plan")
            }
            if (cause == Cause.EXTERNAL_SPEECH_FORBIDDEN && mask != 15) assertTrue(label, plan is Plan.Substitute)
            checked++
        }
        assertEquals(16 * 5, checked)
    }

    @Test fun oversizedAndHostileRepliesAreBounded() {
        val asked = mutableListOf<String>()
        val long = "z".repeat(VoiceStore.MAX_SPOKEN_CHARACTERS + 1)
        val plan = VoiceStore.plan(Request(listOf("Gern.", long, "Zeile\u0000null"), former, null), { asked += it; true }) as Plan.FixedVoice
        assertEquals(listOf(Source.STORE, Source.ONLINE, Source.ONLINE), plan.pieces.map { it.source })
        assertNull(plan.pieces[1].key)
        assertNull(plan.pieces[2].key)
        assertTrue(plan.pieces.none { it.keep })
        assertEquals(long.length + "Zeile\u0000null".length, plan.charactersToRender)
        // The store is only ever asked with real keys.
        assertEquals(listOf(key("Gern.")), asked)
        // The same reply without the service: wholly substitute, nothing half.
        assertTrue(VoiceStore.plan(Request(listOf("Gern.", long), former, Cause.REQUEST_FAILED), { true }) is Plan.Substitute)

        // Very many pieces: only the first two hundred are looked up, the rest count as not stored.
        var lookups = 0
        val many = VoiceStore.plan(Request(List(100_000) { "Satz $it." }, former, null), { lookups++; true }) as Plan.FixedVoice
        assertEquals(VoiceStore.MAX_PIECES, lookups)
        assertEquals(100_000, many.pieces.size)
        assertEquals(VoiceStore.MAX_PIECES, many.pieces.count { it.source == Source.STORE })
        assertTrue(many.pieces.drop(VoiceStore.MAX_PIECES).all { it.key == null && it.source == Source.ONLINE })
    }

    @Test fun theAnnouncementIsShortPersonalAndTrueForItsCause() {
        for (cause in Cause.entries) {
            val sentence = VoiceStore.notice(cause)
            assertTrue(sentence, sentence.length in 20..100)
            assertTrue(sentence, sentence.contains("Gerätestimme"))
            assertTrue(sentence, sentence.contains("dir"))
            assertFalse(sentence, sentence.contains("Sie ") || sentence.contains("Ihnen"))
        }
        // A private reply is not explained with a missing network, and a missing key not with privacy.
        assertTrue(VoiceStore.notice(Cause.EXTERNAL_SPEECH_FORBIDDEN).contains("bleibt auf dem Gerät"))
        assertTrue(VoiceStore.notice(Cause.NO_KEY).contains("Schlüssel"))
        assertFalse(VoiceStore.notice(Cause.REQUEST_FAILED).contains("Schlüssel"))
        assertEquals(VoiceStore.notice(Cause.REQUEST_FAILED), VoiceStore.notice(Cause.INTERNET_NOT_ALWAYS_ON))
    }
}
