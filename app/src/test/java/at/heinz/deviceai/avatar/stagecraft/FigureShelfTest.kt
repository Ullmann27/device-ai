package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Occasion
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.FIGURE_BYTES
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.FIGURE_FILE
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.HASH_A
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.HASH_B
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.clipJson
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.figureJson
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.manifest
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.shelf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The manifest of the installed figure: read strictly, all or nothing, and only Meshy's own results count. */
class FigureShelfTest {
    private fun refused(manifest: String?): List<String> {
        val reading = FigureShelf.parse(manifest)
        assertFalse(reading.ok)
        assertSame(FigureShelf.EMPTY, reading.shelf)
        assertTrue(reading.problems.toString(), reading.problems.isNotEmpty())
        return reading.problems
    }

    private fun refusedClip(change: (JSONObject) -> Unit): List<String> {
        val clip = clipJson(Occasion.STAND)
        change(clip)
        return refused(manifest(listOf(clip)))
    }

    @Test fun readsAFigureWithItsClips() {
        val reading = FigureShelf.parse(manifest(listOf(
            clipJson(Occasion.STAND, seconds = 4.25),
            clipJson(Occasion.POINT_UP, seconds = 2.5, file = "zeigen-oben.glb", bytes = 5_000_000, sha256 = HASH_B))))
        assertTrue(reading.problems.toString(), reading.ok)
        val shelf = reading.shelf
        assertEquals(FigureShelf.Figure(FIGURE_FILE, FIGURE_BYTES, HASH_A, FigureShelf.Origin.RIGGING), shelf.figure)
        assertTrue(shelf.presentable)
        assertEquals(setOf(Occasion.STAND, Occasion.POINT_UP), shelf.occasions)
        assertEquals(FigureShelf.Clip(Occasion.STAND, FIGURE_FILE, "clip-STAND", 4.25, true, FIGURE_BYTES, HASH_A,
            FigureShelf.Origin.LIBRARY, Occasion.STAND.ordinal), shelf.clip(Occasion.STAND))
        assertEquals(FigureShelf.Clip(Occasion.POINT_UP, "zeigen-oben.glb", "clip-POINT_UP", 2.5, false, 5_000_000, HASH_B,
            FigureShelf.Origin.TEXT_TO_MOTION, null), shelf.clip(Occasion.POINT_UP))
        assertNull(shelf.clip(Occasion.EXPLAIN))
    }

    @Test fun acceptsEveryOccasionAtOnce() {
        val shelf = StagecraftFixtures.FULL_SHELF
        assertEquals(Occasion.entries.toSet(), shelf.occasions)
        for (occasion in Occasion.entries) assertEquals(occasion, shelf.resolve(occasion)?.occasion)
    }

    @Test fun resolvesAMissingClipThroughTheSimplerOccasions() {
        val standing = shelf(Occasion.STAND)
        for (occasion in Occasion.entries.filter { it != Occasion.ENTER && it != Occasion.LEAVE })
            assertEquals(occasion.name, Occasion.STAND, standing.resolve(occasion)?.occasion)
        // A transition has no stand-in: without its clip the page fades.
        assertNull(standing.resolve(Occasion.ENTER))
        assertNull(standing.resolve(Occasion.LEAVE))
        val explaining = shelf(Occasion.STAND, Occasion.EXPLAIN)
        assertEquals(Occasion.EXPLAIN, explaining.resolve(Occasion.POINT_UP_LEFT)?.occasion)
        assertEquals(Occasion.STAND, explaining.resolve(Occasion.LISTEN)?.occasion)
        assertNull(shelf(Occasion.EXPLAIN).resolve(Occasion.LISTEN))
    }

    @Test fun theEmptyShelfShowsNothing() {
        assertFalse(FigureShelf.EMPTY.presentable)
        assertNull(FigureShelf.EMPTY.figure)
        assertTrue(FigureShelf.EMPTY.occasions.isEmpty())
        for (occasion in Occasion.entries) assertNull(FigureShelf.EMPTY.resolve(occasion))
    }

    @Test fun aFigureWithoutAnyClipIsReadButNotPresentable() {
        val reading = FigureShelf.parse(manifest(emptyList()))
        assertTrue(reading.ok)
        assertEquals(FIGURE_FILE, reading.shelf.figure?.file)
        assertFalse(reading.shelf.presentable)
    }

    @Test fun refusesWhatIsNoManifest() {
        assertEquals(listOf("no manifest"), refused(null))
        for (text in listOf("", " ", "null", "[]", "42", "\"text\"", "{", "{\"schema\":", "<html>", "\u0000")) {
            val problems = refused(text)
            assertEquals(text, 1, problems.size)
        }
        refused(manifest(emptyList(), schema = "continuum.avatar.figure.v2"))
        refused(manifest(emptyList(), schema = 1))
        refused(manifest(emptyList(), schema = JSONObject.NULL))
    }

    @Test fun refusesOversizedAndDeeplyNestedTextBeforeParsingIt() {
        val big = manifest(emptyList()).dropLast(1) + ",\"pad\":\"" + "x".repeat(FigureShelf.MAX_MANIFEST_CHARS) + "\"}"
        assertEquals(listOf("manifest larger than 32768 characters"), refused(big))
        refused("x".repeat(5_000_000))
        for (deep in listOf("[".repeat(20_000), "{\"a\":".repeat(6_000), "{\"schema\":" + "[".repeat(5) + "]".repeat(5) + "}",
            "{\"schema\":\"" + FigureShelf.SCHEMA + "\",\"figure\":{\"a\":{\"b\":{\"c\":{}}}}}"))
            assertEquals(listOf("manifest is nested deeper than 4 levels"), refused(deep))
        // Four levels are still handed to the parser, which then finds no figure in them.
        assertEquals(listOf("schema is not " + FigureShelf.SCHEMA), refused("{\"a\":{\"b\":{\"c\":{}}}}"))
        // Brackets inside of texts are no nesting.
        val harmless = JSONObject(manifest(listOf(clipJson(Occasion.STAND)))).put("note", "[[[[[[{{{{ \\\" ]]").toString()
        assertTrue(FigureShelf.parse(harmless).ok)
    }

    @Test fun aManifestOfExactlyTheLargestSizeIsRead() {
        val base = manifest(listOf(clipJson(Occasion.STAND)))
        val padded = base + " ".repeat(FigureShelf.MAX_MANIFEST_CHARS - base.length)
        assertEquals(FigureShelf.MAX_MANIFEST_CHARS, padded.length)
        assertTrue(FigureShelf.parse(padded).ok)
        assertFalse(FigureShelf.parse("$padded ").ok)
    }

    @Test fun refusesAMissingOrMistypedFigure() {
        refused(manifest(emptyList(), figure = JSONObject.NULL))
        refused(manifest(emptyList(), figure = "probe-figur.glb"))
        refused(JSONObject().put("schema", FigureShelf.SCHEMA).put("clips", org.json.JSONArray()).toString())
        refused(JSONObject().put("schema", FigureShelf.SCHEMA).put("figure", figureJson()).toString())
        refused(JSONObject().put("schema", FigureShelf.SCHEMA).put("figure", figureJson()).put("clips", "none").toString())
    }

    @Test fun refusesFileNamesThatLeaveTheFolderOrAreNoGlb() {
        val names = listOf("../figur.glb", "a/figur.glb", "a\\figur.glb", "/figur.glb", "C:figur.glb", "figur.gltf", "figur.glb.exe",
            "figur", ".glb", ".versteckt.glb", "figur..glb", "figür.glb", "figur .glb", " figur.glb", "figur.glb\n", "figur.GLB",
            "", "f".repeat(92) + ".glb", "%2e%2e%2ffigur.glb", "figur.glb\u0000.png")
        for (name in names) {
            refused(manifest(emptyList(), figure = figureJson(file = name)))
            refusedClip { it.put("file", name) }
        }
        assertTrue(FigureShelf.parse(manifest(emptyList(), figure = figureJson(file = "f".repeat(91) + ".glb"))).ok)
        assertTrue(FigureShelf.parse(manifest(emptyList(), figure = figureJson(file = "Continuum_Figur-v1.rigged.glb"))).ok)
    }

    @Test fun refusesSizesAndHashesThatAreNone() {
        for (bytes in listOf<Any>(0, -1, FigureShelf.MAX_FILE_BYTES + 1, Long.MAX_VALUE, 1.5, "4000000", true, JSONObject.NULL)) {
            refused(manifest(emptyList(), figure = figureJson(bytes = bytes)))
            refusedClip { it.put("bytes", bytes) }
        }
        assertTrue(FigureShelf.parse(manifest(emptyList(), figure = figureJson(bytes = 1))).ok)
        assertTrue(FigureShelf.parse(manifest(emptyList(), figure = figureJson(bytes = FigureShelf.MAX_FILE_BYTES))).ok)
        for (hash in listOf<Any>("", "a".repeat(63), "a".repeat(65), "A".repeat(64), "g".repeat(64), " " + "a".repeat(63), 7, JSONObject.NULL)) {
            refused(manifest(emptyList(), figure = figureJson(sha256 = hash)))
            refusedClip { it.put("sha256", hash) }
        }
    }

    @Test fun onlyMeshysOwnResultsAreAnOrigin() {
        assertEquals(listOf("meshy-rigging", "meshy-library", "meshy-text-to-motion", "meshy-video-to-motion"),
            FigureShelf.Origin.entries.map { it.token })
        for (origin in listOf<Any>("blender", "makehuman", "mixamo", "selbst", "handmade", "", "Meshy-Library", "meshy", "meshy-library ",
            1, JSONObject.NULL)) {
            val problems = refused(manifest(emptyList(), figure = figureJson(origin = origin)))
            assertTrue(problems.single().startsWith("figure: origin must be one of meshy-rigging"))
            refusedClip { it.put("origin", origin).remove("actionId") }
        }
    }

    @Test fun refusesUnknownAndRepeatedOccasions() {
        assertTrue(refusedClip { it.put("occasion", "DANCE") }.single().contains("unknown occasion \"DANCE\""))
        refusedClip { it.put("occasion", "stand") }
        refusedClip { it.put("occasion", 0) }
        refusedClip { it.remove("occasion") }
        val twice = refused(manifest(listOf(clipJson(Occasion.STAND), clipJson(Occasion.EXPLAIN), clipJson(Occasion.STAND))))
        assertEquals(listOf("clip 2: occasion STAND twice"), twice)
        val tooMany = (Occasion.entries + Occasion.STAND).map { clipJson(it) }
        assertEquals(listOf("more clips than occasions"), refused(manifest(tooMany)))
        refused(manifest(emptyList()).replace("\"clips\":[]", "\"clips\":[7,\"STAND\",null]"))
    }

    @Test fun refusesClipNamesAndLengthsOutsideTheirBounds() {
        for (name in listOf<Any>("", " Idle", "Idle ", "Idle\nIdle", "Idle\u0000", "x".repeat(FigureShelf.MAX_CLIP_NAME + 1), 5, JSONObject.NULL))
            refusedClip { it.put("clip", name) }
        assertEquals("Armature|walking_man|baselayer",
            FigureShelf.parse(manifest(listOf(clipJson(Occasion.STAND).put("clip", "Armature|walking_man|baselayer")))).shelf
                .clip(Occasion.STAND)?.clip)
        assertTrue(FigureShelf.parse(manifest(listOf(clipJson(Occasion.STAND).put("clip", "x".repeat(FigureShelf.MAX_CLIP_NAME))))).ok)
        for (seconds in listOf<Any>(0, 0.0, -1.5, 120.001, 1.0e300, "3.0", true, JSONObject.NULL))
            refusedClip { it.put("seconds", seconds) }
        refused(manifest(listOf(clipJson(Occasion.STAND))).replace("\"seconds\":3", "\"seconds\":1e999"))
        refused(manifest(listOf(clipJson(Occasion.STAND))).replace("\"seconds\":3", "\"seconds\":NaN"))
        assertTrue(FigureShelf.parse(manifest(listOf(clipJson(Occasion.STAND, seconds = FigureShelf.MAX_CLIP_SECONDS)))).ok)
        assertTrue(FigureShelf.parse(manifest(listOf(clipJson(Occasion.STAND, seconds = 0.001)))).ok)
        assertEquals(7.0, FigureShelf.parse(manifest(listOf(clipJson(Occasion.STAND).put("seconds", 7)))).shelf.clip(Occasion.STAND)!!.seconds, 0.0)
    }

    @Test fun aClipLoopsExactlyWhenItsOccasionDoes() {
        assertEquals(listOf("clip 0: STAND must loop"), refusedClip { it.put("loop", false) })
        assertEquals(listOf("clip 0: POINT_UP must not loop"),
            refused(manifest(listOf(clipJson(Occasion.POINT_UP).put("loop", true)))))
        refusedClip { it.put("loop", "true") }
        refusedClip { it.remove("loop") }
    }

    @Test fun onlyALibraryClipHasAnActionNumber() {
        assertEquals(listOf("clip 0: a library clip needs its actionId"), refusedClip { it.remove("actionId") })
        assertEquals(listOf("clip 0: a library clip needs its actionId"), refusedClip { it.put("actionId", JSONObject.NULL) })
        for (value in listOf<Any>(-1, 1.5, "0", true, 3_000_000_000L))
            assertEquals(value.toString(), listOf("clip 0: actionId must be a whole number from 0"), refusedClip { it.put("actionId", value) })
        assertEquals(listOf("clip 0: only a library clip has an actionId"),
            refused(manifest(listOf(clipJson(Occasion.POINT_UP).put("actionId", 12)))))
        assertEquals(0, FigureShelf.parse(manifest(listOf(clipJson(Occasion.STAND).put("actionId", 0)))).shelf.clip(Occasion.STAND)?.actionId)
    }

    @Test fun oneFileHasOneSizeAndOneHash() {
        val otherHash = refused(manifest(listOf(clipJson(Occasion.STAND, sha256 = HASH_B))))
        assertEquals(listOf("$FIGURE_FILE: two different sizes or hashes"), otherHash)
        refused(manifest(listOf(clipJson(Occasion.STAND, bytes = FIGURE_BYTES + 1))))
        refused(manifest(listOf(clipJson(Occasion.STAND, file = "a.glb", sha256 = HASH_A), clipJson(Occasion.EXPLAIN, file = "a.glb", sha256 = HASH_B))))
        assertTrue(FigureShelf.parse(manifest(listOf(clipJson(Occasion.STAND, file = "a.glb", sha256 = HASH_B),
            clipJson(Occasion.EXPLAIN, file = "a.glb", sha256 = HASH_B)))).ok)
    }

    @Test fun oneBadClipEmptiesTheWholeShelf() {
        val reading = FigureShelf.parse(manifest(listOf(clipJson(Occasion.STAND), clipJson(Occasion.EXPLAIN).put("origin", "blender"))))
        assertSame(FigureShelf.EMPTY, reading.shelf)
        assertFalse(reading.shelf.presentable)
        assertEquals(1, reading.problems.size)
        assertTrue(reading.problems.single().startsWith("clip 1: origin must be one of"))
    }

    @Test fun theListOfProblemsAndEveryMessageStayShort() {
        val hostile = "<script>alert(1)</script>\n".repeat(8)
        val bad = (0 until 10).map {
            JSONObject().put("occasion", hostile).put("file", hostile).put("clip", hostile).put("seconds", hostile)
                .put("loop", hostile).put("bytes", hostile).put("sha256", hostile).put("origin", hostile).put("actionId", hostile)
        }
        val text = manifest(bad, figure = figureJson(file = hostile, sha256 = hostile, origin = hostile))
        assertTrue(text.length <= FigureShelf.MAX_MANIFEST_CHARS)
        val problems = refused(text)
        // Three of the figure, nine of the first clip; the other nine clips add nothing to the list.
        assertEquals(12, problems.size)
        for (problem in problems) {
            assertTrue(problem, problem.length <= 160)
            assertFalse(problem, problem.any { it.isISOControl() })
        }
        // The foreign text is quoted in one message only, and only its first 40 characters.
        assertEquals(1, problems.sumOf { Regex("alert\\(1\\)").findAll(it).count() })
        assertEquals("clip 0: unknown occasion \"<script>alert(1)</script><script>alert(…\"", problems[3])
    }

    @Test fun whatTheParserDoesNotKnowIsIgnoredNotTrusted() {
        val extra = JSONObject(manifest(listOf(clipJson(Occasion.STAND)))).put("presentable", true).put("extra", JSONObject().put("a", 1))
        val reading = FigureShelf.parse(extra.toString())
        assertTrue(reading.ok)
        assertEquals(setOf(Occasion.STAND), reading.shelf.occasions)
    }
}
