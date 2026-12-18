package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.stagecraft.AvatarPresentationDirector.Decision
import at.heinz.deviceai.avatar.stagecraft.AvatarPresentationDirector.Reason
import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Way
import at.heinz.deviceai.avatar.stagecraft.StageMoment.OwnerWish
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * What the figure lane says to the owner. Every sentence states what the stage really does: as long as no full-body
 * figure is installed, a wish for the body is answered with exactly that, with what is missing and with Meshy's prices
 * ([MeshyShoppingList]) – nothing is ordered, and the owner decides.
 */
internal object FigureWords {
    private const val HEAD = "Gut, ab jetzt zeige ich nur meinen Kopf. Das gilt, bis du mich wieder selbst entscheiden " +
        "lässt oder die App neu startet."
    private const val HEAD_NO_FIGURE = " Die Ganzkörper-Figur ist ohnehin noch nicht eingebaut."
    private const val AUTO = "Gut, ich entscheide wieder selbst, wann ich mich ganz zeige."
    private const val AUTO_NO_FIGURE = " Solange meine Ganzkörper-Figur nicht eingebaut ist, bleibt es beim Kopf."

    /** Why the body cannot be shown right now, for a figure that is installed. */
    private val NOT_NOW: Map<Reason, String> = mapOf(
        Reason.UNREADABLE to "Gerade kann ich den Zustand der Bühne nicht lesen, deshalb bleibt es vorerst beim Kopf.",
        Reason.DECK_CLOSED to "Dafür muss das Holo-Deck an sein; jetzt ist es aus.",
        Reason.CINEMA to "Gerade läuft ein Video, danach.",
        Reason.WORK_SCENE to "Gerade belegt eine Arbeitsszene die Bühne, danach.",
        Reason.NARROW_STAGE to "Auf dem schmalen Bildschirm ist kein Platz für die ganze Figur – aufgeklappt schon.",
        Reason.RESTING to "Gerade ruht die Bühne, damit das Gerät kühl bleibt.",
        Reason.HEAT to "Das Gerät ist warm; bis es abgekühlt ist, bleibt es beim Kopf.",
        Reason.WARM to "Das Gerät ist leicht warm, und die Figur bewegt sich nur bei voller Leistung; bis dahin bleibt es beim Kopf."
    )

    private val WISH = mapOf(OwnerWish.AUTO to "selbst entscheiden", OwnerWish.HEAD to "nur Kopf",
        OwnerWish.BODY to "ganze Figur")

    private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm 'Uhr UTC'").withZone(ZoneOffset.UTC)

    /**
     * The answer to the owner's [wish]. [decision]: what the stage shows after it. [missing]: null when a figure that
     * can stand is installed, otherwise the clips still missing. [rigExpiresAtEpochMillis]: until when Meshy keeps the
     * bought figure's skeleton.
     */
    fun reply(wish: OwnerWish, decision: Decision, missing: MeshyShoppingList.Plan?, rigExpiresAtEpochMillis: Long): String =
        when (wish) {
            OwnerWish.HEAD -> if (missing == null) HEAD else HEAD + HEAD_NO_FIGURE
            OwnerWish.AUTO -> if (missing == null) AUTO else AUTO + AUTO_NO_FIGURE
            OwnerWish.BODY -> if (missing == null) body(decision) else notBuilt(missing, rigExpiresAtEpochMillis)
        }

    /** One line of the work log: the wish and what the stage shows. */
    fun activity(wish: OwnerWish, decision: Decision): String = "FIGUR · Wunsch: ${WISH.getValue(wish)} · Bühne: " +
        (if (decision.body) "ganze Figur" else "Kopf") + " (${decision.reason.label})"

    private fun body(decision: Decision): String = when {
        decision.body -> "Gut, ich zeige mich ganz."
        decision.reason == Reason.SETTLING -> "Gut, gleich zeige ich mich ganz."
        else -> "Gut, ich zeige mich ganz, sobald es geht. " + (NOT_NOW[decision.reason] ?: "Gerade bleibt es beim Kopf.")
    }

    private fun notBuilt(plan: MeshyShoppingList.Plan, rigExpiresAtEpochMillis: Long): String = buildString {
        append("Meine Ganzkörper-Figur ist noch nicht eingebaut, deshalb bleibt es beim Kopf. Gekauft sind bisher nur ")
        append("die Figur mit Skelett und zwei Bewegungen, die auf der Bühne nicht vorkommen (Gehen, Laufen).")
        if (plan.items.isNotEmpty()) {
            append(" Für den ganzen Körper fehlen diese Clips von Meshy:")
            plan.lines().forEach { append('\n').append(it) }
            if (plan.items.any { it.way is Way.Generate }) append("\nDie ").append(MeshyShoppingList.CREDITS_APPLY_MOTION)
                .append(" Credits fürs Übertragen einer erzeugten Bewegung auf die Figur sind geschätzt – Meshys ")
                .append("Preisliste nennt sie nicht.")
            if (plan.rigCredits == 0) append("\nDas Skelett der Figur hält Meshy bis ").append(date(rigExpiresAtEpochMillis))
                .append(" bereit, danach kommen ").append(MeshyShoppingList.CREDITS_RIGGING).append(" Credits für ein neues dazu.")
            append("\nDie Clips gelten nur für diese eine Figur – vorher entscheidest du, ob es bei ihr bleibt.")
            append(" Danach braucht die Bühne noch einen Zeichner für die Figur.")
        } else append(" Es fehlt noch der Zeichner der Bühne für die Figur.")
        append(" Bestellt habe ich nichts.")
    }

    private fun date(epochMillis: Long): String = DATE.format(Instant.ofEpochMilli(epochMillis))
}
