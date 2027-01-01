package com.sumizuri.app.feature.talks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sumizuri.app.core.quietly
import com.sumizuri.app.data.LocalAppContainer
import com.sumizuri.app.data.anilist.Talk
import com.sumizuri.app.data.model.Kind
import com.sumizuri.app.data.text.numberText
import com.sumizuri.app.feature.comments.CommentsTarget
import com.sumizuri.app.feature.comments.WriteBar
import com.sumizuri.app.feature.comments.WriteBarRoom
import com.sumizuri.app.feature.title.chapter.seasonTitle
import com.sumizuri.app.shared.resources.Res
import com.sumizuri.app.shared.resources.comments_count
import com.sumizuri.app.shared.resources.refresh
import com.sumizuri.app.shared.resources.talks_ahead_read
import com.sumizuri.app.shared.resources.talks_ahead_watch
import com.sumizuri.app.shared.resources.talks_chapters
import com.sumizuri.app.shared.resources.talks_episodes
import com.sumizuri.app.shared.resources.talks_from_anilist
import com.sumizuri.app.shared.resources.talks_here_read
import com.sumizuri.app.shared.resources.talks_here_watch
import com.sumizuri.app.shared.resources.talks_none
import com.sumizuri.app.shared.resources.talks_none_hides
import com.sumizuri.app.shared.resources.talks_older
import com.sumizuri.app.shared.resources.talks_open_site
import com.sumizuri.app.shared.resources.talks_other
import com.sumizuri.app.shared.resources.talks_other_hint
import com.sumizuri.app.shared.resources.talks_pick_title
import com.sumizuri.app.shared.resources.talks_reached
import com.sumizuri.app.shared.resources.talks_source_comments
import com.sumizuri.app.shared.resources.talks_start
import com.sumizuri.app.shared.resources.talks_title
import com.sumizuri.app.shared.resources.talks_unknown
import com.sumizuri.app.shared.resources.talks_unknown_hides
import com.sumizuri.app.ui.kit.card.AppSectionLabel
import com.sumizuri.app.ui.kit.card.CardPlace
import com.sumizuri.app.ui.kit.card.ListChevron
import com.sumizuri.app.ui.kit.card.cardRow
import com.sumizuri.app.ui.kit.chips.ChipRow
import com.sumizuri.app.ui.kit.chips.SoftChip
import com.sumizuri.app.ui.kit.input.ActionButton
import com.sumizuri.app.ui.kit.page.HidingBarFrame
import com.sumizuri.app.ui.kit.page.LocalBottomClearance
import com.sumizuri.app.ui.kit.page.PageGutter
import com.sumizuri.app.ui.kit.page.PageList
import com.sumizuri.app.ui.kit.page.PageTopBar
import com.sumizuri.app.ui.kit.page.ReadableColumn
import com.sumizuri.app.ui.kit.setting.SettingRow
import com.sumizuri.app.ui.kit.text.NoteText
import com.sumizuri.app.ui.language.pluralStringResource
import com.sumizuri.app.ui.language.stringResource
import com.sumizuri.app.ui.text.numberedUnit
import com.sumizuri.app.ui.text.whenText

// How many of the ones behind the person show before the rest are folded away.
private const val FirstReached = 5

// The page of the discussions about a title on AniList.
@Composable
fun TalksRoute(target: TalksTarget, onBack: () -> Unit, onOpen: (CommentsTarget) -> Unit) {
    val container = LocalAppContainer.current
    val viewModel = viewModel(key = "talks_${target.titleId}_${target.name}_${target.chapterId}") {
        TalksViewModel(
            target,
            container.database,
            container.library,
            container.aniList,
            container.talkEntries,
            container.talks,
            container.talksMissing,
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val starting = viewModel.starting
    val start by starting.state.collectAsStateWithLifecycle()
    val kind = Kind.fromCode(target.kind)
    val picking = viewModel.picking
    val pick by picking.state.collectAsStateWithLifecycle()
    TalksScreen(
        target,
        state,
        start,
        pick,
        picking,
        starting::onOpen,
        onBack,
        viewModel::onRefresh,
        viewModel::onSeason,
        onOpen,
    )
    if (pick.open) PickSheet(pick, picking)
    if (start.open) {
        StartSheet(start, starting, kind) { talk ->
            onOpen(target.comments(talk, talk.title, ahead = (talk.to ?: 0.0) > (start.place ?: 0.0)))
        }
    }
    start.started?.let { talk ->
        val name = talkName(talk, kind)
        LaunchedEffect(talk.id) {
            starting.onOpened()
            onOpen(target.comments(talk, name))
        }
    }
}

// The page of one of the discussions.
private fun TalksTarget.comments(talk: Talk, shown: String, ahead: Boolean = false) =
    CommentsTarget("", "", name, chapterName = shown, talk = talk.id, ahead = ahead)

// The ones up to where the person is come first. Those ahead of them are folded away, and what people say about the whole title comes last.
@Composable
private fun TalksScreen(
    target: TalksTarget,
    state: TalksState,
    start: StartState,
    pick: PickState,
    picking: TalkPicking,
    onStart: () -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSeason: (String) -> Unit,
    onOpen: (CommentsTarget) -> Unit,
) {
    val kind = Kind.fromCode(target.kind)
    val anime = kind == Kind.Anime
    var aheadOpen by rememberSaveable(state.season) { mutableStateOf(false) }
    var olderOpen by rememberSaveable(state.season) { mutableStateOf(false) }
    val open = { talk: Talk, name: String, ahead: Boolean ->
        onOpen(target.comments(talk, name, ahead))
    }
    ReadableColumn {
        HidingBarFrame(top = {
            Column {
                PageTopBar(
                    stringResource(Res.string.talks_title),
                    subtitle = "${target.name} · ${stringResource(Res.string.talks_from_anilist)}",
                    onBack = onBack,
                ) {
                    IconButton(onRefresh, enabled = !state.loading) {
                        Icon(Icons.Outlined.Refresh, stringResource(Res.string.refresh))
                    }
                }
                if (state.seasons.isNotEmpty()) {
                    ChipRow(Modifier.padding(horizontal = PageGutter)) {
                        for (season in state.seasons) {
                            SoftChip(season.key == state.season, { onSeason(season.key) }, {
                                Text(seasonTitle(season.key, season.name, false))
                            })
                        }
                    }
                }
            }
        }) {
            // The bar to start one in, which takes room from the end of the list.
            val writer = start.me?.takeIf { start.can }
            val clearance = LocalBottomClearance.current + if (writer != null) WriteBarRoom else 0.dp
            CompositionLocalProvider(LocalBottomClearance provides clearance) {
                PageList(Modifier.fillMaxSize(), gap = 0.dp) {
                    // The comments of the source stand first, and need nothing of AniList.
                    target.source?.let { source ->
                        item {
                            SettingRow(
                                stringResource(Res.string.talks_source_comments),
                                Modifier.padding(top = 12.dp).cardRow(CardPlace(0, 1)),
                                leading = { Badge(Icons.AutoMirrored.Outlined.Comment) },
                                trailing = { ListChevron() },
                                onClick = { onOpen(source) },
                            )
                        }
                    }
                    if (state.loading || state.error != null) {
                        item { AniListStatus(state.loading, state.error, onRefresh) }
                        return@PageList
                    }
                    if (state.asks) {
                        item { AskTitle(pick, picking, state.unknown, hides = state.whole && start.me == null) }
                        return@PageList
                    }
                    state.entry?.let { entry ->
                        item(key = "entry") { CurrentTitle(entry, picking::onOpen, Modifier.padding(top = 12.dp)) }
                    }
                    if (state.empty) item { NobodyTalks(state, start.me == null) }
                    if (state.here.isNotEmpty()) {
                        item { AppSectionLabel(if (anime) Res.string.talks_here_watch else Res.string.talks_here_read) }
                        talkRows(
                            state.here,
                            kind,
                            Icons.AutoMirrored.Outlined.Comment,
                        ) { talk, name -> open(talk, name, false) }
                    }
                    if (state.reached.isNotEmpty()) {
                        item { AppSectionLabel(Res.string.talks_reached) }
                        // A long title has hundreds, which would hide what comes under them.
                        val folded = !olderOpen && state.reached.size > FirstReached + 1
                        val shown = if (folded) state.reached.take(FirstReached) else state.reached
                        talkRows(shown, kind, Icons.AutoMirrored.Outlined.Comment, more = folded) { talk, name ->
                            open(talk, name, false)
                        }
                        if (folded) {
                            item(key = "older") {
                                SettingRow(
                                    stringResource(Res.string.talks_older),
                                    Modifier.cardRow(CardPlace(FirstReached, FirstReached + 1)),
                                    leading = { Badge(Icons.Outlined.ExpandMore) },
                                    trailing = { Count(state.reached.size - FirstReached) },
                                    onClick = { olderOpen = true },
                                )
                            }
                        }
                    }
                    if (state.ahead.isNotEmpty()) {
                        item(key = "ahead") {
                            SettingRow(
                                stringResource(
                                    if (anime) Res.string.talks_ahead_watch else Res.string.talks_ahead_read,
                                ),
                                Modifier.padding(top = 20.dp).cardRow(CardPlace(0, if (aheadOpen) 2 else 1)),
                                leading = { Badge(Icons.Outlined.VisibilityOff) },
                                trailing = {
                                    Count(state.ahead.size)
                                    Icon(if (aheadOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                                },
                                onClick = { aheadOpen = !aheadOpen },
                            )
                        }
                        if (aheadOpen) {
                            talkRows(state.ahead, kind, Icons.Outlined.VisibilityOff, under = true) { talk, name ->
                                open(talk, name, true)
                            }
                        }
                    }
                    if (state.others.isNotEmpty()) {
                        item { AppSectionLabel(Res.string.talks_other) }
                        talkRows(state.others, kind, Icons.Outlined.Forum) { talk, name -> open(talk, name, false) }
                        item { NoteText(stringResource(Res.string.talks_other_hint), Modifier.padding(top = 10.dp)) }
                    }
                }
            }
            if (writer != null) {
                WriteBar(
                    writer,
                    start.draft.words,
                    onStart,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = PageGutter)
                        .padding(bottom = LocalBottomClearance.current + 8.dp),
                    asks = stringResource(Res.string.talks_start),
                )
            }
        }
    }
}

// What the page says when nobody talks about the title.
@Composable
private fun NobodyTalks(state: TalksState, hides: Boolean) {
    val uri = LocalUriHandler.current
    Column(Modifier.padding(top = 10.dp)) {
        NoteText(stringResource(Res.string.talks_none))
        // Someone who can start one keeps the button.
        if (state.whole && hides) NoteText(stringResource(Res.string.talks_none_hides))
        state.address?.let { address ->
            ActionButton(Res.string.talks_open_site, { quietly { uri.openUri(address) } })
        }
    }
}

// The rows of one group. Under says that a row of its own already stands on top of them, and more that one follows them.
private fun LazyListScope.talkRows(
    talks: List<Talk>,
    kind: Kind,
    icon: ImageVector,
    under: Boolean = false,
    more: Boolean = false,
    onOpen: (Talk, String) -> Unit,
) = itemsIndexed(talks, key = { _, talk -> talk.id }) { index, talk ->
    val name = talkName(talk, kind)
    val facts = listOf(pluralStringResource(Res.plurals.comments_count, talk.replies, talk.replies), whenText(talk.at))
    val extra = if (under) 1 else 0
    SettingRow(
        name,
        Modifier.cardRow(CardPlace(index + extra, talks.size + extra + if (more) 1 else 0)),
        subtitle = facts.joinToString(" · "),
        leading = { Badge(icon) },
        trailing = { ListChevron() },
        onClick = { onOpen(talk, name) },
    )
}

@Composable
private fun Count(many: Int) = Text(
    many.toString(),
    style = MaterialTheme.typography.labelLarge,
    color = MaterialTheme.colorScheme.outline,
)

@Composable
internal fun Badge(icon: ImageVector) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

// A discussion by the episodes or chapters it is about, or by its own title.
@Composable
private fun talkName(talk: Talk, kind: Kind): String {
    val from = talk.from ?: return talk.title
    val to = talk.to ?: from
    if (to == from) return numberedUnit(kind, from)
    val words = if (kind == Kind.Anime) Res.string.talks_episodes else Res.string.talks_chapters
    return stringResource(words, from.numberText(), to.numberText())
}
