package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.NotificationDisplaySwitch
import io.github.suddenbook.permgrant.root.gateway.NotificationFilterGateway

/**
 * What one pass has to do with one SystemUI: it asks about switches, changes them and counts every change that lasted.
 *
 * SystemUI answers from memory. It writes its whole store to the disk a moment after a change, and copies the store
 * for each change that comes in meanwhile, so an endless stream of them could bring it down. Changes therefore go out
 * in batches. The pause after a batch lets SystemUI catch up, and only what it still says afterwards is counted.
 */
internal class NotificationFilterSession(
    private val filterGateway: NotificationFilterGateway,
    private val userId: Int,
    private val metrics: StageMetricsBuilder,
    private val shouldStop: () -> Boolean,
    private val pause: (ms: Long) -> Unit,
) : AutoCloseable {
    /** One switch of one app with the channels it matters to, which together are one item of the report. */
    class Item(
        val switch: NotificationDisplaySwitch,
        val packageName: String,
        val channelIds: List<String> = emptyList(),
    ) {
        /** What a failure is counted against. */
        val subject: String = "$packageName | $switch"
    }

    /** The changes since the last pause, each for an item and one of its channels or for the app itself. */
    private val batch = ArrayList<Pair<Item, String?>>()

    /** Items with all their changes made, which still have to prove that they last. */
    private val unconfirmed = ArrayDeque<Item>()
    private var hasKeptAChange = false

    /** Breakdown key for why this SystemUI is of no more use in the pass; null while there is no reason. */
    var obstacle: String? = null
        private set

    /** Tells whether an item is on throughout; null when there was no answer, which is counted as a failure. */
    fun isOn(item: Item): Boolean? = ask(item.subject) {
        // A channel answers for the app as well, which needs a question of its own only where no channel matters.
        item.channelIds.ifEmpty { APP_ITSELF }.all { channelId -> isOn(item, channelId) }
    }

    /** Switches on whatever is off behind an item. The item is counted later, once the changes are confirmed. */
    fun switchOn(item: Item) {
        // The app comes first, because as long as it is off all of its channels read as off too.
        val isComplete = ask(item.subject) {
            (APP_ITSELF + item.channelIds).all { channelId -> switchOn(item, channelId) }
        } ?: return
        when {
            isComplete -> unconfirmed.add(item)
            obstacle == null -> metrics.skipped(HyperOsNotificationDisplayStage.NOT_CONFIRMED_KEY)
            else -> count(item)
        }
    }

    /** Gives SystemUI the time to store the last changes and counts the items behind them. */
    fun confirm() {
        if (batch.isNotEmpty() && obstacle == null) {
            pause(PAUSE_MS)
            if (!hasKeptAChange) lookForAKeptChange()
        }
        batch.clear()
        // An item stays on the list until it is counted, because the run can end with any question.
        while (unconfirmed.isNotEmpty()) {
            count(unconfirmed.first())
            unconfirmed.removeFirst()
        }
    }

    /** Counts what the end of the run has left unconfirmed and lets go of SystemUI. */
    override fun close() {
        unconfirmed.forEach { _ -> metrics.skipped(HyperOsNotificationDisplayStage.NOT_CONFIRMED_KEY) }
        unconfirmed.clear()
        filterGateway.release(userId)
    }

    /** Counts an item with changes by what SystemUI says about it, as long as SystemUI can be asked. */
    private fun count(item: Item) {
        if (obstacle == HyperOsNotificationDisplayStage.NO_ANSWER_KEY) {
            metrics.fail("${item.subject} -> not confirmed")
            return
        }
        val isOn = if (obstacle == null) isOn(item) ?: return else false
        if (isOn) {
            metrics.actionable(item.switch.name)
        } else {
            metrics.fail("${item.subject} -> still off after the change")
        }
    }

    /**
     * SystemUI would not say that it refuses changes, but then it keeps nothing of a whole batch. Permanent
     * notifications tell nothing about that, because they can be on without an entry.
     */
    private fun lookForAKeptChange() {
        val telling = batch.filter { (item) -> item.switch != NotificationDisplaySwitch.PERMANENT }
        if (telling.isEmpty()) return
        hasKeptAChange = ask("user $userId (SystemUI)") {
            telling.any { (item, channelId) -> isOn(item, channelId) }
        } ?: return
        if (!hasKeptAChange) obstacle = HyperOsNotificationDisplayStage.NO_CHANGE_KEPT_KEY
    }

    /** Returns false, and changes nothing, when there is a reason not to go on. */
    private fun switchOn(item: Item, channelId: String?): Boolean {
        if (obstacle != null || shouldStop()) return false
        // Whoever wants this switch on without knowing its state must not ask, because the question may turn it off.
        val mayAsk = item.switch != NotificationDisplaySwitch.PERMANENT
        if (mayAsk && isOn(item, channelId)) return true
        filterGateway.switchOn(item.switch, item.packageName, channelId, userId)
        batch.add(item to channelId)
        if (batch.size >= BATCH_SIZE) confirm()
        return true
    }

    private fun isOn(item: Item, channelId: String?): Boolean =
        filterGateway.isOn(item.switch, item.packageName, channelId, userId)

    /**
     * Puts a question or a request to SystemUI. After a failure it is left alone: it has had its second chance by then,
     * and every further try could take as long as SystemUI is given to start.
     */
    private inline fun <T : Any> ask(subject: String, call: () -> T): T? = gatewayCall(call).getOrElse { error ->
        metrics.fail(subject, error)
        obstacle = HyperOsNotificationDisplayStage.NO_ANSWER_KEY
        null
    }

    private companion object {
        /** Changes between two pauses. */
        const val BATCH_SIZE = 50

        /** SystemUI starts to write a change to the disk after a third of this. */
        const val PAUSE_MS = 300L

        val APP_ITSELF: List<String?> = listOf(null)
    }
}
