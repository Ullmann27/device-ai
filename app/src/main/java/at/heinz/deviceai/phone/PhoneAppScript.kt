package at.heinz.deviceai.phone

import at.heinz.deviceai.cognitive.NodeActionKind
import at.heinz.deviceai.cognitive.NodeActionRequest
import at.heinz.deviceai.cognitive.NodeSelector
import at.heinz.deviceai.cognitive.SendActionGuard

enum class PhoneAppStepKind { PRESS, ENTER_TEXT, SCROLL_FORWARD, SCROLL_BACKWARD }

/**
 * One control of the other app: exactly one of [label] (its visible caption or, for a picture button, its content
 * description) and [viewId] (its resource id as the accessibility tree reports it, `package:id/name`).
 */
class PhoneAppTarget private constructor(val label: String?, val viewId: String?) {
    override fun toString(): String = if (label != null) "label" else "viewId"

    companion object {
        fun label(text: String) = PhoneAppTarget(text, null)
        fun viewId(id: String) = PhoneAppTarget(null, id)
    }
}

/** One step. [text] only with [PhoneAppStepKind.ENTER_TEXT]. `toString()` is redacted: the text may be private. */
class PhoneAppStep(val kind: PhoneAppStepKind, val target: PhoneAppTarget, val text: String? = null) {
    override fun toString(): String = "PhoneAppStep($kind, $target)"
}

/**
 * A checked, fixed sequence of steps in one other app. Only [PhoneAppScripts.checked] creates one.
 *
 * [sends] is true when the last step presses a control that the existing [SendActionGuard] calls send-like; such a
 * script needs the gate's strong confirmation, and [draft] is the text that confirmation is bound to.
 */
class PhoneAppScript internal constructor(
    val packageName: String,
    val title: String,
    val steps: List<PhoneAppStep>,
    val sends: Boolean
) {
    /** The text typed last before a send-like press; null when the script sends nothing. */
    val draft: String? get() = if (sends) steps.lastOrNull { it.kind == PhoneAppStepKind.ENTER_TEXT }?.text else null

    val confirmation: PhoneConfirmation get() = if (sends) PhoneConfirmation.STRONG else PhoneConfirmation.EACH_TIME

    /** Every step in the owner's language, numbered, with every text in full: what he agrees to is what runs. */
    val summary: String
        get() = "„$title“ in der App $packageName – " + steps.mapIndexed { index, step ->
            "${index + 1}. " + when (step.kind) {
                PhoneAppStepKind.PRESS -> "${PhoneAppScripts.spoken(step.target, "das")} antippen"
                PhoneAppStepKind.ENTER_TEXT -> "in ${PhoneAppScripts.spoken(step.target, "dem")} den Text „${step.text}“ eingeben"
                PhoneAppStepKind.SCROLL_FORWARD -> "in ${PhoneAppScripts.spoken(step.target, "dem")} weiterblättern"
                PhoneAppStepKind.SCROLL_BACKWARD -> "in ${PhoneAppScripts.spoken(step.target, "dem")} zurückblättern"
            }
        }.joinToString("; ") + "."

    /**
     * Step [index] as a request of the existing verified executor (observe, one input, new observation, effect
     * confirmed or unclear, never repeated). A send-like press becomes [NodeActionKind.SEND] bound to [draft]; the
     * executor refuses it without the exact approval minted from the gate's receipt.
     *
     * Note for the adapter: the existing verified click reads its target by label only; a press addressed by view id
     * needs that protocol extended before it can run.
     */
    internal fun request(index: Int, taskId: String, epoch: Long, revision: Long): NodeActionRequest {
        val step = steps[index]
        val selector = step.target.label?.let { NodeSelector(label = it) } ?: NodeSelector(viewId = step.target.viewId)
        val sendStep = sends && index == steps.lastIndex
        val kind = when (step.kind) {
            PhoneAppStepKind.PRESS -> if (sendStep) NodeActionKind.SEND else NodeActionKind.CLICK
            PhoneAppStepKind.ENTER_TEXT -> NodeActionKind.SET_TEXT
            PhoneAppStepKind.SCROLL_FORWARD -> NodeActionKind.SCROLL_FORWARD
            PhoneAppStepKind.SCROLL_BACKWARD -> NodeActionKind.SCROLL_BACKWARD
        }
        return NodeActionRequest(taskId, "script-${index + 1}", packageName, epoch, revision, kind, selector,
            if (sendStep) draft else step.text)
    }

    override fun toString(): String = "PhoneAppScript(package=$packageName, steps=${steps.size}, sends=$sends)"
}

sealed interface PhoneAppScriptResult {
    data class Ready(val script: PhoneAppScript) : PhoneAppScriptResult
    /** Every reason, in the owner's language; nothing was dropped or repaired to make the rest pass. */
    data class Refused(val reasons: List<String>) : PhoneAppScriptResult
}

/**
 * Checks a step sequence another area hands in as plain data (for example the remote-control app of a television).
 *
 * A script is static: no branch, no loop, no coordinates, no gesture, at most [MAX_STEPS] steps in ONE app. It is
 * either accepted whole or refused whole. Refused are: a package that is no package name; this app itself and the
 * system surfaces that hand out power (settings, permission and install dialogs, the store, the system interface –
 * the known names only, a maker's own variants are not covered); targets that are not exactly a caption or a view id of
 * that app; text into fields named like a password, PIN or code; a send-like press anywhere but as the last step, and
 * a send-like press without a typed text before it (there would be nothing the strong confirmation could be bound to).
 *
 * The limits on captions and texts are those of the existing executor ([NodeSelector], [NodeActionRequest]).
 */
object PhoneAppScripts {
    const val MAX_STEPS = 12
    const val MAX_TITLE = 80
    const val MAX_TARGET = 200
    const val MAX_TEXT = NodeActionRequest.MAX_TEXT

    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+")
    private val VIEW_ID = Regex("([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)*):id/([A-Za-z0-9_.]{1,120})")
    private const val OWN_APP = "at.heinz.deviceai"
    private val PROTECTED = setOf("com.android.settings", "com.android.systemui", "com.android.vending",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.packageinstaller", "com.google.android.packageinstaller")
    private val SECRET_FIELD = Regex("(?iu)passwor[dt]|kennwort|passphrase|passcode|" +
        "(?<![\\p{L}\\p{N}])(?:pin|puk|tan|cvv|cvc|otp)(?![\\p{L}\\p{N}])")

    fun checked(packageName: String, title: String, steps: List<PhoneAppStep>): PhoneAppScriptResult {
        val reasons = ArrayList<String>()
        val packageOk = packageName.length <= 200 && PACKAGE.matches(packageName)
        if (!packageOk) reasons += "Der Paketname der App ist ungültig."
        else if (packageName == OWN_APP || packageName.startsWith("$OWN_APP.") || packageName in PROTECTED)
            reasons += "In dieser App führe ich keine Schrittfolge aus: Sie gehört zum System oder ist Continuum selbst."
        val shownTitle = PhoneText.label(title, MAX_TITLE)
        if (shownTitle.isEmpty() || shownTitle != title.trim()) reasons += "Der Titel der Schrittfolge fehlt, ist länger als $MAX_TITLE Zeichen oder enthält unzulässige Zeichen."
        if (steps.isEmpty()) reasons += "Die Schrittfolge ist leer."
        if (steps.size > MAX_STEPS) reasons += "Die Schrittfolge hat ${steps.size} Schritte; erlaubt sind höchstens $MAX_STEPS."
        var sends = false
        steps.take(MAX_STEPS).forEachIndexed { index, step ->
            val number = index + 1
            val targetProblem = targetProblem(step.target, packageName.takeIf { packageOk })
            if (targetProblem != null) reasons += "Schritt $number: $targetProblem"
            val text = step.text
            if (step.kind == PhoneAppStepKind.ENTER_TEXT) {
                if (text == null || text.isEmpty()) reasons += "Schritt $number: Der einzugebende Text fehlt."
                else if (text.length > MAX_TEXT) reasons += "Schritt $number: Der Text hat ${text.length} Zeichen; erlaubt sind höchstens $MAX_TEXT."
                else if (!PhoneText.visibleLine(text)) reasons += "Schritt $number: Der Text enthält Zeilenumbrüche, Steuerzeichen oder unsichtbare Zeichen."
                if (targetProblem == null && secretField(step.target)) reasons += "Schritt $number: In Passwort-, PIN- oder Code-Felder gebe ich nichts ein."
            } else if (text != null) reasons += "Schritt $number: Nur ein Eingabe-Schritt trägt einen Text."
            if (targetProblem == null && SendActionGuard.isSendLike(step.target.label, step.target.viewId)) {
                when {
                    step.kind != PhoneAppStepKind.PRESS ->
                        reasons += "Schritt $number: Ein Bedienelement zum Senden oder Veröffentlichen wird nur angetippt, nie beschrieben oder geblättert."
                    index != steps.lastIndex ->
                        reasons += "Schritt $number: Senden, Veröffentlichen oder Anrufen ist nur als letzter Schritt erlaubt."
                    steps.none { it.kind == PhoneAppStepKind.ENTER_TEXT } ->
                        reasons += "Schritt $number: Zum Senden fehlt ein eingegebener Text, an den deine Bestätigung gebunden wird."
                    else -> sends = true
                }
            }
        }
        if (reasons.isNotEmpty()) return PhoneAppScriptResult.Refused(reasons)
        return PhoneAppScriptResult.Ready(PhoneAppScript(packageName, shownTitle, steps.toList(), sends))
    }

    private fun targetProblem(target: PhoneAppTarget, packageName: String?): String? {
        val label = target.label
        val viewId = target.viewId
        if (label != null) {
            if (label.isEmpty() || label.length > MAX_TARGET || label != label.trim() || !PhoneText.visibleLine(label))
                return "Die Beschriftung des Bedienelements ist leer, zu lang oder enthält unzulässige Zeichen."
            return null
        }
        val match = viewId?.takeIf { it.length <= MAX_TARGET }?.let(VIEW_ID::matchEntire)
            ?: return "Die Kennung des Bedienelements hat nicht die Form paket:id/name."
        val owner = match.groupValues[1]
        if (packageName != null && owner != packageName && owner != "android")
            return "Die Kennung gehört zu einer anderen App als der genannten."
        return null
    }

    private fun secretField(target: PhoneAppTarget): Boolean =
        SECRET_FIELD.containsMatchIn(target.label ?: target.viewId!!.substringAfter(":id/").replace('_', ' '))

    /** [article]: „das“ for the control that is pressed, „dem“ for the one something happens in. */
    internal fun spoken(target: PhoneAppTarget, article: String): String =
        target.label?.let { "„$it“" } ?: "$article Bedienelement mit der Kennung ${target.viewId!!.substringAfter(":id/")}"
}
