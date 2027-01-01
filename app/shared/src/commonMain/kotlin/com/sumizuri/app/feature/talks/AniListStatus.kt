package com.sumizuri.app.feature.talks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sumizuri.app.data.anilist.AniListPace
import com.sumizuri.app.data.tracker.TrackerId
import com.sumizuri.app.data.tracker.TrackerProblem
import com.sumizuri.app.feature.trackers.problemText
import com.sumizuri.app.shared.resources.Res
import com.sumizuri.app.shared.resources.talks_wait
import com.sumizuri.app.ui.kit.page.LoadStatus
import org.jetbrains.compose.resources.stringResource

// What a page of AniList shows while it loads or when it failed. While AniList lets the app ask nothing more this minute, it says how long that still takes.
@Composable
internal fun AniListStatus(loading: Boolean, problem: TrackerProblem?, onRetry: () -> Unit) {
    val waits by AniListPace.waits.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        LoadStatus(loading, problem?.let { problemText(it, TrackerId.AniList) }, onRetry)
        waits?.takeIf { loading }?.let { seconds ->
            Text(
                stringResource(Res.string.talks_wait, seconds),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
