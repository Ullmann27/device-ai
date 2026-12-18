package at.heinz.deviceai.codingagents

import at.heinz.deviceai.ContinuumWorkerChatRouter
import at.heinz.deviceai.cognitive.OwnerAppLookupIntent

/** What a cloud coding agent can be asked to do. [label] is the owner-facing name. */
enum class CodingAgentTaskKind(val label: String) {
    CODE("Coding-Auftrag"),
    SECURITY("Sicherheitsprüfung")
}

/** Which repository an order is for. Only [Named] and [OnlyAllowed] can ever lead to a run. */
sealed interface CodingAgentRepoChoice {
    /** The owner named exactly one repository of his allow-list. */
    data class Named(val repository: String) : CodingAgentRepoChoice
    /** None named and exactly one is allowed: proposed, and the confirmation says so. */
    data class OnlyAllowed(val repository: String) : CodingAgentRepoChoice
    /** None named (or several) and more than one is allowed: ask, never guess. */
    data class Ask(val candidates: List<String>) : CodingAgentRepoChoice
    /** A repository was named that is not on the allow-list; [said] is the owner's wording. */
    data class Unknown(val said: String) : CodingAgentRepoChoice
    /** The allow-list is empty. */
    object NoneAllowed : CodingAgentRepoChoice
}

sealed interface CodingAgentCommand {
    /** [task] is the owner's own wording after the address; nothing is added or rephrased. */
    data class Order(val kind: CodingAgentTaskKind, val repository: CodingAgentRepoChoice, val task: String) : CodingAgentCommand
    /** „Öffne die Coding-Agenten“, „Coding-Agenten einrichten“. */
    object Panel : CodingAgentCommand
    /** „Stopp den Coding-Agenten“. */
    object Stop : CodingAgentCommand
    /** „Was macht der Coding-Agent gerade?“ */
    object Status : CodingAgentCommand
}

/**
 * Deterministic recognition of an order for the cloud coding agents. Fail closed: a sentence that is not clearly
 * one of the order forms returns null and keeps today's route (chat, local team, navigation, the other lanes).
 *
 * The word „Coding-Agent“ (or one of its spoken variants) marks the cloud agents. The bare word „Agent“ belongs
 * to the local team of the app; it is only taken in „Lass den Agenten in <Repository> …“ / „Der Agent soll in
 * <Repository> …“ when the repository is on the owner's allow-list.
 */
object CodingAgentOrderParser {
    private const val AGENT = "(?:coding|code|programmier|entwickler|cloud|claude)[- ]?agent(?:en|s)?"
    private const val BARE = "agent(?:en)?"
    private const val END = "[.!]?"

    private fun rx(pattern: String) = Regex(pattern, setOf(RegexOption.IGNORE_CASE))

    private val PANEL = listOf(
        rx("^$AGENT[.:!]?$"),
        rx("^(?:öffne|öffnen|zeig|zeige|starte)\\s+(?:mir\\s+)?(?:bitte\\s+)?(?:(?:den|die|das|meine|meinen|unsere|unseren)\\s+)?" +
            "$AGENT(?:[- ](?:läufe|einstellungen|bereich|übersicht|liste))?(?:\\s+an)?$END$"),
        rx("^$AGENT(?:[- ](?:läufe|einstellungen))?\\s+(?:einrichten|öffnen|anzeigen|zeigen|konfigurieren)$END$"),
        rx("^(?:richte|stell|stelle)\\s+(?:bitte\\s+)?(?:den|die)\\s+$AGENT\\s+ein$END$"))

    private val STOP = listOf(
        rx("^(?:stopp|stoppe|stop|halt|halte|beende|brich|unterbrich)\\s+(?:bitte\\s+)?(?:den|die)\\s+$AGENT(?:\\s+(?:an|ab))?$END$"),
        rx("^$AGENT[,:]?\\s+(?:stopp|stoppen|stop|halt|anhalten|abbrechen|beenden|unterbrechen)$END$"))

    private val STATUS = listOf(
        rx("^$AGENT[- ]?status[?.!]?$"),
        rx("^status\\s+(?:des|vom|der|von)\\s+(?:dem\\s+)?$AGENT[?.!]?$"),
        rx("^(?:wie weit ist|was macht|wie steht es um|was tut)\\s+(?:der|den|mein|unser)\\s+$AGENT(?:\\s+gerade)?[?.!]?$"))

    private val QUESTION_STARTS = setOf("was", "wie", "warum", "wieso", "weshalb", "wann", "wo", "wer", "welche", "welcher",
        "welches", "kann", "kannst", "könnte", "könntest", "darf", "soll", "sollte", "ist", "hat", "gibt", "macht", "wird")

    /** After „Coding-Agent“ without punctuation these make the sentence a statement about the agent, not an order. */
    private val STATEMENT_VERBS = setOf("ist", "sind", "war", "waren", "hat", "hatte", "haben", "hätte", "kann", "könnte",
        "können", "wird", "würde", "wurde", "werden", "darf", "dürfte", "will", "wollte", "möchte", "und", "oder")

    private val ASSIGN = rx("^(?:bitte\\s+)?(?:gib|gebe|erteile|erteil|schick|schicke|sende)\\s+(?:bitte\\s+)?(?:dem|den)\\s+($AGENT)\\s+" +
        "(?:(?:den|einen|folgenden|diesen)\\s+)?auftrag\\s*[:,]?\\s*(.+)$")
    private val ASSIGN_TO = rx("^auftrag\\s+(?:an|für)\\s+(?:den|die)\\s+($AGENT)\\s*[:,]?\\s*(.+)$")
    private val LET = rx("^(?:bitte\\s+)?(?:lass|lasse|lasst)\\s+(?:bitte\\s+)?(?:mal\\s+)?(?:den|die|einen|unseren|meinen)\\s+($AGENT|$BARE)\\s+(.+)$")
    private val SHALL = rx("^(?:(?:der|die|ein|unser|mein)\\s+)?($AGENT|$BARE)\\s+(?:soll|sollte|möge|muss)\\s+(.+)$")
    private val ADDRESSED = rx("^($AGENT)(?:\\s*[:,]\\s*|\\s+[–—-]\\s+)(.+)$")
    private val ADDRESSED_PLAIN = rx("^($AGENT)\\s+(.+)$")

    private val NEGATED = rx("^(?:nicht|nichts|kein|keine|keinen|keinem|keiner|nie|niemals)\\b")
    private val QUOTE_STARTS = setOf('„', '"', '»', '«', '“', '”', '‚', '\'')

    private val SECURITY_TERM = rx("sicherheitsprüfung|sicherheits(?:check|analyse|audit|überprüfung|test|review)|" +
        "security[- ]?(?:review|audit|check|scan)|pentest|penetrationstest")
    private val REVIEW_VERB = rx("(?<![\\p{L}\\p{N}])(?:prüf|überprüf|untersuch|check|durchsuch|such|scann|analysier|find|durchleucht)\\p{L}*")
    private val SECURITY_NOUN = rx("sicherheitslück|schwachstell|sicherheitsproblem|sicherheitsfehler|angreifbar|verwundbar|" +
        "(?<![\\p{L}\\p{N}])sicherheit(?![\\p{L}\\p{N}])")

    /**
     * „Programmiere mir eine App für …“ – the owner's own words for the coding workshop, addressed to no one. Only the
     * imperative of „programmieren“ or „entwickeln“ whose object is software, or a sentence that names a programming
     * language. „Programmiere den Wecker“, „… die Heizung“, „… das Navi“, „… den Code der Alarmanlage“ are no software.
     * The sentence is read before every area lane and the chat, so a word that is software only sometimes
     * ([AMBIGUOUS_WORDS]: the test of a school class, the programme of a celebration, the page of a presentation) needs
     * more than „entwickle“, and the programme or function of a [DEVICE] keeps its route.
     */
    private val PROGRAM = rx("^(?:bitte\\s+)?(programmiere?|entwickle|entwickel)\\s+" +
        "(?:(?:bitte|mal|doch|kurz|schnell|mir|uns|noch|endlich)\\s+)*(.+)$")
    /** Heads of the object („Einkaufslisten-App“ → „app“) that always name software. Not „Code“, „Bot“, „Szene“, „Routine“. */
    private val SOFTWARE_WORDS = setOf("app", "apps", "software", "webseite", "webseiten", "website", "websites", "homepage",
        "homepages", "webapp", "webapps", "webanwendung", "webanwendungen", "internetseite", "internetseiten", "landingpage",
        "onlineshop", "webshop", "computerspiel", "computerspiele", "videospiel", "videospiele", "handyspiel", "handyspiele",
        "browserspiel", "browserspiele", "library", "libraries", "plugin", "plugins", "quellcode", "parser", "api", "apis",
        "unittest", "unittests", "datenbank", "datenbanken", "server", "webserver", "backend", "frontend", "benutzeroberfläche",
        "gui", "widget", "widgets", "shader", "chatbot", "chatbots", "taschenrechner")
    /**
     * Heads that are software only sometimes: a test for the class 2b, the programme of a celebration, the first page of
     * a presentation, a method to learn words, a function through two points, a script for a play. They count after
     * „programmiere“; after „entwickle“ only when the main clause also says software ([softwareContext]).
     */
    private val AMBIGUOUS_WORDS = setOf("programm", "programme", "programms", "skript", "skripte", "skripts", "script",
        "scripte", "scripts", "anwendung", "anwendungen", "seite", "seiten", "startseite", "unterseite", "unterseiten", "spiel",
        "spiele", "game", "games", "level", "levels", "funktion", "funktionen", "methode", "methoden", "klasse", "klassen",
        "bibliothek", "bibliotheken", "modul", "module", "komponente", "komponenten", "algorithmus", "algorithmen",
        "schnittstelle", "schnittstellen", "test", "tests", "oberfläche", "tool", "tools")
    /** Of these a [DEVICE] has its own: the programme of the dishwasher, the timer function of the oven. */
    private val DEVICE_PARTS = setOf("programm", "programme", "programms", "funktion", "funktionen", "modul", "module",
        "level", "levels", "test", "tests", "komponente", "komponenten", "schnittstelle", "schnittstellen")
    /** Things that are programmed but are no software („Programmiere das Programm der Spülmaschine neu“). */
    private val DEVICE = rx("(?<![\\p{L}\\p{N}])(?:\\p{L}*(?:wasch|spül|kaffee|näh|küchen|brotback)maschinen?|geschirrspüler|" +
        "\\p{L}*trockner|\\p{L}*ofens?|\\p{L}*herds?|mikrowellen?|\\p{L}*weckers?|\\p{L}*heizung(?:en)?|heizungs\\p{L}*|" +
        "\\p{L}*thermostat(?:e|s|en)?|thermen?|boilers?|wärmepumpen?|\\p{L}*klimaanlagen?|fernseh\\p{L}*|tv|\\p{L}*receivers?|" +
        "\\p{L}*radios?|\\p{L}*fernbedienung(?:en)?|(?:radio|fernseh|hand)?senders?|\\p{L}*re[ck]orders?|\\p{L}*autos?|navis?|" +
        "navigationsgerät\\p{L}*|garagentor\\p{L}*|roll?l[aä]den|jalousien?|markisen?|\\p{L}*alarmanlagen?|licht(?:er)?|" +
        "\\p{L}*lampen?|\\p{L}*beleuchtung|steckdosen?|(?:saug|mäh|wisch|rasen|fenster)roboter[ns]?|rasenmäher[ns]?|" +
        "bewässerung\\p{L}*|(?:zeitschalt|armband|wand|funk|küchen)uhr(?:en)?|kühlschr[aä]nk\\p{L}*|staubsauger[ns]?|" +
        "kaffeevollautomat(?:en)?)(?![\\p{L}\\p{N}])")
    /** Where software runs: „ein Spiel für Android“, „eine Seite für den Browser“. */
    private val PLATFORM = rx("(?<![\\p{L}\\p{N}])(?:android|ios|iphone|ipad|windows|linux|macos|browser|web|steam|" +
        "playstation|xbox|nintendo|unity|unreal)(?![\\p{L}\\p{N}])")
    /** A software word right after one of these is the purpose, not the object: „einen Timer für das Spiel“. */
    private val PREPOSITIONS = setOf("für", "zu", "zum", "zur", "bei", "beim", "vom", "von", "im", "am", "an", "auf", "über",
        "nach", "mit", "ohne", "gegen", "aus", "in", "ins", "fürs", "ans", "aufs")
    private const val LANGUAGES = "(?:kotlin|java|javascript|typescript|html5?|css3?|gdscript|godot[0-9]?|python[0-9]?|node\\.?js)"
    private val LANGUAGE = rx("(?<![\\p{L}\\p{N}])$LANGUAGES(?![\\p{L}])")
    /** After „entwickle“ a language counts as the means („in Kotlin“, „mit Godot“), not as the topic („über Python“). */
    private val IMPLEMENTED_IN = rx("(?<![\\p{L}\\p{N}])(?:in|mit)\\s+$LANGUAGES(?![\\p{L}])")
    private val ENDS_NEGATED = rx("(?<![\\p{L}\\p{N}])(?:nicht|nie|niemals)$")
    /** „Programmiere die App nicht neu“: a negation in the main clause; „…, die nicht abstürzt“ describes the software. */
    private val NEGATION = rx("(?<![\\p{L}\\p{N}])(?:nicht|nichts|nie|niemals|kein|keine|keinen|keinem|keiner|keines)(?![\\p{L}\\p{N}])")

    private val REPO_MARKER = rx("(?<![\\p{L}\\p{N}])(?:im|in|ins|vom|von|für|des|aus|am|an)\\s+(?:(?:das|dem|den|der)\\s+)?(?:github[- ])?" +
        "(?:repo|repository|repositorium|projekt|projekts)\\s+([A-Za-z0-9][A-Za-z0-9._/-]*)")
    private val REPO_URL = rx("github\\.com/([A-Za-z0-9][A-Za-z0-9-]*/[A-Za-z0-9._-]+)")
    private const val LOCATIVE = "(?:in|im|ins|für|bei|von|vom|auf|am|an)\\s+(?:(?:das|dem|den|der)\\s+)?(?:(?:repo|repository|repositorium|projekt)\\s+)?"

    fun parse(spoken: String, assistantName: String?, allowed: List<String>): CodingAgentCommand? {
        val text = OwnerAppLookupIntent.stripAddress(spoken.trim(), assistantName).trim()
        if (text.isEmpty() || text.length > MAX_ORDER_CHARACTERS || text.first() in QUOTE_STARTS) return null
        if (PANEL.any { it.matches(text) }) return CodingAgentCommand.Panel
        if (STOP.any { it.matches(text) }) return CodingAgentCommand.Stop
        if (STATUS.any { it.matches(text) }) return CodingAgentCommand.Status
        if (text.endsWith("?")) return null
        if (text.substringBefore(' ').lowercase().trimEnd(',', ':') in QUESTION_STARTS) return null

        val (said, rawTask, plain) = ASSIGN.matchEntire(text)?.let { Triple(it.groupValues[1], it.groupValues[2], false) }
            ?: ASSIGN_TO.matchEntire(text)?.let { Triple(it.groupValues[1], it.groupValues[2], false) }
            ?: LET.matchEntire(text)?.let { Triple(it.groupValues[1], it.groupValues[2], false) }
            ?: SHALL.matchEntire(text)?.let { Triple(it.groupValues[1], it.groupValues[2], false) }
            ?: ADDRESSED.matchEntire(text)?.let { Triple(it.groupValues[1], it.groupValues[2], false) }
            ?: ADDRESSED_PLAIN.matchEntire(text)?.let { Triple(it.groupValues[1], it.groupValues[2], true) }
            ?: return program(text, spoken, allowed)
        val explicit = said.lowercase() !in setOf("agent", "agenten")
        val task = rawTask.trim().replace(Regex("(?i)^bitte\\s+"), "").trimEnd('.', '!', ' ').trim()
        if (task.isEmpty() || NEGATED.containsMatchIn(task)) return null
        val first = task.substringBefore(' ')
        if (plain) {
            // „Coding-Agent hat gestern …“, „Coding-Agent schreibt gerade …“: a statement, not an order.
            if (first.lowercase() in STATEMENT_VERBS) return null
            if (first.first().isLowerCase() && first.endsWith("t")) return null
        }
        if (task.split(Regex("\\s+")).size < 2) return if (explicit) CodingAgentCommand.Panel else null
        val choice = resolve(task, allowed, requireLocative = !explicit)
        // The bare word „Agent“ is the local team unless an allowed repository is named with it.
        if (!explicit && choice !is CodingAgentRepoChoice.Named) return null
        return CodingAgentCommand.Order(kind(task), choice, task)
    }

    /**
     * The bare order („Programmiere mir …“). The whole sentence is the owner's order. A repository counts only when it
     * is named with a preposition („in device-ai“); otherwise the only allowed one is proposed or the owner is asked.
     */
    private fun program(text: String, spoken: String, allowed: List<String>): CodingAgentCommand? {
        val match = PROGRAM.matchEntire(text) ?: return null
        // „Jarvis, programmiere …“ is the M8 worker's sentence (ContinuumWorkerChatRouter): it keeps that route.
        if (ContinuumWorkerChatRouter.parse(spoken.trim()) != null) return null
        val programs = match.groupValues[1].startsWith("programm", ignoreCase = true)
        val rest = match.groupValues[2].trim()
        val task = text.trimEnd('.', '!', ' ').trim()
        val main = rest.substringBefore(',')
        if (rest.isEmpty() || NEGATED.containsMatchIn(rest) || ENDS_NEGATED.containsMatchIn(task) ||
            NEGATION.containsMatchIn(main)) return null
        // „Programmiere ich die App richtig“: a question whose mark speech recognition left out, or a statement.
        if (words(rest).firstOrNull() == "ich") return null
        if (!namesSoftware(main, task, programs, allowed)) return null
        return CodingAgentCommand.Order(kind(task), resolve(task, allowed, requireLocative = true), task)
    }

    /**
     * True when the object of [main] – the main clause after the verb, a word not only the purpose of something else –
     * is software. A word of [SOFTWARE_WORDS] always is. One of [AMBIGUOUS_WORDS] is after „programmiere“ unless it is
     * a part of a [DEVICE] said in the sentence, and after „entwickle“ only with a [softwareContext]. Without such a
     * word a programming language must be named: anywhere after „programmiere“, as the means after „entwickle“.
     */
    private fun namesSoftware(main: String, task: String, programs: Boolean, allowed: List<String>): Boolean {
        val words = words(main)
        val objects = words.filterIndexed { index, _ ->
            (1..2).none { back -> index - back >= 0 && words[index - back] in PREPOSITIONS }
        }.map { it.substringAfterLast('-') }
        if (objects.any { it in SOFTWARE_WORDS }) return true
        val ambiguous = objects.filter { it in AMBIGUOUS_WORDS }
        val language = if (programs) LANGUAGE.containsMatchIn(task) else IMPLEMENTED_IN.containsMatchIn(main)
        if (ambiguous.isEmpty()) return language
        val context = language || softwareContext(main, words, allowed)
        return if (programs) context || ambiguous.none { it in DEVICE_PARTS } || !DEVICE.containsMatchIn(task) else context
    }

    /** The main clause says software besides an ambiguous word: a [PLATFORM], a software word, an allowed repository. */
    private fun softwareContext(main: String, words: List<String>, allowed: List<String>): Boolean =
        PLATFORM.containsMatchIn(main) || words.any { word -> word.split('-').any { it in SOFTWARE_WORDS } } ||
            resolve(main, allowed, requireLocative = true) is CodingAgentRepoChoice.Named

    private fun words(text: String): List<String> = text.split(Regex("\\s+"))
        .map { it.trim('.', ',', ';', ':', '!', '?', '„', '“', '"', '(', ')').lowercase() }.filter { it.isNotEmpty() }

    fun kind(task: String): CodingAgentTaskKind =
        if (SECURITY_TERM.containsMatchIn(task) || (REVIEW_VERB.containsMatchIn(task) && SECURITY_NOUN.containsMatchIn(task)))
            CodingAgentTaskKind.SECURITY else CodingAgentTaskKind.CODE

    /**
     * The repository of [task]: only ever one of [allowed]. A named repository that is not allowed is reported as
     * [CodingAgentRepoChoice.Unknown] and never replaced by an allowed one.
     */
    fun resolve(task: String, allowed: List<String>, requireLocative: Boolean = false): CodingAgentRepoChoice {
        if (allowed.isEmpty()) return CodingAgentRepoChoice.NoneAllowed
        class Hit(val repository: String, val range: IntRange)
        val hits = ArrayList<Hit>()
        var foreign: String? = null
        allowed.forEach { repository ->
            val owner = repository.substringBefore('/')
            val name = repository.substringAfter('/')
            val namePattern = name.split(Regex("[-_. ]+")).filter { it.isNotEmpty() }.joinToString("[-_. ]?") { Regex.escape(it) }
            val pattern = rx((if (requireLocative) "(?<![\\p{L}\\p{N}])$LOCATIVE" else "(?<![\\p{L}\\p{N}])") +
                "(?:([A-Za-z0-9][A-Za-z0-9-]*)/)?($namePattern)(?![\\p{L}\\p{N}/])")
            pattern.findAll(task).forEach { match ->
                val saidOwner = match.groupValues[1]
                when {
                    saidOwner.isEmpty() || saidOwner.equals(owner, ignoreCase = true) -> hits += Hit(repository, match.range)
                    // Same name under another account: someone else's repository.
                    else -> foreign = saidOwner + "/" + match.groupValues[2]
                }
            }
        }
        // „continuum“ inside „continuum-web“: the longer name is the one that was said.
        val kept = hits.filter { hit -> hits.none { other -> other !== hit && other.repository != hit.repository &&
            other.range.first <= hit.range.first && other.range.last >= hit.range.last &&
            (other.range.last - other.range.first) > (hit.range.last - hit.range.first) } }
        val named = kept.map { it.repository }.distinct()
        foreign?.let { if (named.isEmpty()) return CodingAgentRepoChoice.Unknown(it) }
        if (named.size == 1) return CodingAgentRepoChoice.Named(named.single())
        if (named.size > 1) return CodingAgentRepoChoice.Ask(named)
        val marked = REPO_URL.find(task)?.groupValues?.get(1) ?: REPO_MARKER.find(task)?.groupValues?.get(1)
        marked?.trimEnd('.', ',', ';', ':', '/')?.takeIf { it.isNotEmpty() }?.let { said ->
            return allowed.firstOrNull { it.equals(said, ignoreCase = true) }?.let { CodingAgentRepoChoice.Named(it) }
                ?: CodingAgentRepoChoice.Unknown(said)
        }
        return if (allowed.size == 1) CodingAgentRepoChoice.OnlyAllowed(allowed.single()) else CodingAgentRepoChoice.Ask(allowed)
    }

    /** Stable code of a parse result for the evaluation sets (`regression-coding-agents*.jsonl`). */
    fun code(command: CodingAgentCommand?): String = when (command) {
        null -> "NONE"
        CodingAgentCommand.Panel -> "PANEL"
        CodingAgentCommand.Stop -> "STOP"
        CodingAgentCommand.Status -> "STATUS"
        is CodingAgentCommand.Order -> command.kind.name + ":" + when (val choice = command.repository) {
            is CodingAgentRepoChoice.Named -> choice.repository
            is CodingAgentRepoChoice.OnlyAllowed -> "ONLY:" + choice.repository
            is CodingAgentRepoChoice.Ask -> "ASK"
            is CodingAgentRepoChoice.Unknown -> "UNKNOWN:" + choice.said
            CodingAgentRepoChoice.NoneAllowed -> "NO_REPOS"
        }
    }

    const val MAX_ORDER_CHARACTERS = 2_000
}
