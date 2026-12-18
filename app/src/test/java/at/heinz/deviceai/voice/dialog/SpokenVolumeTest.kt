package at.heinz.deviceai.voice.dialog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SpokenVolumeTest {
    @Test fun oneStepAtATimeAndNeverDownToSilence() {
        assertEquals(8, SpokenVolume.next(7, 15, louder = true))
        assertEquals(6, SpokenVolume.next(7, 15, louder = false))
        assertEquals(15, SpokenVolume.next(15, 15, louder = true))
        assertEquals(SpokenVolume.FLOOR, SpokenVolume.next(2, 15, louder = false))
        assertEquals(SpokenVolume.FLOOR, SpokenVolume.next(SpokenVolume.FLOOR, 15, louder = false))
        // A muted stream stays where it is on "leiser" and comes back one step on "lauter".
        assertEquals(0, SpokenVolume.next(0, 15, louder = false))
        assertEquals(1, SpokenVolume.next(0, 15, louder = true))
    }

    @Test fun valuesOutsideTheStreamAreClampedFirst() {
        assertEquals(15, SpokenVolume.next(40, 15, louder = true))
        assertEquals(14, SpokenVolume.next(40, 15, louder = false))
        assertEquals(1, SpokenVolume.next(-3, 15, louder = true))
        assertEquals(0, SpokenVolume.next(5, 0, louder = true))
        assertEquals(0, SpokenVolume.next(5, -1, louder = false))
    }

    @Test fun theSentenceSaysWhatReallyHappened() {
        assertEquals("Okay, lauter.", SpokenVolume.sentence(louder = true, before = 7, after = 8))
        assertEquals("Okay, leiser.", SpokenVolume.sentence(louder = false, before = 7, after = 6))
        assertEquals("Lauter geht es nicht mehr.", SpokenVolume.sentence(louder = true, before = 15, after = 15))
        assertNotEquals("Okay, leiser.", SpokenVolume.sentence(louder = false, before = 1, after = 1))
        // A refused change is never reported as done.
        val refused = SpokenVolume.sentence(louder = true, before = 7, after = null)
        assertEquals("Die Lautstärke konnte ich gerade nicht ändern.", refused)
        // The device moved the other way (another app changed it at the same moment): no "Okay".
        assertNotEquals("Okay, lauter.", SpokenVolume.sentence(louder = true, before = 7, after = 6))
    }
}
