package io.github.itzaeksia.mnemosyne.model

import io.github.itzaeksia.mnemosyne.core.Join
import io.github.itzaeksia.mnemosyne.core.MeaningModel
import io.github.itzaeksia.mnemosyne.core.ModelKind
import io.github.itzaeksia.mnemosyne.core.NearWords
import io.github.itzaeksia.mnemosyne.core.Packed
import io.github.itzaeksia.mnemosyne.data.IndexHolder
import io.github.itzaeksia.mnemosyne.data.Pic
import io.github.itzaeksia.mnemosyne.data.Seen
import io.github.itzaeksia.mnemosyne.data.Settings

/** Answers a search, by words and by looks together. Not for the main thread. */
class Finder(private val holder: IndexHolder, private val models: ModelStore) {
    private var words: Pair<Int, NearWords>? = null
    private var seen: Triple<Int, String, Seen>? = null
    private var model: Pair<ModelKind, MeaningModel>? = null
    private var last: Pair<String, FloatArray>? = null

    /** [among] is every picture that may be found, after any filters. */
    @Synchronized
    fun find(typed: String, settings: Settings, among: List<Pic>): List<Pic> {
        val index = holder.open() ?: return emptyList()
        val now = index.changes
        val near = words?.takeIf { it.first == now }?.second ?: NearWords(index.knownWords()).also { words = now to it }
        val found = index.search(typed, near, settings)
        val allowed = among.associateBy { it.id }
        fun List<Long>.kept() = filter { it in allowed }
        val looks = models.ready(settings.searching)?.takeIf { Join.hasLooks(typed) }?.let { looks(it, typed.trim(), index.changes, allowed.keys) }.orEmpty()
        return Join.mix(found.exact.kept(), found.near.kept(), found.loose.kept(), looks).mapNotNull(allowed::get)
    }

    private fun looks(kind: ModelKind, typed: String, now: Int, allowed: Set<Long>): List<Long> {
        val index = holder.open() ?: return emptyList()
        val key = "${kind.id} $typed"
        val wanted = last?.takeIf { it.first == key }?.second ?: try {
            open(kind).of(typed).also { last = key to it }
        } catch (e: Exception) {
            // Words still work if the model can't be opened.
            close()
            return emptyList()
        }
        val all = seen?.takeIf { it.first == now && it.second == kind.id }?.third ?: index.seen(kind.id).also { seen = Triple(now, kind.id, it) }
        val close = ArrayList<Pair<Long, Float>>()
        for (i in all.ids.indices) if (all.ids[i] in allowed) {
            val score = Packed.alike(all.packed[i], wanted)
            if (score >= kind.floor) close += all.ids[i] to score
        }
        close.sortByDescending { it.second }
        val least = (close.firstOrNull()?.second ?: return emptyList()) * kind.share
        return close.takeWhile { it.second >= least }.take(MOST).map { it.first }
    }

    private fun open(kind: ModelKind): MeaningModel {
        model?.let { (open, running) -> if (open == kind) return running }
        close()
        return models.open(kind).also { model = kind to it }
    }

    /** Gives the memory back. The next search opens the model again, which takes a moment. */
    @Synchronized
    fun close() {
        model?.second?.close()
        model = null
        seen = null
    }

    private companion object { /** Looks never say a flat no, so past this it's only guesses. */
        const val MOST = 120 }
}
