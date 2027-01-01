package com.sumizuri.app.feature.talks

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import com.sumizuri.app.core.quietly
import com.sumizuri.app.data.anilist.Talk
import com.sumizuri.app.data.anilist.TalkMe
import com.sumizuri.app.data.model.Kind
import com.sumizuri.app.data.tracker.TrackerId
import com.sumizuri.app.data.tracker.TrackerProblem
import com.sumizuri.app.feature.comments.CommentPosting
import com.sumizuri.app.feature.comments.PostState
import com.sumizuri.app.feature.comments.SendRow
import com.sumizuri.app.feature.comments.WordsField
import com.sumizuri.app.feature.trackers.ProblemLine
import com.sumizuri.app.shared.resources.Res
import com.sumizuri.app.shared.resources.comments_count
import com.sumizuri.app.shared.resources.talks_about_all
import com.sumizuri.app.shared.resources.talks_change_title
import com.sumizuri.app.shared.resources.talks_name
import com.sumizuri.app.shared.resources.talks_save
import com.sumizuri.app.shared.resources.talks_send
import com.sumizuri.app.shared.resources.talks_start
import com.sumizuri.app.shared.resources.talks_start_ask
import com.sumizuri.app.shared.resources.talks_start_hint
import com.sumizuri.app.shared.resources.talks_start_public
import com.sumizuri.app.shared.resources.talks_start_short
import com.sumizuri.app.shared.resources.talks_there
import com.sumizuri.app.ui.kit.card.CardPlace
import com.sumizuri.app.ui.kit.card.ListChevron
import com.sumizuri.app.ui.kit.card.cardRow
import com.sumizuri.app.ui.kit.chips.ChipRow
import com.sumizuri.app.ui.kit.chips.SoftChip
import com.sumizuri.app.ui.kit.dialog.ConfirmDialog
import com.sumizuri.app.ui.kit.input.AppTextField
import com.sumizuri.app.ui.kit.page.AppSheet
import com.sumizuri.app.ui.kit.setting.SettingRow
import com.sumizuri.app.ui.kit.text.NoteText
import com.sumizuri.app.ui.language.pluralStringResource
import com.sumizuri.app.ui.language.stringResource
import com.sumizuri.app.ui.text.numberedUnit

// Where a discussion is started: about the episode or chapter the person is at or about the whole title, its name, and the first words. When there is one about the same already it is offered instead, and posting asks once more, as everyone can see it.
@Composable
internal fun StartSheet(state: StartState, starting: TalkStarting, kind: Kind, onOpen: (Talk) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    val about = state.place?.let { numberedUnit(kind, it) }
    AppSheet(starting::onClose, title = stringResource(Res.string.talks_start)) {
        if (about != null) {
            val whole = starting.suggested(whole = true)
            val here = starting.suggested(whole = false)
            ChipRow {
                SoftChip(state.draft.name == here, { starting.onName(here) }, { Text(about) })
                SoftChip(state.draft.name == whole, { starting.onName(whole) }, {
                    Text(stringResource(Res.string.talks_about_all))
                })
            }
        }
        TalkFields(
            "start",
            state.draft,
            state.me,
            state.problem,
            { starting.onName(it.name) },
            { starting.onWords(it.words) },
            { if (state.draft.ready && state.there == null) asking = true },
        )
        state.there?.let { talk ->
            SettingRow(
                stringResource(Res.string.talks_there),
                Modifier.cardRow(CardPlace(0, 1)),
                subtitle = talk.title + " · " +
                    pluralStringResource(Res.plurals.comments_count, talk.replies, talk.replies),
                leading = { Badge(Icons.Outlined.Forum) },
                trailing = { ListChevron() },
                onClick = {
                    starting.onClose()
                    onOpen(talk)
                },
            )
        }
        SendRow(
            state.me,
            state.sending,
            state.draft.ready && state.there == null,
            stringResource(Res.string.talks_send),
        ) { asking = true }
        Spacer(Modifier.size(2.dp))
    }
    if (asking) {
        ConfirmDialog(
            stringResource(Res.string.talks_start_ask),
            stringResource(
                Res.string.talks_start_public,
                state.draft.name.trim(),
                state.title,
                state.me?.name.orEmpty(),
            ),
            stringResource(Res.string.talks_send),
            {
                asking = false
                starting.onSend()
            },
            { asking = false },
        )
    }
}

// Where the person changes a discussion they started.
@Composable
internal fun ChangeSheet(post: PostState, draft: TalkDraft, posting: CommentPosting) {
    val same = draft.name.trim() == post.own?.title && draft.words.trim() == post.own.words.trim()
    AppSheet(posting::onCloseTalk, title = stringResource(Res.string.talks_change_title)) {
        TalkFields(
            "change",
            draft,
            post.me,
            post.problem,
            posting::onTalk,
            posting::onTalk,
            { if (!same) posting.onSendTalk() },
        )
        SendRow(
            post.me,
            post.sending,
            draft.ready && !same,
            stringResource(Res.string.talks_save),
            posting::onSendTalk,
        )
        Spacer(Modifier.size(2.dp))
    }
}

// The name and the words of a discussion, and why it could not be posted.
@Composable
private fun TalkFields(
    key: String,
    draft: TalkDraft,
    me: TalkMe?,
    problem: TrackerProblem?,
    onName: (TalkDraft) -> Unit,
    onWords: (TalkDraft) -> Unit,
    onSend: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    AppTextField(
        draft.name,
        { onName(draft.copy(name = it.replace('\n', ' ').take(NameMost))) },
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(Res.string.talks_name)) },
        maxLines = 3,
    )
    WordsField(
        key,
        draft.words,
        stringResource(Res.string.talks_start_hint),
        me,
        focus,
        { onWords(draft.copy(words = it)) },
        onSend,
    )
    val short = draft.words.isNotBlank() && draft.words.trim().length < WordsLeast
    if (short) NoteText(stringResource(Res.string.talks_start_short, WordsLeast))
    problem?.let { ProblemLine(it, TrackerId.AniList) }
    LaunchedEffect(key) { quietly { focus.requestFocus() } }
}
