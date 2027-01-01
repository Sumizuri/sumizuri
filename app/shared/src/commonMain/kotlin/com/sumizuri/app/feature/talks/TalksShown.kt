package com.sumizuri.app.feature.talks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sumizuri.app.data.AppContainer
import com.sumizuri.app.data.LocalAppContainer
import com.sumizuri.app.data.anilist.TalkGap
import com.sumizuri.app.data.anilist.quietLookup
import com.sumizuri.app.data.model.Kind
import com.sumizuri.app.data.tracker.ShowSeasons
import com.sumizuri.app.data.tracker.TrackerAccount
import com.sumizuri.app.data.tracker.TrackerId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlin.time.Duration.Companion.seconds

// Whether the ways to the discussions of a title show. They only do for someone signed in to a tracker, whichever it is, A title nobody talks about or AniList is not known to have shows them only for someone signed in to AniList, who can look for it and start a discussion.
@Composable
internal fun talksShown(titleId: Long, name: String, kind: Kind): Boolean {
    val container = LocalAppContainer.current
    val shown by remember(container, titleId, name, kind) {
        combine(container.trackers.signedIn, container.talksMissing.of(titleId, name, kind)) { signedIn, gap ->
            when (gap) {
                null -> signedIn.isNotEmpty()
                else -> signedIn.canStart()
            }
        }
    }.collectAsStateWithLifecycle(false)
    return shown
}

// Whether the person can write on AniList, which a login that ended cannot.
private fun Map<TrackerId, TrackerAccount>.canStart() = this[TrackerId.AniList]?.ended == false

// Looks once whether anybody talks about the title while its page is open, so the button goes before a person opens an empty page. Someone who only passes by asks nothing.
@Composable
internal fun TalksCheck(titleId: Long, name: String, kind: Kind) {
    val container = LocalAppContainer.current
    LaunchedEffect(container, titleId, name, kind) {
        delay(1.seconds)
        quietLookup("whether anybody talks about a title") { checkTalks(container, titleId, name, kind) }
    }
}

// A show with seasons is left out, as each season has discussions of its own.
private suspend fun checkTalks(container: AppContainer, titleId: Long, name: String, kind: Kind) {
    val db = container.database
    if (!container.talksMissing.needsLook(name, kind)) return
    if (ShowSeasons.of(db.trackerLinks().seasonsOf(titleId)) != null) return
    val links = db.trackerLinks().ofTitles(listOf(titleId))
    val title = container.library.title(titleId).first()
    val match = matchOf(container.talkEntries, container.aniList, links, name, namesOf(title, name), kind)
    val show = match.show
    when {
        // One that may be several is asked about on the page of the discussions.
        show == null -> if (match.choices.isNullOrEmpty()) container.talksMissing.remember(name, kind)

        // Someone who can start a discussion keeps the button, so there is nothing to ask.
        container.trackers.signedIn
            .first()
            .canStart() -> Unit

        !container.talks.any(show) -> container.talksMissing.rememberEmpty(name, kind, show)
    }
    container.talksMissing.looked(name, kind)
}
