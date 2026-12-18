package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.stagecraft.AvatarPresentationDirector.Decision
import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Occasion
import at.heinz.deviceai.avatar.stagecraft.StageMoment.OwnerWish
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.json.JSONObject

/**
 * Lane FIGURE of the switch before the model (after CODING, before WORLDVIEW): the owner's word about how the
 * assistant shows itself ([FigureWishes]: "Zeig dich ganz", "Zeig nur deinen Kopf", "Entscheide wieder selbst") and
 * the stage's record "figure" ([Decision.wire]: head or body, reason, clip).
 *
 * The [director] decides from what the stage reports ([StageMoment.fromSnapshot]) and from the owner's standing
 * [wish]. It decides again on every snapshot the stage is given ([FigureStage.watch]), on every word of the owner, and
 * after the time it names ([Decision.recheckInMillis]) through [OwnerAreaHost.afterMillis] – there is no clock of the
 * lane's own. The record goes to the stage ([OwnerAreaHost.stage]) only when it changed. The installed figure is read
 * once ([FigureShelf] from [FigureStage.manifest]); today none is installed, so the stage keeps the head and a wish for
 * the body is answered with that, with what is missing and with its price ([MeshyShoppingList], [FigureWords]).
 *
 * Nothing leaves the app: the lane buys, orders and calls nothing, and it asks nothing back. The wish stays while the
 * app runs (a new conversation does not end it, so [reset] keeps it); it is not stored across a restart.
 */
internal class OwnerFigureLane(
    private val host: OwnerAreaHost,
    private val director: AvatarPresentationDirector = AvatarPresentationDirector(),
    private val wallClock: () -> Long = System::currentTimeMillis
) : OwnerAreaLane {
    override val lane: OwnerIntentLane = OwnerIntentLane.FIGURE

    /** The owner's standing word; AUTO until he says otherwise. */
    var wish: OwnerWish = OwnerWish.AUTO
        private set

    private val stage: FigureStage? = host.figureStage()
    private var shelf: FigureShelf? = null
    /** The record the stage has from this lane (as text), or null before the first one. */
    private var published: String? = null
    /** The host clock's reading at which the pending recheck is due, and the token that recheck carries. */
    private var recheckAt: Long? = null
    private var recheckToken = 0L

    init {
        // Only the listener: a lane is also built to recognise alone (AreaRecognizerOverlapTest), with a host that
        // must not be asked for anything else.
        stage?.watch { snapshot -> decide(snapshot) }
    }

    override fun accepts(request: String): Boolean = FigureWishes.parse(request) != null

    override fun handle(request: String): Boolean {
        val asked = FigureWishes.parse(request) ?: return false
        wish = asked
        host.acceptOwnerTurn(request)
        val decision = decide(stage?.snapshot())
        val installed = shelf()
        val rigExpires = MeshyClipCatalog.FIGURE.rigExpiresAtEpochMillis
        val missing = if (installed.presentable) null else MeshyShoppingList.plan(MeshyShoppingList.covered(installed),
            MeshyShoppingList.rigAlive(rigExpires, wallClock()))
        host.reply(request, FigureWords.reply(asked, decision, missing, rigExpires))
        host.activity(FigureWords.activity(asked, decision))
        return true
    }

    /** Decides from [snapshot] (null: none can be read) and puts the record on the stage when it changed. */
    private fun decide(snapshot: JSONObject?): Decision {
        val moment = StageMoment.fromSnapshot(snapshot, narrow = stage?.narrow() ?: true, wish = wish)
        val decision = director.decide(moment, shelf(), host.nowMillis())
        val record = decision.wire()
        val text = record.toString()
        if (text != published) {
            published = text
            host.stage(KEY, record)
        }
        decision.recheckInMillis?.let(::recheckIn)
        return decision
    }

    /** Asks the director again after [millis], unless an earlier recheck is already on its way. */
    private fun recheckIn(millis: Long) {
        val wait = millis.coerceIn(0L, MAX_RECHECK_MILLIS)
        val now = host.nowMillis()
        val due = now + wait
        val pending = recheckAt
        // A pending recheck that is overdue was dropped by the host; a new one replaces it.
        if (pending != null && now <= pending && pending <= due) return
        recheckAt = due
        val token = ++recheckToken
        host.afterMillis(wait) {
            if (token == recheckToken) {
                recheckAt = null
                decide(stage?.snapshot())
            }
        }
    }

    /** The installed figure, read once. Without a manifest, or with one that cannot be used, the head stays. */
    private fun shelf(): FigureShelf = shelf ?: load().also { shelf = it }

    private fun load(): FigureShelf {
        val text = stage?.manifest() ?: return FigureShelf.EMPTY
        val reading = FigureShelf.parse(text)
        if (!reading.ok) {
            host.activity("FIGUR · Verzeichnis der Figur unlesbar · es bleibt beim Kopf")
            return FigureShelf.EMPTY
        }
        val files = (listOfNotNull(reading.shelf.figure?.file) +
            Occasion.entries.mapNotNull { reading.shelf.clip(it)?.file }).distinct()
        val missing = files.firstOrNull { !stage.hasFile(it) }
        if (missing != null) {
            host.activity("FIGUR · Datei $missing fehlt · es bleibt beim Kopf")
            return FigureShelf.EMPTY
        }
        return reading.shelf
    }

    companion object {
        /** The key of the record in the stage snapshot (OwnerAreaHost.stage: "figure" belongs to avatar). */
        const val KEY = "figure"
        /** No recheck is further away than the director's longest hold. */
        const val MAX_RECHECK_MILLIS = AvatarPresentationDirector.MAX_HOLD_MILLIS
    }
}
