package at.heinz.deviceai.lanes

/**
 * The area lanes of this build. Each area adds exactly one line for its lane; the order of the lines does not matter,
 * [OwnerAreaLanes] orders them by [at.heinz.deviceai.understanding.OwnerIntentOrder.PROPOSED].
 */
internal object OwnerAreaRegistry {
    fun lanes(host: OwnerAreaHost): List<OwnerAreaLane> = buildList {
        // Areas add their lane here, one line each, e.g.: add(at.heinz.deviceai.phone.OwnerPhoneLane(host))
        add(at.heinz.deviceai.navigation.OwnerNavigationLane(host))
        add(at.heinz.deviceai.smarthome.OwnerHomeLane(host))
        add(at.heinz.deviceai.phone.OwnerPhoneLane(host))
        add(at.heinz.deviceai.media.hub.OwnerMediaLane(host))
        add(at.heinz.deviceai.worldview.OwnerWorldLane(host))
        add(at.heinz.deviceai.car.OwnerCarLane(host))
        add(at.heinz.deviceai.documents.studio.OwnerDocumentLane(host))
        add(at.heinz.deviceai.legal.casefile.OwnerCaseFileLane(host))
        add(at.heinz.deviceai.avatar.stagecraft.OwnerFigureLane(host))
        add(at.heinz.deviceai.duewatch.OwnerDueLane(host))
    }
}
