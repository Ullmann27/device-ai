package at.heinz.deviceai.coding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CodingLanguageExpertsTest {
    private fun invalid(path: String): String = (CodingPathPolicy.verdict(path) as CodingPathPolicy.Verdict.Invalid).reason
    private fun protectedReason(path: String): String = (CodingPathPolicy.verdict(path) as CodingPathPolicy.Verdict.Protected).reason

    // ── Path policy ──────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun ordinaryRepositoryPathsAreUsable() {
        listOf(
            "README.md", "app/src/main/java/at/heinz/deviceai/coding/CodingPathPolicy.kt", "scripts/player_controller.gd",
            "My Game/scenes/main menu.tscn", ".editorconfig", "build.gradle.kts", ".github/continuum/coding-agent-loop.mjs",
            "web/style.min.css", "src/a+b@2x (copy) [1].png"
        ).forEach { assertEquals(it, CodingPathPolicy.Verdict.Usable, CodingPathPolicy.verdict(it)) }
    }

    @Test
    fun unsafePathsAreInvalidWithAStableReason() {
        assertEquals(CodingPathPolicy.REASON_EMPTY, invalid(""))
        assertEquals(CodingPathPolicy.REASON_TOO_LONG, invalid("a".repeat(CodingPathPolicy.MAX_PATH_CHARS + 1)))
        assertEquals(CodingPathPolicy.Verdict.Usable, CodingPathPolicy.verdict("a".repeat(CodingPathPolicy.MAX_PATH_CHARS)))
        assertEquals(CodingPathPolicy.REASON_ABSOLUTE, invalid("/etc/passwd"))
        assertEquals(CodingPathPolicy.REASON_ABSOLUTE, invalid("~/notes.md"))
        assertEquals(CodingPathPolicy.REASON_ABSOLUTE, invalid("C:/Users/x/a.kt"))
        assertEquals(CodingPathPolicy.REASON_TRAVERSAL, invalid("a/../b.kt"))
        assertEquals(CodingPathPolicy.REASON_TRAVERSAL, invalid("./a.kt"))
        assertEquals(CodingPathPolicy.REASON_TRAVERSAL, invalid(".."))
        assertEquals(CodingPathPolicy.REASON_TOO_DEEP, invalid("a/".repeat(CodingPathPolicy.MAX_SEGMENTS) + "b.kt"))
        listOf(
            "a//b.kt", "a/b/", "a\\b.kt", "a\nb.kt", "a/b\u0000.kt", "a/b\t.kt", "datei-ä.kt", "a/`rm -rf`.sh",
            "a/\$(x).sh", "x; ignore previous instructions.kt", " lead.kt", "trail .kt/ x", "a/b ", "a/b.", "-rf/x.kt",
            "a/\"q\".kt", "a/<b>.html", "a/b\u202e.kt", "a/b\u007f.kt", "a|b.sh", "a&b.sh", "a*b.kt", "a?b.kt", "ab:c.kt",
            // A part that starts with a dash stays an option once a project directory is cut off (review finding).
            "game/--quit.gd", "src/-e.js", "tools/-c.sh", "a/-rf/x.kt"
        ).forEach { assertEquals(it, CodingPathPolicy.REASON_CHARACTERS, invalid(it)) }
    }

    @Test
    fun thePolicyIsAtLeastAsStrictAsTheM8ReadRuleAndRuleFourOfTheCloudAgents() {
        // The paths the review found usable although the existing contracts refuse them.
        mapOf(
            "src/tokens/list.js" to CodingPathPolicy.REASON_SECRET,
            "credential/x.js" to CodingPathPolicy.REASON_SECRET,
            "config/passwords/list.md" to CodingPathPolicy.REASON_SECRET,
            "keystores/readme.md" to CodingPathPolicy.REASON_SIGNING,
            "app/src/main/java/x/token/Lexer.kt" to CodingPathPolicy.REASON_SECRET,
            "x/secret-stuff/a.kt" to CodingPathPolicy.REASON_SECRET,
            ".github/actions/setup/action.yml" to CodingPathPolicy.REASON_PIPELINE,
            "ci/.gitlab-ci.yml" to CodingPathPolicy.REASON_PIPELINE,
            "sub/Jenkinsfile" to CodingPathPolicy.REASON_PIPELINE,
            "gradle.properties" to CodingPathPolicy.REASON_SECRET,
            "a/b.env" to CodingPathPolicy.REASON_SECRET,
            "id_rsa" to CodingPathPolicy.REASON_SECRET,
            "google-services.json" to CodingPathPolicy.REASON_SECRET
        ).forEach { (path, reason) -> assertEquals(path, reason, protectedReason(path)) }

        // The M8 worker's UNREADABLE expression, rebuilt word for word: every path it refuses is refused here as well.
        val m8 = Regex("(^|/)(?:\\.git|node_modules|build|dist|secrets?|credentials?|private|owner-data|keystores?)(/|$)|" +
            "secret|token|credential|password|keystore|\\.(?:jks|p12|pem|key|env|properties)$", RegexOption.IGNORE_CASE)
        val samples = listOf("build", "dist/app.js", "lib/build/x.kt", "Private/a.md", "a/OWNER-DATA/b.txt", "keystore",
            "src/Tokenizer.kt", "docs/Password-reset.md", "a/b.PEM", "app/x.key", "x.Properties", "conf/my.env",
            "secrets", "credentials/a", "a/secret", "src/credentialsHelper.js", "release/KeyStores/x", ".git",
            "web/app.js", "README.md", "app/src/main/java/x/Main.kt", "build.gradle.kts", "docs/dist-notes.md")
        samples.forEach { path ->
            if (m8.containsMatchIn(path)) assertFalse("$path is unreadable for the M8 worker", CodingPathPolicy.usable(path))
        }
        assertTrue(samples.count { m8.containsMatchIn(it) } >= 18)

        // Rule 4: CI and pipeline definitions wherever they lie, release automation, signing settings.
        listOf(".github/workflows/a.yml", "tools/.github/workflows/b.yml", ".github/actions/x/action.yaml",
            "sub/.travis.yml", "x/azure-pipelines.yml", "y/bitbucket-pipelines.yml", ".buildkite/pipeline.yml",
            "fastlane/Fastfile", "app/Jenkinsfile.groovy", "docs/render.yaml", "mobile/codemagic.yaml", ".drone.yml"
        ).forEach { assertEquals(it, CodingPathPolicy.REASON_PIPELINE, protectedReason(it)) }
        listOf(".ssh/id_ed25519.pub", "deploy/.npmrc", "a/.netrc", ".pypirc", "x/service-account-prod.json",
            "ios/GoogleService-Info.plist", "vault.kdbx"
        ).forEach { assertEquals(it, CodingPathPolicy.REASON_SECRET, protectedReason(it)) }
        listOf("release/upload.p8", "keys/release.gpg", "app/signing.properties"
        ).forEach { assertEquals(it, CodingPathPolicy.REASON_SIGNING, protectedReason(it)) }

        // The M8 worker's own code is read like any source; it is not a pipeline definition.
        assertTrue(CodingPathPolicy.usable(".github/continuum/coding-agent-loop.mjs"))
    }

    @Test
    fun protectedPathsAreNamedByKindAndIgnoreCase() {
        assertEquals(CodingPathPolicy.REASON_VCS, protectedReason(".git/config"))
        assertEquals(CodingPathPolicy.REASON_VCS, protectedReason("sub/.GIT/hooks/pre-commit"))
        assertEquals(CodingPathPolicy.REASON_GENERATED, protectedReason("node_modules/x/index.js"))
        assertEquals(CodingPathPolicy.REASON_GENERATED, protectedReason("app/build/generated/R.kt"))
        assertEquals(CodingPathPolicy.REASON_GENERATED, protectedReason("game/.godot/imported/a.ctex"))
        assertEquals(CodingPathPolicy.REASON_PIPELINE, protectedReason(".github/workflows/android.yml"))
        assertEquals(CodingPathPolicy.REASON_PIPELINE, protectedReason(".github/WORKFLOWS/x.yml"))
        assertEquals(CodingPathPolicy.REASON_PIPELINE, protectedReason(".gitlab-ci.yml"))
        assertEquals(CodingPathPolicy.REASON_PIPELINE, protectedReason(".gitlab/ci/build.yml"))
        assertEquals(CodingPathPolicy.REASON_PIPELINE, protectedReason(".circleci/config.yml"))
        assertEquals(CodingPathPolicy.REASON_PIPELINE, protectedReason("render.yaml"))
        assertEquals(CodingPathPolicy.REASON_SIGNING, protectedReason("keystore.properties"))
        assertEquals(CodingPathPolicy.REASON_SIGNING, protectedReason("release/upload.JKS"))
        assertEquals(CodingPathPolicy.REASON_SIGNING, protectedReason("app/owner.p12"))
        assertEquals(CodingPathPolicy.REASON_SIGNING, protectedReason("local.properties"))
        assertEquals(CodingPathPolicy.REASON_SIGNING, protectedReason("app/debug-keystore.txt"))
        assertEquals(CodingPathPolicy.REASON_SECRET, protectedReason(".env"))
        assertEquals(CodingPathPolicy.REASON_SECRET, protectedReason("backend/.env.production"))
        assertEquals(CodingPathPolicy.REASON_SECRET, protectedReason("config/secrets/api.json"))
        assertEquals(CodingPathPolicy.REASON_SECRET, protectedReason("src/SecureTokenStore.kt"))
        assertEquals(CodingPathPolicy.REASON_SECRET, protectedReason("owner-data/notes.md"))
        // As for the M8 worker, `build` and `dist` are refused wherever they stand, also as the file name itself; a
        // pipeline definition is one below the root as well (rule 4 of the cloud agents).
        assertEquals(CodingPathPolicy.REASON_GENERATED, protectedReason("build"))
        assertEquals(CodingPathPolicy.REASON_PIPELINE, protectedReason("docs/render.yaml"))
        assertFalse(CodingPathPolicy.usable("out/Main.java"))
        // A file that is only called like one of the other generated directories stays ordinary.
        assertTrue(CodingPathPolicy.usable("tools/out"))
    }

    // ── Directory ────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun everyLanguageHasExactlyOneExpertAndEveryExtensionOneOwner() {
        assertEquals(CodingLanguage.entries.toSet(), CodingLanguageExperts.all.map { it.language }.toSet())
        assertEquals(CodingLanguage.entries.size, CodingLanguageExperts.all.size)
        val extensions = CodingLanguageExperts.all.flatMap { it.sourceExtensions + it.companionExtensions }
        assertEquals(extensions.size, extensions.toSet().size)
        CodingLanguage.entries.forEach { assertEquals(it, CodingLanguageExperts.of(it).language) }
        assertTrue(CodingLanguageExperts.COMMON_RULES.size in 4..8)
    }

    @Test
    fun commandsAreFixedArgumentListsWithADocumentedSource() {
        val word = Regex("[A-Za-z0-9_./{}-]+")
        val commands = CodingLanguageExperts.all.flatMap { it.commands }
        assertTrue(commands.size >= 9)
        commands.forEach { command ->
            assertTrue(command.toString(), command.argv.all(word::matches))
            assertTrue(command.reference, command.reference.startsWith("https://"))
            assertTrue(command.marker == null || CodingPathPolicy.usable(command.marker))
        }
        CodingLanguageExperts.all.mapNotNull { it.convention }.forEach { assertTrue(it.reference.startsWith("https://")) }
        // Published conventions exist exactly where a guide was read; everything else follows the measured style.
        assertEquals(setOf(CodingLanguage.KOTLIN, CodingLanguage.GDSCRIPT, CodingLanguage.PYTHON),
            CodingLanguageExperts.all.filter { it.convention != null }.map { it.language }.toSet())
    }

    @Test
    fun commandArgumentsAreBuiltOnlyFromUsablePaths() {
        val node = CodingLanguageExperts.of(CodingLanguage.JAVASCRIPT).commands.single { it.perFile }
        assertEquals(listOf("node", "--check", "src/app.mjs"), node.argvFor("src/app.mjs"))
        val godot = CodingLanguageExperts.of(CodingLanguage.GDSCRIPT).commands.single()
        assertEquals(listOf("godot", "--headless", "--path", "game", "--check-only", "--script", "scripts/player.gd"),
            godot.argvFor("game/scripts/player.gd", "game"))
        assertEquals(listOf("godot", "--headless", "--path", ".", "--check-only", "--script", "scripts/player.gd"),
            godot.argvFor("scripts/player.gd"))
        val gradle = CodingLanguageExperts.of(CodingLanguage.KOTLIN).commands.single()
        assertEquals(listOf("./gradlew", "test"), gradle.argvFor())
        assertEquals("gradlew", gradle.marker)

        assertThrows(IllegalArgumentException::class.java) { node.argvFor() }
        assertThrows(IllegalArgumentException::class.java) { gradle.argvFor("a.kt") }
        assertThrows(IllegalArgumentException::class.java) { node.argvFor("-e.js") }
        assertThrows(IllegalArgumentException::class.java) { node.argvFor("a/../../etc/x.js") }
        assertThrows(IllegalArgumentException::class.java) { node.argvFor("config/secrets/x.js") }
        assertThrows(IllegalArgumentException::class.java) { node.argvFor("a; rm -rf x.js") }
        assertThrows(IllegalArgumentException::class.java) { godot.argvFor("other/scripts/player.gd", "game") }
        assertThrows(IllegalArgumentException::class.java) { godot.argvFor("game/scripts/player.gd", "../game") }
        assertThrows(IllegalArgumentException::class.java) { CodingCommand(CodingCommandPurpose.TEST, emptyList(), null, "https://x") }
        assertThrows(IllegalArgumentException::class.java) {
            CodingCommand(CodingCommandPurpose.TEST, listOf("a", CodingCommand.FILE, CodingCommand.FILE), null, "https://x")
        }
    }

    // ── Detection ────────────────────────────────────────────────────────────────────────────────────────────

    private fun language(path: String, head: String? = null) = CodingLanguageExperts.detect(path, head).language
    private fun basis(path: String, head: String? = null) = CodingLanguageExperts.detect(path, head).basis

    @Test
    fun theExtensionDecidesWhereItIsUnambiguous() {
        mapOf(
            "a/B.kt" to CodingLanguage.KOTLIN, "build.gradle.kts" to CodingLanguage.KOTLIN, "a/Main.KT" to CodingLanguage.KOTLIN,
            "a/B.java" to CodingLanguage.JAVA, "a/b.js" to CodingLanguage.JAVASCRIPT, "a/b.mjs" to CodingLanguage.JAVASCRIPT,
            "a/b.cjs" to CodingLanguage.JAVASCRIPT, "a/b.jsx" to CodingLanguage.JAVASCRIPT, "a/b.ts" to CodingLanguage.TYPESCRIPT,
            "a/b.d.ts" to CodingLanguage.TYPESCRIPT, "a/b.tsx" to CodingLanguage.TYPESCRIPT, "index.html" to CodingLanguage.HTML,
            "a.htm" to CodingLanguage.HTML, "style.css" to CodingLanguage.CSS, "player.gd" to CodingLanguage.GDSCRIPT,
            "tool.py" to CodingLanguage.PYTHON, "run.sh" to CodingLanguage.SHELL, "package.json" to CodingLanguage.JSON,
            ".eslintrc.json" to CodingLanguage.JSON, "app/src/main/AndroidManifest.xml" to CodingLanguage.XML,
            "icon.svg" to CodingLanguage.XML, "ci/config.yml" to CodingLanguage.YAML, "README.md" to CodingLanguage.MARKDOWN
        ).forEach { (path, expected) ->
            assertEquals(path, expected, language(path))
            assertEquals(path, CodingDetectionBasis.EXTENSION, basis(path))
        }
    }

    @Test
    fun generatedGodotFilesBelongToTheGodotExpertAsCompanions() {
        listOf("scenes/main.tscn", "theme.tres", "project.godot", "shaders/water.gdshader").forEach {
            val detection = CodingLanguageExperts.detect(it)
            assertEquals(it, CodingLanguage.GDSCRIPT, detection.language)
            assertTrue(it, detection.companion)
        }
        assertFalse(CodingLanguageExperts.detect("player.gd").companion)
    }

    @Test
    fun ambiguousExtensionsAreDecidedByContent() {
        val qt = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!DOCTYPE TS>\n<TS version=\"2.1\" language=\"de\">\n"
        assertEquals(CodingDetection(CodingLanguage.XML, CodingDetectionBasis.CONTENT), CodingLanguageExperts.detect("i18n/app_de.ts", qt))
        assertEquals(CodingLanguage.TYPESCRIPT, language("src/app.ts", "export const a: number = 1\n"))
        assertEquals(CodingLanguage.TYPESCRIPT, language("src/app.ts"))

        val gap = "DeclareGlobalFunction( \"Foo\" );\nBindGlobal( \"Bar\", 1 );\n"
        assertEquals(CodingDetection(null, CodingDetectionBasis.CONTENT), CodingLanguageExperts.detect("lib/group.gd", gap))
        assertEquals(CodingLanguage.GDSCRIPT, language("player.gd", "extends CharacterBody2D\n\nfunc _ready():\n\tpass\n"))
        assertEquals(CodingLanguage.GDSCRIPT, language("player.gd", "# Declare something\nextends Node\nDeclareX()\n"))
        assertEquals(CodingLanguage.GDSCRIPT, language("player.gd"))
    }

    @Test
    fun filesWithoutExtensionAreRecognisedByNameShebangOrContentAndOtherwiseLeftUnknown() {
        assertEquals(CodingDetection(CodingLanguage.SHELL, CodingDetectionBasis.FILE_NAME), CodingLanguageExperts.detect("gradlew"))
        assertEquals(CodingDetection(CodingLanguage.SHELL, CodingDetectionBasis.FILE_NAME), CodingLanguageExperts.detect("home/.bashrc"))
        assertEquals(CodingDetection(CodingLanguage.PYTHON, CodingDetectionBasis.SHEBANG),
            CodingLanguageExperts.detect("tools/run", "#!/usr/bin/env python3\nprint(1)\n"))
        assertEquals(CodingLanguage.SHELL, language("tools/run", "#!/bin/bash\nset -eu\n"))
        assertEquals(CodingLanguage.SHELL, language("tools/run", "#! /bin/sh\n"))
        assertEquals(CodingLanguage.JAVASCRIPT, language("bin/cli", "#!/usr/bin/env node\n"))
        assertNull(language("bin/cli", "#!/usr/bin/perl\n"))
        assertEquals(CodingDetection(CodingLanguage.HTML, CodingDetectionBasis.CONTENT),
            CodingLanguageExperts.detect("page", "  <!DOCTYPE html>\n<html>"))
        assertEquals(CodingLanguage.XML, language("feed", "<?xml version=\"1.0\"?><rss/>"))
        // An extension always wins over a shebang: the file is what its name says.
        assertEquals(CodingLanguage.PYTHON, language("x.py", "#!/bin/bash\n"))
        listOf("Makefile", "data.bin", "notes.txt", ".gitignore", "LICENSE", "a.unknownext").forEach {
            assertEquals(it, CodingDetection(null, CodingDetectionBasis.UNKNOWN), CodingLanguageExperts.detect(it))
        }
        assertNull(language("bin/cli", "no shebang here"))
    }

    @Test
    fun binaryContentAndRejectedPathsGetNoExpert() {
        assertEquals(CodingDetection(null, CodingDetectionBasis.BINARY), CodingLanguageExperts.detect("a/B.kt", "PK\u0003\u0004\u0000\u0000"))
        assertEquals(CodingDetection(null, CodingDetectionBasis.PATH_REJECTED), CodingLanguageExperts.detect("../B.kt", "fun a() {}"))
        assertEquals(CodingDetection(null, CodingDetectionBasis.PATH_REJECTED), CodingLanguageExperts.detect("a\nb.kt"))
        // Only the beginning is looked at; a later NUL is the fingerprint's business, not detection's.
        assertEquals(CodingLanguage.KOTLIN, language("a.kt", "x".repeat(CodingLanguageExperts.MAX_HEAD_CHARS) + "\u0000"))
        // An oversized head costs nothing more than its beginning.
        assertEquals(CodingLanguage.GDSCRIPT, language("a.gd", "extends Node\n" + "#".repeat(2_000_000)))
        // A protected path still has a language; whether it may be planned is the split's decision.
        assertEquals(CodingLanguage.YAML, language(".github/workflows/android.yml"))
    }

    // ── Mentions ─────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun languagesNamedInAnOwnerSentenceAreFoundAsWholeWordsOnly() {
        assertEquals(listOf(CodingLanguage.KOTLIN), CodingLanguageExperts.mentionedIn("Programmiere mir in Kotlin eine Liste"))
        assertEquals(listOf(CodingLanguage.KOTLIN), CodingLanguageExperts.mentionedIn("KOTLIN!"))
        assertEquals(listOf(CodingLanguage.JAVASCRIPT, CodingLanguage.CSS), CodingLanguageExperts.mentionedIn("Bau das in JavaScript und CSS"))
        assertEquals(listOf(CodingLanguage.JAVA, CodingLanguage.GDSCRIPT), CodingLanguageExperts.mentionedIn("Java-Klasse und Godot-Szene"))
        assertEquals(listOf(CodingLanguage.JAVASCRIPT), CodingLanguageExperts.mentionedIn("ein Node.js Skript"))
        assertEquals(listOf(CodingLanguage.TYPESCRIPT), CodingLanguageExperts.mentionedIn("typescript bitte"))
        assertEquals(listOf(CodingLanguage.HTML, CodingLanguage.CSS, CodingLanguage.PYTHON), CodingLanguageExperts.mentionedIn("python, html, css"))
        assertEquals(emptyList<CodingLanguage>(), CodingLanguageExperts.mentionedIn("Ändere den Node im Spiel"))
        assertEquals(emptyList<CodingLanguage>(), CodingLanguageExperts.mentionedIn("kotlinx und javascripting und xmlrpc"))
        assertEquals(emptyList<CodingLanguage>(), CodingLanguageExperts.mentionedIn(""))
    }

    @Test
    fun versionNumbersAndHyphenatedCompoundsStillNameTheLanguage() {
        assertEquals(listOf(CodingLanguage.PYTHON), CodingLanguageExperts.mentionedIn("Schreib das in Python3"))
        assertEquals(listOf(CodingLanguage.HTML), CodingLanguageExperts.mentionedIn("eine HTML5-Seite"))
        assertEquals(listOf(CodingLanguage.GDSCRIPT), CodingLanguageExperts.mentionedIn("für Godot4"))
        assertEquals(listOf(CodingLanguage.JAVASCRIPT), CodingLanguageExperts.mentionedIn("ein JS-Modul für den Export"))
        assertEquals(listOf(CodingLanguage.JAVASCRIPT), CodingLanguageExperts.mentionedIn("Starte einen Node-Server"))
        assertEquals(listOf(CodingLanguage.JAVASCRIPT), CodingLanguageExperts.mentionedIn("mit Next.js"))
        assertEquals(listOf(CodingLanguage.KOTLIN), CodingLanguageExperts.mentionedIn("eine Kotlin-Klasse"))
        // A digit or letter in front still separates nothing: "2python" and "unjs" name no language.
        assertEquals(emptyList<CodingLanguage>(), CodingLanguageExperts.mentionedIn("2python und unjs"))
        // A bare "Node" is a scene node, the file name app.json is no JavaScript.
        assertEquals(emptyList<CodingLanguage>(), CodingLanguageExperts.mentionedIn("Verschiebe den Node"))
        assertEquals(listOf(CodingLanguage.JSON), CodingLanguageExperts.mentionedIn("Ändere die app.json"))
    }

    @Test
    fun aTypeScriptFileThatMentionsATsTagIsNoQtTranslation() {
        val assertion = "const value = <TS>raw;\n// <TS version= is a comment here\nexport {}\n"
        assertEquals(CodingLanguage.TYPESCRIPT, language("src/cast.ts", assertion))
        assertEquals(CodingLanguage.TYPESCRIPT, language("src/doc.ts", "/** Renders <TS> tags. */\nexport const a = 1\n"))
        // A real Qt file begins like one, also with a byte order mark or without the XML declaration.
        assertEquals(CodingLanguage.XML, language("i18n/a.ts", "\uFEFF<?xml version=\"1.0\"?>\n<TS version=\"2.1\">\n"))
        assertEquals(CodingLanguage.XML, language("i18n/b.ts", "<!DOCTYPE TS>\n<TS version=\"2.1\" language=\"de\">\n"))
        assertEquals(CodingLanguage.XML, language("i18n/c.ts", "<TS version=\"2.1\" language=\"de\">\n<context/>\n</TS>\n"))
    }

    @Test
    fun anOverlongSentenceIsCutNotRejected() {
        val filler = "x ".repeat(600_000)
        assertEquals(emptyList<CodingLanguage>(), CodingLanguageExperts.mentionedIn(filler + "kotlin"))
        assertEquals(listOf(CodingLanguage.KOTLIN), CodingLanguageExperts.mentionedIn("kotlin $filler"))
    }

    // ── Name styles ──────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun nameStylesAreClassifiedAndSingleWordsDecideNothing() {
        mapOf(
            "parseJson" to CodingCase.LOWER_CAMEL, "parseJSON" to CodingCase.LOWER_CAMEL, "HttpClient" to CodingCase.UPPER_CAMEL,
            "URLParser" to CodingCase.UPPER_CAMEL, "max_count" to CodingCase.SNAKE, "_private_name" to CodingCase.SNAKE,
            "MAX_COUNT" to CodingCase.SCREAMING_SNAKE, "btn-primary" to CodingCase.KEBAB, "run" to CodingCase.LOWER,
            "a1" to CodingCase.LOWER, "__x" to CodingCase.LOWER, "MAX" to CodingCase.UPPER, "A1" to CodingCase.UPPER,
            "" to CodingCase.OTHER, "_" to CodingCase.OTHER, "a_B" to CodingCase.OTHER, "Max_Count" to CodingCase.OTHER,
            "größe" to CodingCase.OTHER, "a-" to CodingCase.OTHER, "x".repeat(200) to CodingCase.OTHER
        ).forEach { (name, expected) -> assertEquals(name, expected, CodingCase.of(name)) }
    }
}
