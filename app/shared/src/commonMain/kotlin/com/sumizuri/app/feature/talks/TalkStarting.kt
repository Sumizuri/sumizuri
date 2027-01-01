package com.sumizuri.app.feature.talks

import com.sumizuri.app.data.anilist.Talk
import com.sumizuri.app.data.anilist.TalkMe
import com.sumizuri.app.data.anilist.TalkPlace
import com.sumizuri.app.data.anilist.Talks
import com.sumizuri.app.data.anilist.awaited
import com.sumizuri.app.data.anilist.placeOf
import com.sumizuri.app.data.model.Kind
import com.sumizuri.app.data.text.numberText
import com.sumizuri.app.data.tracker.TrackerProblem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// How long AniList lets the name of a discussion be, and the least it takes as its name and its words.
internal const val NameMost = 120
internal const val NameLeast = 6
internal const val WordsLeast = 10

// The parts of the forum of AniList a discussion can stand in.
private const val AnimePart = 1L
private const val MangaPart = 2L
private const val NovelPart = 3L
private const val ReleasePart = 5L

// The name and the words of a discussion while the person writes them.
data class TalkDraft(val name: String = "", val words: String = "") {
    val ready: Boolean get() = name.trim().length in NameLeast..NameMost && words.trim().length >= WordsLeast
}

// The title a new discussion would be about, by its number and name on AniList, with the episode or chapter the person is at and the discussions it has.
internal class StartAbout(val show: Long, val name: String, val kind: Kind, val place: Double?, val known: List<Talk>)

// What starting a discussion shows: who it is posted as or null when nobody can, what is written, why it did not work, one there is about the same already, and the one that was started just now.
data class StartState(
    val me: TalkMe? = null,
    val can: Boolean = false,
    val place: Double? = null,
    val title: String = "",
    val open: Boolean = false,
    val draft: TalkDraft = TalkDraft(),
    val sending: Boolean = false,
    val problem: TrackerProblem? = null,
    val there: Talk? = null,
    val started: Talk? = null,
)

// Starts a discussion on AniList as the person signed in there. One about an episode or a chapter is only started when there is none about it yet.
class TalkStarting internal constructor(
    private val talks: Talks,
    private val scope: CoroutineScope,
    private val onStarted: suspend (Talk) -> Unit,
) {
    private val mutable = MutableStateFlow(StartState())
    val state: StateFlow<StartState> = mutable
    private var about: StartAbout? = null

    // What was begun for each title, so looking at another season loses nothing.
    private val kept = HashMap<Long, TalkDraft>()

    internal fun me(me: TalkMe?) = mutable.update { it.copy(me = me) }

    internal fun about(now: StartAbout?) {
        about = now
        val draft = now?.let { kept[it.show] } ?: TalkDraft()
        mutable.update {
            it.copy(
                can = now != null,
                place = now?.place,
                title = now?.name.orEmpty(),
                draft = draft,
                there = now?.takeIf { draft.name.isNotBlank() }?.let { title -> sameAs(draft.name, title.known) },
                problem = null,
            )
        }
    }

    fun onOpen() {
        val now = about ?: return
        val named = mutable.value.draft.name
            .isNotBlank()
        if (!named) {
            // Where there is one about the episode or chapter already, the whole title is what is left to talk about.
            val here = now.suggested(now.place)
            onName(if (sameAs(here, now.known) == null) here else now.suggested(null))
        }
        mutable.update { it.copy(open = true, problem = null) }
    }

    fun onClose() {
        if (!mutable.value.sending) mutable.update { it.copy(open = false, problem = null) }
    }

    // The name for the place the person is at, or for the whole title.
    internal fun suggested(whole: Boolean): String =
        about?.let { it.suggested(if (whole) null else it.place) }.orEmpty()

    fun onName(name: String) {
        val plain = name.replace('\n', ' ').take(NameMost)
        write { it.copy(name = plain) }
        mutable.update { it.copy(there = about?.known?.let { known -> sameAs(plain, known) }) }
    }

    fun onWords(words: String) = write { it.copy(words = words) }

    fun onSend() {
        val title = about ?: return
        val now = mutable.value
        if (now.sending || now.there != null || !now.draft.ready) return
        mutable.update { it.copy(sending = true, problem = null) }
        scope.launch {
            try {
                val name = now.draft.name.trim()
                val place = placeOf(name)
                // Somebody else may have started the same one since the page was read.
                val fresh = awaited { talks.of(title.show, place?.first ?: title.place, fresh = true) }.talks
                val there = sameAs(name, fresh)
                if (there != null) {
                    mutable.update { it.copy(there = there) }
                    return@launch
                }
                val started = talks.start(
                    name,
                    now.draft.words,
                    TalkPlace(title.parts(place != null), listOf(title.show)),
                )
                kept -= title.show
                mutable.update { it.copy(open = false, draft = TalkDraft(), started = started) }
                onStarted(started)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutable.update { it.copy(problem = TrackerProblem.from(error)) }
            } finally {
                mutable.update { it.copy(sending = false) }
            }
        }
    }

    // The started one was opened, so it opens only once.
    fun onOpened() = mutable.update { it.copy(started = null) }

    private fun write(change: (TalkDraft) -> TalkDraft) {
        val draft = change(mutable.value.draft)
        about?.let { kept[it.show] = draft }
        mutable.update { it.copy(draft = draft) }
    }
}

// The one about the same episode or chapter, or of the same name.
private fun sameAs(name: String, known: List<Talk>): Talk? {
    val at = placeOf(name)?.first
    return known.firstOrNull { talk ->
        val from = talk.from
        if (at != null && from != null) {
            at in from..(talk.to ?: from)
        } else {
            talk.title.trim().equals(name.trim(), ignoreCase = true)
        }
    }
}

// The name people on AniList give such a discussion, in the language of the site.
private fun StartAbout.suggested(place: Double?): String {
    val unit = if (kind == Kind.Anime) "Episode" else "Chapter"
    val before = if (place == null) "" else "[Spoilers] "
    val after = if (place == null) " - Discussion" else " - $unit ${place.numberText()} Discussion"
    return before + name.take(NameMost - before.length - after.length).trim() + after
}

private fun StartAbout.parts(release: Boolean): List<Long> {
    val own = when (kind) {
        Kind.Anime -> AnimePart
        Kind.Novel -> NovelPart
        else -> MangaPart
    }
    return if (release) listOf(own, ReleasePart) else listOf(own)
}
