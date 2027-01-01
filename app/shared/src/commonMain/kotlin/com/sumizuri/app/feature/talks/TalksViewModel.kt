package com.sumizuri.app.feature.talks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sumizuri.app.data.anilist.AniListLookup
import com.sumizuri.app.data.anilist.Talk
import com.sumizuri.app.data.anilist.TalkEntries
import com.sumizuri.app.data.anilist.TalkEntry
import com.sumizuri.app.data.anilist.Talks
import com.sumizuri.app.data.anilist.TalksMissing
import com.sumizuri.app.data.anilist.awaited
import com.sumizuri.app.data.db.AppDatabase
import com.sumizuri.app.data.db.chapter.ChapterEntity
import com.sumizuri.app.data.library.LibraryRepository
import com.sumizuri.app.data.model.Kind
import com.sumizuri.app.data.model.Title
import com.sumizuri.app.data.tracker.ShowSeason
import com.sumizuri.app.data.tracker.ShowSeasons
import com.sumizuri.app.data.tracker.TrackerProblem
import com.sumizuri.app.feature.comments.CommentsTarget
import com.sumizuri.app.feature.title.chapter.seasonLookupNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// The title the discussions are about. One that is not saved has no id, and is then known by its name alone.
data class TalksTarget(
    val titleId: Long,
    val name: String,
    val kind: Int,
    // The episode or chapter the page is opened from, whose discussion then comes first.
    val chapterId: Long? = null,
    // The comments its source has, offered beside the discussions.
    val source: CommentsTarget? = null,
)

// The discussions of a title. Those about episodes or chapters are split by how far the person is, the last one they got to first, so nothing ahead of them stands in the way.
data class TalksState(
    val loading: Boolean = true,
    val error: TrackerProblem? = null,
    // Whether AniList has no title of this name.
    val unknown: Boolean = false,
    // The seasons of a show that has several, each with discussions of its own, and the one shown.
    val seasons: List<ShowSeason> = emptyList(),
    val season: String? = null,
    val here: List<Talk> = emptyList(),
    val reached: List<Talk> = emptyList(),
    val ahead: List<Talk> = emptyList(),
    val others: List<Talk> = emptyList(),
    // The name AniList has for the title, and its page there.
    val found: String? = null,
    val address: String? = null,
    val entry: TalkEntry? = null,
    // Whether the person has to say which title on AniList it is, as its name does not tell.
    val asks: Boolean = false,
    // Whether the page belongs to a whole title and not to one of its seasons.
    val whole: Boolean = false,
) {
    val empty: Boolean
        get() = !loading && error == null && here.isEmpty() && reached.isEmpty() && ahead.isEmpty() && others.isEmpty()
}

// How many discussions that are about no episode are shown, the ones most people wrote in.
private const val MostOthers = 20

// The discussions of one entry on AniList as they were read, with the episode or chapter the page is about and how far the person got.
private data class Read(
    val show: Long,
    val name: String?,
    val address: String?,
    val entry: TalkEntry?,
    val talks: List<Talk>,
    val at: Double?,
    val reached: Double?,
    val whole: Boolean,
)

// Finds the title on AniList, by the tracker it is linked to or by its name, and reads its discussions, one season at a time.
class TalksViewModel(
    private val target: TalksTarget,
    private val db: AppDatabase,
    private val library: LibraryRepository,
    private val aniList: AniListLookup,
    private val entries: TalkEntries,
    private val talks: Talks,
    private val missing: TalksMissing,
) : ViewModel() {
    private val mutable = MutableStateFlow(TalksState())
    val state: StateFlow<TalksState> = mutable
    private var job: Job? = null

    // What was read last, from which the page is put together again when a discussion is added or changed.
    private var last: Read? = null

    // The link of the title the page was read for, which a pick is kept with.
    private var linked: Long? = null

    val picking = TalkPicking(entries, Kind.fromCode(target.kind), viewModelScope) { show ->
        val kind = Kind.fromCode(target.kind)
        entries.pick(target.name, kind, mutable.value.season, linked, show)
        missing.forgetEmpty(target.name, kind)
        load(mutable.value.season)
    }

    val starting = TalkStarting(talks, viewModelScope) { talk ->
        last?.let { show(it.copy(talks = it.talks + talk)) }
        missing.forgetEmpty(target.name, Kind.fromCode(target.kind))
    }

    init {
        load(null)
        viewModelScope.launch { talks.signedIn.collect { starting.me(talks.who()) } }
        viewModelScope.launch {
            talks.changes.collect { change ->
                val now = last?.takeIf { read -> read.talks.any { it.id == change.id } } ?: return@collect
                show(now.copy(talks = now.talks.mapNotNull { if (it.id == change.id) change.talk else it }))
            }
        }
    }

    fun onSeason(key: String) = load(key)

    fun onRefresh() = load(mutable.value.season, fresh = true)

    private fun load(picked: String?, fresh: Boolean = false) {
        job?.cancel()
        last = null
        starting.about(null)
        job = viewModelScope.launch {
            mutable.update { TalksState(seasons = it.seasons, season = picked ?: it.season) }
            try {
                awaited { read(picked, fresh) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutable.update { it.copy(loading = false, error = TrackerProblem.from(error)) }
            }
        }
    }

    private suspend fun read(picked: String?, fresh: Boolean) {
        val kind = Kind.fromCode(target.kind)
        val shows = ShowSeasons.of(db.trackerLinks().seasonsOf(target.titleId))
        val rows = db.chapters().allOf(target.titleId)
        val open = rows.firstOrNull { it.id == target.chapterId }
        // Episodes with no season are kept as the first one.
        val own = open?.let { shows?.find(it.season ?: "1") }
        val season = shows?.let { it.find(picked) ?: own ?: it.latest }
        mutable.update { it.copy(seasons = shows?.list.orEmpty(), season = season?.key) }
        // The place the page is opened from counts as reached, unless another season is looked at.
        val at = open?.takeIf { season?.key == own?.key }?.number?.let { season?.within(it) ?: it }
        val read = if (season != null) season.read else highestRead(rows)
        val reached = listOfNotNull(at, read).maxOrNull()
        val (called, match) = findShow(kind, shows, season, rows)
        linked = match.linked
        picking.about(called, match.choices, match.show)
        val show = match.show
        // A name that fits none or several is settled by the person.
        if (show == null) {
            val unknown = match.choices.isNullOrEmpty()
            // A season that is not found says nothing about the rest of the show.
            if (season == null && unknown) missing.remember(target.name, kind)
            mutable.update { it.copy(loading = false, unknown = unknown, asks = true, whole = season == null) }
            return
        }
        missing.forget(target.name, kind)
        val found = talks.of(show, at ?: reached, fresh)
        // One season nobody talks about says nothing about the others.
        if (season == null) {
            if (found.talks.isEmpty()) {
                missing.rememberEmpty(target.name, kind, show)
            } else {
                missing.forgetEmpty(target.name, kind)
            }
        }
        show(Read(show, found.name, found.address, found.entry, found.talks, at, reached, whole = season == null))
    }

    // Splits the discussions by how far the person is.
    private fun show(read: Read) {
        last = read
        val at = read.at
        val reached = read.reached
        starting.about(
            StartAbout(read.show, read.name ?: target.name, Kind.fromCode(target.kind), at ?: reached, read.talks),
        )
        val (here, rest) = read.talks.partition { at != null && it.from != null && at in it.from..(it.to ?: it.from) }
        val (placed, others) = rest.partition { it.from != null }
        val (behind, ahead) = placed.partition { (it.to ?: 0.0) <= (reached ?: 0.0) }
        mutable.update {
            it.copy(
                loading = false,
                here = here.sortedByDescending { talk -> talk.replies },
                reached = behind.sortedWith(
                    compareByDescending<Talk> { talk -> talk.to }.thenByDescending { talk -> talk.replies },
                ),
                ahead = ahead.sortedWith(
                    compareBy<Talk> { talk -> talk.from }.thenByDescending { talk -> talk.replies },
                ),
                others = others.sortedByDescending { talk -> talk.replies }.take(MostOthers),
                found = read.name,
                address = read.address,
                entry = read.entry,
                whole = read.whole,
            )
        }
    }

    private suspend fun highestRead(rows: List<ChapterEntity>): Double? {
        val read = rows
            .map { it.id }
            .chunked(500)
            .flatMap { db.progress().readAmong(it) }
            .toHashSet()
        return rows.filter { it.id in read }.maxOfOrNull { it.number }
    }

    // The name the title is looked for by, and the show it is on AniList. Each season is a show of its own there, and is found by its own link or name.
    private suspend fun findShow(
        kind: Kind,
        shows: ShowSeasons?,
        season: ShowSeason?,
        rows: List<ChapterEntity>,
    ): Pair<String, TalkMatch> {
        val links = db.trackerLinks().ofTitles(listOf(target.titleId))
        val title = library.title(target.titleId).first()
        val name = title?.savedName ?: target.name
        if (shows != null && season != null) {
            val called = seasonLookupNames(name, rows.map { it.season to it.seasonName })[season.key] ?: name
            val own = links.filter { shows.keyOf(it) == season.key }
            return called to matchOf(entries, aniList, own, target.name, listOf(called), kind, season.key)
        }
        return name to matchOf(entries, aniList, links, target.name, namesOf(title, target.name), kind)
    }
}

// Every name a title is known by, the one it was saved with first.
internal fun namesOf(title: Title?, shownName: String): List<String> =
    (listOf(title?.savedName ?: shownName, shownName) + title?.altNames.orEmpty().map { it.name }).distinct()
