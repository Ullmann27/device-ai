package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Occasion
import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Way
import at.heinz.deviceai.avatar.stagecraft.StageMoment.Place
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The catalog names Meshy's clips and nothing else: every occasion has a way, and nothing is counted as bought twice. */
class MeshyClipCatalogTest {
    private val pointing = listOf(Occasion.POINT_UP_LEFT, Occasion.POINT_UP_RIGHT, Occasion.POINT_DOWN_LEFT,
        Occasion.POINT_DOWN_RIGHT, Occasion.POINT_UP)

    @Test fun everyOccasionHasAWayToItsClip() {
        assertEquals(Occasion.entries.toSet(), MeshyClipCatalog.WAYS.keys)
        for ((occasion, ways) in MeshyClipCatalog.WAYS) assertTrue(occasion.name, ways.isNotEmpty())
    }

    @Test fun theOccasionsAreWhatTheOrderAsksFor() {
        assertEquals(10, Occasion.entries.size)
        assertEquals(pointing, Occasion.entries.filter { it.pointing })
        assertEquals(listOf(Occasion.STAND, Occasion.LISTEN, Occasion.EXPLAIN), Occasion.entries.filter { it.loops })
        assertEquals(listOf(Occasion.STAND, Occasion.EXPLAIN) + pointing, Occasion.entries.filter { it.required })
        assertEquals(Occasion.entries.size, Occasion.entries.map { it.label }.toSet().size)
        for (occasion in Occasion.entries) assertTrue(occasion.name, occasion.label.isNotBlank() && occasion.label.length <= 48)
    }

    @Test fun libraryPresetsAreListedOnceAndOnlyTheListedOnesAreUsed() {
        val ids = MeshyClipCatalog.LIBRARY.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(MeshyClipCatalog.LIBRARY.size, MeshyClipCatalog.LIBRARY.map { it.key }.toSet().size)
        for (action in MeshyClipCatalog.LIBRARY) {
            assertTrue(action.toString(), action.id >= 0)
            assertTrue(action.toString(), action.name.isNotBlank() && action.name == action.name.trim())
            assertTrue(action.toString(), Regex("[A-Za-z0-9_]{1,64}").matches(action.key))
        }
        val used = MeshyClipCatalog.WAYS.values.flatten().filterIsInstance<Way.Library>().map { it.action }
        assertEquals(used.size, used.toSet().size)
        assertEquals(MeshyClipCatalog.LIBRARY.toSet(), used.toSet())
    }

    @Test fun standingListeningAndExplainingArePresetsPointingAndTransitionsAreOrdersToGenerate() {
        fun ids(occasion: Occasion) = MeshyClipCatalog.WAYS.getValue(occasion).map { (it as Way.Library).action.id }
        assertEquals(listOf(0, 11, 243, 336), ids(Occasion.STAND))
        assertEquals(listOf(47), ids(Occasion.LISTEN))
        assertEquals(listOf(313, 314, 310, 56), ids(Occasion.EXPLAIN))
        for (occasion in pointing + Occasion.ENTER + Occasion.LEAVE) {
            val ways = MeshyClipCatalog.WAYS.getValue(occasion)
            assertEquals(occasion.name, 1, ways.size)
            assertTrue(occasion.name, ways.single() is Way.Generate)
        }
    }

    @Test fun everyOrderToGenerateFitsMeshysPromptField() {
        val prompts = MeshyClipCatalog.WAYS.values.flatten().filterIsInstance<Way.Generate>().map { it.motion }
        assertEquals(7, prompts.size)
        assertEquals(prompts.size, prompts.toSet().size)
        assertEquals(400, MeshyClipCatalog.MAX_MOTION_PROMPT)
        for (prompt in prompts) {
            assertTrue(prompt, prompt.length in 20..MeshyClipCatalog.MAX_MOTION_PROMPT)
            assertTrue(prompt, prompt.all { it in ' '..'~' })
            assertEquals(prompt, prompt.trim())
        }
    }

    @Test fun everyOrderedLengthIsOneMeshyCanMake() {
        // Text to Motion: 2 to 10 seconds in steps of half a second; anything else is refused there.
        assertEquals(2.0, MeshyClipCatalog.MIN_MOTION_SECONDS, 0.0)
        assertEquals(10.0, MeshyClipCatalog.MAX_MOTION_SECONDS, 0.0)
        assertEquals(0.5, MeshyClipCatalog.MOTION_STEP_SECONDS, 0.0)
        val orders = MeshyClipCatalog.WAYS.values.flatten().filterIsInstance<Way.Generate>()
        for (order in orders) {
            assertTrue(order.motion, order.seconds >= MeshyClipCatalog.MIN_MOTION_SECONDS && order.seconds <= MeshyClipCatalog.MAX_MOTION_SECONDS)
            val steps = order.seconds / MeshyClipCatalog.MOTION_STEP_SECONDS
            assertEquals(order.motion, Math.rint(steps), steps, 0.0)
            assertTrue(order.motion, order.seconds <= FigureShelf.MAX_CLIP_SECONDS)
        }
        for (occasion in pointing)
            assertEquals(MeshyClipCatalog.POINTING_SECONDS, (MeshyClipCatalog.WAYS.getValue(occasion).single() as Way.Generate).seconds, 0.0)
        for (occasion in listOf(Occasion.ENTER, Occasion.LEAVE))
            assertEquals(MeshyClipCatalog.TRANSITION_SECONDS, (MeshyClipCatalog.WAYS.getValue(occasion).single() as Way.Generate).seconds, 0.0)
    }

    @Test fun aDirectionOnTheScreenIsTheFiguresOtherSide() {
        // The figure faces the owner: what the owner sees on the left is the figure's right arm.
        fun prompt(occasion: Occasion) = (MeshyClipCatalog.WAYS.getValue(occasion).single() as Way.Generate).motion
        for (occasion in listOf(Occasion.POINT_UP_LEFT, Occasion.POINT_DOWN_LEFT)) {
            assertTrue(occasion.name, prompt(occasion).contains("right"))
            assertFalse(occasion.name, prompt(occasion).contains("left"))
        }
        for (occasion in listOf(Occasion.POINT_UP_RIGHT, Occasion.POINT_DOWN_RIGHT)) {
            assertTrue(occasion.name, prompt(occasion).contains("left"))
            assertFalse(occasion.name, prompt(occasion).contains("right"))
        }
        for (occasion in listOf(Occasion.POINT_UP_LEFT, Occasion.POINT_UP_RIGHT, Occasion.POINT_UP))
            assertTrue(occasion.name, prompt(occasion).contains(" up"))
        for (occasion in listOf(Occasion.POINT_DOWN_LEFT, Occasion.POINT_DOWN_RIGHT))
            assertTrue(occasion.name, prompt(occasion).contains(" down"))
        for (occasion in pointing) assertTrue(occasion.name, prompt(occasion).contains("facing the viewer"))
    }

    @Test fun pointsWhereThePlaceStandsOnTheWideStage() {
        assertEquals(Occasion.POINT_UP_LEFT, MeshyClipCatalog.pointing(Place.D1, narrow = false))
        assertEquals(Occasion.POINT_UP_RIGHT, MeshyClipCatalog.pointing(Place.D2, narrow = false))
        assertEquals(Occasion.POINT_DOWN_LEFT, MeshyClipCatalog.pointing(Place.D3, narrow = false))
        assertEquals(Occasion.POINT_DOWN_RIGHT, MeshyClipCatalog.pointing(Place.D4, narrow = false))
        assertEquals(Occasion.POINT_UP, MeshyClipCatalog.pointing(Place.BIG, narrow = false))
        assertEquals(Occasion.POINT_UP, MeshyClipCatalog.pointing(Place.SCENE, narrow = false))
    }

    @Test fun onTheNarrowStageAllFourDisplaysStandBelow() {
        assertEquals(Occasion.POINT_DOWN_LEFT, MeshyClipCatalog.pointing(Place.D1, narrow = true))
        assertEquals(Occasion.POINT_DOWN_RIGHT, MeshyClipCatalog.pointing(Place.D2, narrow = true))
        assertEquals(Occasion.POINT_DOWN_LEFT, MeshyClipCatalog.pointing(Place.D3, narrow = true))
        assertEquals(Occasion.POINT_DOWN_RIGHT, MeshyClipCatalog.pointing(Place.D4, narrow = true))
        assertEquals(Occasion.POINT_UP, MeshyClipCatalog.pointing(Place.BIG, narrow = true))
        assertEquals(Occasion.POINT_UP, MeshyClipCatalog.pointing(Place.SCENE, narrow = true))
        for (place in Place.entries) for (narrow in listOf(false, true))
            assertTrue(MeshyClipCatalog.pointing(place, narrow).pointing)
    }

    @Test fun everyFallbackEndsAtStandingOrAtNothing() {
        for (occasion in Occasion.entries) {
            val chain = generateSequence(occasion) { it.fallback }.take(Occasion.entries.size + 1).toList()
            assertEquals(occasion.name, chain.size, chain.toSet().size)
            assertTrue(occasion.name, chain.size <= 3)
            assertNull(occasion.name, chain.last().fallback)
            when (occasion) {
                Occasion.ENTER, Occasion.LEAVE -> assertEquals(listOf(occasion), chain)
                else -> assertEquals(occasion.name, Occasion.STAND, chain.last())
            }
            // A looping occasion never falls back to a gesture that ends.
            if (occasion.loops) assertTrue(occasion.name, chain.all { it.loops })
        }
        for (occasion in pointing) assertEquals(Occasion.EXPLAIN, occasion.fallback)
    }

    @Test fun theBoughtFigureHasASkeletonAndNoMouthShapes() {
        val figure = MeshyClipCatalog.FIGURE
        assertEquals("continuum-figur-v1-rigged_character.glb", figure.file)
        assertEquals(4_891_972L, figure.bytes)
        assertTrue(Regex("[0-9a-f]{64}").matches(figure.sha256))
        assertEquals(77, figure.joints)
        assertEquals(31_672, figure.triangles)
        assertEquals(0, figure.morphTargets)
        assertEquals(1.75, figure.heightMeters, 0.0)
        assertEquals("2026-12-21T06:22:56.135Z", Instant.ofEpochMilli(figure.rigExpiresAtEpochMillis).toString())
    }

    @Test fun theTwoBoughtClipsServeNoOccasionOfTheStage() {
        assertEquals(listOf("Armature|walking_man|baselayer", "Armature|running|baselayer"), MeshyClipCatalog.BOUGHT.map { it.clip })
        for (clip in MeshyClipCatalog.BOUGHT) {
            assertNull(clip.file, clip.occasion)
            assertTrue(clip.file, Regex("[0-9a-f]{64}").matches(clip.sha256))
            assertTrue(clip.file, clip.bytes in 1..FigureShelf.MAX_FILE_BYTES)
            assertTrue(clip.file, clip.seconds > 0.0 && clip.seconds <= FigureShelf.MAX_CLIP_SECONDS)
            assertTrue(clip.file, clip.clip.length <= FigureShelf.MAX_CLIP_NAME)
        }
        val files = MeshyClipCatalog.BOUGHT.map { it.file } + MeshyClipCatalog.FIGURE.file
        val hashes = MeshyClipCatalog.BOUGHT.map { it.sha256 } + MeshyClipCatalog.FIGURE.sha256
        assertEquals(3, files.toSet().size)
        assertEquals(3, hashes.toSet().size)
        assertTrue(MeshyShoppingList.covered().isEmpty())
    }

    @Test fun whatIsBoughtTodayIsAcceptedByTheManifestButCannotBeShown() {
        // The figure alone, as it lies in the backup: the manifest rules take it, and the body still stays away,
        // because there is no clip to stand with.
        val figure = MeshyClipCatalog.FIGURE
        val reading = FigureShelf.parse(StagecraftFixtures.manifest(emptyList(),
            figure = StagecraftFixtures.figureJson(figure.file, figure.bytes, figure.sha256, "meshy-rigging")))
        assertTrue(reading.problems.toString(), reading.ok)
        assertEquals(figure.file, reading.shelf.figure?.file)
        assertFalse(reading.shelf.presentable)
    }
}
