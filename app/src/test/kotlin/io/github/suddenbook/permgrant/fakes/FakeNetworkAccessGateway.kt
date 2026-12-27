package io.github.suddenbook.permgrant.fakes

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.gateway.NetworkAccessGateway
import io.github.suddenbook.permgrant.root.gateway.NetworkAccessGateway.Network

/**
 * The network switches of HyperOS's Security app with the habits of the real one: it says nothing and refuses every
 * change while it is starting, it changes a system app together with all packages of its uid, and it reports a refusal
 * as soon as one of them stays as it was.
 */
class FakeNetworkAccessGateway(private val installed: List<InstalledAppDescriptor>) : NetworkAccessGateway {
    /** The networks there are switches for; none model a device without the Security app. */
    var networks: List<Network> = Network.entries

    /** How many questions the Security app leaves unanswered because it is still starting. */
    var questionsUntilStarted: Int = 0

    /** True models a Security app that has died and does not come back, which fails every call. */
    var isGone: Boolean = false

    /** Packages whose blocks another app holds, so that the Security app refuses to lift them. */
    val heldByAnotherApp: MutableSet<String> = HashSet()

    /** Packages somebody cuts off again as soon as they are connected. */
    val cutOffAgain: MutableSet<String> = HashSet()

    /** Runs before the Security app looks at a question about an app, so that a test can let something happen to it. */
    var onQuestion: (app: InstalledAppDescriptor) -> Unit = {}

    /** Runs before the Security app looks at a change it was asked for. */
    var onChange: (app: InstalledAppDescriptor) -> Unit = {}

    /** Every change asked for, rendered as "user/package network". */
    val changes: MutableList<String> = ArrayList()
    private val blocks = HashSet<Pair<InstalledAppDescriptor, Network>>()

    fun cutOff(app: InstalledAppDescriptor, vararg from: Network) {
        from.mapTo(blocks) { network -> Pair(app, network) }
    }

    /** Lists what an app is cut off from, whether or not the Security app would answer. */
    fun blocksOf(app: InstalledAppDescriptor): List<Network> = Network.entries.filter { Pair(app, it) in blocks }

    override fun findNetworks(): List<Network>? = answer { networks }

    override fun isCutOff(app: InstalledAppDescriptor, network: Network): Boolean? {
        check(network in networks) { "there is no switch for $network" }
        onQuestion(app)
        return answer { Pair(app, network) in blocks }
    }

    override fun reconnect(app: InstalledAppDescriptor, network: Network): Boolean {
        changes.add("${app.userId}/${app.packageName} $network")
        onChange(app)
        check(!isGone) { GONE }
        if (questionsUntilStarted > 0) return false
        val changesWithItsUid = app.isSystemApp && app.userId == 0
        val affected = if (changesWithItsUid) installed.filter { it.uid == app.uid } else listOf(app)
        val lifted = affected.filter { it.packageName !in heldByAnotherApp }
        lifted.filter { it.packageName !in cutOffAgain }.forEach { blocks.remove(Pair(it, network)) }
        return lifted.size == affected.size
    }

    private fun <T : Any> answer(value: () -> T): T? {
        check(!isGone) { GONE }
        if (questionsUntilStarted == 0) return value()
        questionsUntilStarted--
        return null
    }

    private companion object {
        const val GONE = "the Security app died twice in a row"
    }
}
