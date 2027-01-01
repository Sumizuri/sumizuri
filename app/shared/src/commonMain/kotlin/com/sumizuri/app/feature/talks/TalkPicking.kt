package com.sumizuri.app.feature.talks

import com.sumizuri.app.data.anilist.AniListLookup
import com.sumizuri.app.data.anilist.TalkEntries
import com.sumizuri.app.data.anilist.TalkEntry
import com.sumizuri.app.data.anilist.awaited
import com.sumizuri.app.data.anilist.certain
import com.sumizuri.app.data.db.tracker.TrackerLinkEntity
import com.sumizuri.app.data.model.Kind
import com.sumizuri.app.data.tracker.TrackerProblem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// The title on AniList another one is, or null with the ones it may be when that is not certain. Linked is the one a tracker names.
internal class TalkMatch(val show: Long?, val linked: Long?, val choices: List<TalkEntry>?)

// Finds the title by what the person picked, then by its link to a tracker, and by its names only when a single one fits them.
internal suspend fun matchOf(
    entries: TalkEntries,
    aniList: AniListLookup,
    links: List<TrackerLinkEntity>,
    shownName: String,
    names: List<String>,
    kind: Kind,
    season: String? = null,
): TalkMatch {
    val linked = aniList.linked(links)?.id
    val known = entries.picked(shownName, kind, season, linked) ?: linked
    if (known != null) return TalkMatch(known, linked, null)
    val found = entries.find(names, kind)
    return TalkMatch(found.certain(kind)?.id, null, found)
}

// The list the right title is picked from: whether it is open over the page, the words looked for, what was found or null before anything was looked for, the title the page shows now, and whether the person searched with words of their own.
data class PickState(
    val open: Boolean = false,
    val query: String = "",
    val found: List<TalkEntry>? = null,
    val current: Long? = null,
    val searched: Boolean = false,
    val busy: Boolean = false,
    val problem: TrackerProblem? = null,
)

// Lets the person say which title on AniList theirs is, from what its name finds or from a search of their own.
class TalkPicking internal constructor(
    private val entries: TalkEntries,
    private val kind: Kind,
    private val scope: CoroutineScope,
    private val onPicked: suspend (Long) -> Unit,
) {
    private val mutable = MutableStateFlow(PickState())
    val state: StateFlow<PickState> = mutable
    private var job: Job? = null

    internal fun about(name: String, found: List<TalkEntry>?, current: Long?) {
        job?.cancel()
        mutable.value = PickState(query = name, found = found, current = current)
    }

    fun onOpen() {
        mutable.update { it.copy(open = true) }
        if (mutable.value.found == null) onSearch()
    }

    fun onClose() = mutable.update { it.copy(open = false) }

    fun onQuery(words: String) = mutable.update { it.copy(query = words) }

    fun onSearch() {
        val words = mutable.value.query.trim()
        if (words.isEmpty()) return
        job?.cancel()
        mutable.update { it.copy(busy = true, problem = null) }
        job = scope.launch {
            try {
                val found = awaited { entries.find(listOf(words), kind) }
                mutable.update { it.copy(busy = false, found = found, searched = true) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutable.update { it.copy(busy = false, problem = TrackerProblem.from(error)) }
            }
        }
    }

    fun onPick(entry: TalkEntry) {
        if (entry.id == mutable.value.current) return onClose()
        onClose()
        scope.launch { onPicked(entry.id) }
    }
}
