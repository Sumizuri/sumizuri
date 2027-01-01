package com.sumizuri.app.feature.comments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sumizuri.app.core.quietly
import com.sumizuri.app.data.LocalAppContainer
import com.sumizuri.app.data.tracker.TrackerId
import com.sumizuri.app.data.tracker.TrackerProblem
import com.sumizuri.app.feature.talks.AniListStatus
import com.sumizuri.app.feature.talks.ChangeSheet
import com.sumizuri.app.feature.trackers.problemText
import com.sumizuri.app.shared.resources.Res
import com.sumizuri.app.shared.resources.comments_chapter_title
import com.sumizuri.app.shared.resources.comments_count
import com.sumizuri.app.shared.resources.comments_empty
import com.sumizuri.app.shared.resources.comments_hide_replies
import com.sumizuri.app.shared.resources.comments_load_more
import com.sumizuri.app.shared.resources.comments_missing_source
import com.sumizuri.app.shared.resources.comments_more_failed
import com.sumizuri.app.shared.resources.comments_more_replies
import com.sumizuri.app.shared.resources.comments_replies_failed
import com.sumizuri.app.shared.resources.comments_show_replies
import com.sumizuri.app.shared.resources.comments_title
import com.sumizuri.app.shared.resources.refresh
import com.sumizuri.app.shared.resources.talks_ahead
import com.sumizuri.app.shared.resources.talks_ahead_hint
import com.sumizuri.app.shared.resources.talks_open_site
import com.sumizuri.app.shared.resources.talks_show_anyway
import com.sumizuri.app.shared.resources.talks_started_by
import com.sumizuri.app.source.model.CommentSort
import com.sumizuri.app.source.model.SourceComment
import com.sumizuri.app.ui.kit.art.InkCircularProgressIndicator
import com.sumizuri.app.ui.kit.art.InkOutlinedButton
import com.sumizuri.app.ui.kit.card.AppCard
import com.sumizuri.app.ui.kit.card.Hairline
import com.sumizuri.app.ui.kit.chips.FilterTabs
import com.sumizuri.app.ui.kit.glass.NoticeHost
import com.sumizuri.app.ui.kit.page.HidingBarFrame
import com.sumizuri.app.ui.kit.page.LoadStatus
import com.sumizuri.app.ui.kit.page.LocalBottomClearance
import com.sumizuri.app.ui.kit.page.PageGutter
import com.sumizuri.app.ui.kit.page.PageList
import com.sumizuri.app.ui.kit.page.PageTopBar
import com.sumizuri.app.ui.kit.page.ReadableColumn
import com.sumizuri.app.ui.language.pluralStringResource
import com.sumizuri.app.ui.language.stringResource
import com.sumizuri.app.ui.text.whenText

// How many letters of the words a discussion began with show at first.
private const val OpeningLetters = 420

// How long the name of a discussion can be to show whole in the bar at the top of a phone.
private const val NameFits = 18

@Composable
fun CommentsRoute(target: CommentsTarget, onBack: () -> Unit, onSignIn: () -> Unit) {
    val container = LocalAppContainer.current
    val viewModel =
        viewModel(key = "comments_${target.sourceId}_${target.url}_${target.chapterUrl.orEmpty()}_${target.talk}") {
            CommentsViewModel(target, container.sources, container.manager, container.solver, container.talks)
        }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var shown by rememberSaveable(target.talk) { mutableStateOf(!target.ahead) }
    CommentsScreen(
        target.copy(chapterName = state.post.renamed ?: target.chapterName),
        state,
        shown,
        { shown = true },
        CommentCalls(
            onBack,
            viewModel::onSort,
            viewModel::onRefresh,
            viewModel::onSolve,
            viewModel::onMore,
            viewModel::onReplies,
            onSignIn,
        ),
        viewModel.posting?.takeIf { state.post.me != null },
    )
    state.post.draft?.let { draft -> viewModel.posting?.let { WriteSheet(state.post, draft, it) } }
    state.post.talk?.let { draft -> viewModel.posting?.let { ChangeSheet(state.post, draft, it) } }
    // A discussion the person deleted has no page any more.
    LaunchedEffect(state.post.gone) { if (state.post.gone) onBack() }
}

// What the page of comments can ask for.
private class CommentCalls(
    val onBack: () -> Unit,
    val onSort: (CommentSort) -> Unit,
    val onRefresh: () -> Unit,
    val onSolve: () -> Unit,
    val onMore: () -> Unit,
    val onReplies: (SourceComment) -> Unit,
    val onSignIn: () -> Unit,
)

// The comments of a title or a chapter as the site has them, with the order to read them in. More come as the end of the list comes into view, and each comment can open its replies.
@Composable
private fun CommentsScreen(
    target: CommentsTarget,
    state: CommentsState,
    shown: Boolean,
    onShow: () -> Unit,
    calls: CommentCalls,
    posting: CommentPosting?,
) {
    val uri = LocalUriHandler.current
    val notices = remember { SnackbarHostState() }
    val list = rememberLazyListState()
    // A comment the person just wrote is on top, so the page goes there once.
    val top = state.comments
        .firstOrNull()
        ?.key()
        ?.takeIf { it in state.post.new }
    var gone by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(top) {
        if (top == null || top == gone) return@LaunchedEffect
        gone = top
        list.animateScrollToItem(if (state.opening == null) 0 else 1)
    }
    state.post.notice?.let { problem ->
        val words = problemText(problem, TrackerId.AniList, signedIn = true)
        LaunchedEffect(problem) {
            notices.showSnackbar(words)
            posting?.onNoticed()
        }
    }
    ReadableColumn {
        HidingBarFrame(top = {
            Column {
                val names = if (target.talk != null) {
                    target.name
                } else {
                    listOfNotNull(target.name, target.chapterName).joinToString(" · ")
                }
                val count = state.total?.let { pluralStringResource(Res.plurals.comments_count, it, it) }
                PageTopBar(
                    when {
                        target.talk != null -> target.chapterName.orEmpty()
                        target.chapterUrl != null -> stringResource(Res.string.comments_chapter_title)
                        else -> stringResource(Res.string.comments_title)
                    },
                    subtitle = listOfNotNull(count, names).joinToString(" · "),
                    onBack = calls.onBack,
                ) {
                    state.address?.let { address ->
                        IconButton({ quietly { uri.openUri(address) } }) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(Res.string.talks_open_site))
                        }
                    }
                    IconButton(calls.onRefresh, enabled = !state.loading) {
                        Icon(Icons.Outlined.Refresh, stringResource(Res.string.refresh))
                    }
                }
                FilterTabs(
                    state.orders.map {
                        it to stringResource(sortLabel(it))
                    },
                    state.sort,
                    calls.onSort,
                    Modifier.padding(horizontal = PageGutter),
                )
            }
        }) {
            // The bar to write in, when there is something to answer and the person can.
            val writer = state.post.me?.takeIf { shown && !state.loading && state.error == null && !state.post.closed }
            val look = remember(posting, state.opening?.author, state.post.new) {
                ThreadLook(posting, state.opening?.author, state.post.new)
            }
            val clearance = LocalBottomClearance.current + if (writer != null) WriteBarRoom else 0.dp
            CompositionLocalProvider(LocalBottomClearance provides clearance) {
                PageList(Modifier.fillMaxSize(), state = list) {
                    when {
                        !shown -> item { AheadCard(target.chapterName.orEmpty(), onShow) }

                        state.missing -> item { Quiet(stringResource(Res.string.comments_missing_source)) }

                        target.talk != null && (state.loading || state.error != null) -> item {
                            AniListStatus(state.loading, state.error?.let(TrackerProblem::of), calls.onRefresh)
                        }

                        state.loading || state.error != null -> item {
                            LoadStatus(
                                state.loading,
                                state.error,
                                calls.onRefresh,
                                onSolve = if (state.challengeUrl !=
                                    null
                                ) {
                                    calls.onSolve
                                } else {
                                    null
                                },
                            )
                        }

                        else -> {
                            state.opening?.let { opening ->
                                item(key = "opening") { OpeningHead(target.chapterName.orEmpty(), opening, posting) }
                            }
                            if (target.talk != null &&
                                writer == null
                            ) {
                                item(key = "why") { CannotWrite(state.post, calls.onSignIn) }
                            }
                            if (state.comments.isEmpty()) item { Quiet(stringResource(Res.string.comments_empty)) }
                            items(state.comments, key = { it.key() }) { comment ->
                                CommentCard(
                                    comment,
                                    look,
                                    MoreReplies(
                                        state.replies[comment.id],
                                        state.canLoadReplies,
                                    ) { calls.onReplies(comment) },
                                )
                            }
                            if (!state.ended) item(key = "more") { MoreFooter(state, calls.onMore) }
                        }
                    }
                }
            }
            if (writer != null) {
                WriteBar(
                    writer,
                    state.post.unsent,
                    { posting?.onWrite() },
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = PageGutter)
                        .padding(bottom = LocalBottomClearance.current + 8.dp),
                )
            }
            NoticeHost(notices, Modifier.align(Alignment.BottomCenter).padding(bottom = clearance))
        }
    }
}

// Stands in front of a discussion about something the person did not get to yet, so nothing is given away by opening it.
@Composable
private fun AheadCard(name: String, onShow: () -> Unit) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.talks_ahead, name), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(Res.string.talks_ahead_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            InkOutlinedButton(onShow) { Text(stringResource(Res.string.talks_show_anyway)) }
        }
    }
}

// How a discussion began, as the head of the page and not as one more comment: who started it, its whole name when the bar at the top may cut it, and the words, bigger than those of a comment. A long one shows its start, with the rest behind a button.
@Composable
private fun OpeningHead(name: String, opening: SourceComment, posting: CommentPosting?) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (name.length > NameFits) {
            Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Face(opening.avatarUrl, 26.dp)
            Text(
                listOfNotNull(
                    stringResource(Res.string.talks_started_by, opening.author),
                    opening.postedAt?.let { whenText(it) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MarkedWords(opening, OpeningLetters, MaterialTheme.typography.bodyLarge)
        opening.post?.takeIf { posting != null }?.let { post ->
            posting?.let {
                PostRow(
                    opening,
                    post,
                    it,
                    opening = true,
                )
            }
        }
        Hairline(Modifier.padding(bottom = 6.dp))
    }
}

// The end of what is read so far. Coming into view asks for the next page, and when that fails a button asks again.
@Composable
private fun MoreFooter(state: CommentsState, onMore: () -> Unit) {
    LaunchedEffect(state.comments.size) { onMore() }
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        when {
            state.loadingMore -> InkCircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)

            state.moreError != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(Res.string.comments_more_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onMore) { Text(stringResource(Res.string.comments_load_more)) }
            }

            else -> TextButton(onMore) { Text(stringResource(Res.string.comments_load_more)) }
        }
    }
}
