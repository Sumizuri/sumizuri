package com.sumizuri.app.feature.comments

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sumizuri.app.core.quietly
import com.sumizuri.app.data.anilist.TalkPiece
import com.sumizuri.app.data.anilist.spoilerParts
import com.sumizuri.app.data.anilist.talkPieces
import com.sumizuri.app.data.tracker.TrackerId
import com.sumizuri.app.feature.trackers.ProblemLine
import com.sumizuri.app.shared.resources.Res
import com.sumizuri.app.shared.resources.talks_edit_title
import com.sumizuri.app.shared.resources.talks_reply_hint
import com.sumizuri.app.shared.resources.talks_reply_title
import com.sumizuri.app.shared.resources.talks_save
import com.sumizuri.app.shared.resources.talks_send
import com.sumizuri.app.shared.resources.talks_write
import com.sumizuri.app.shared.resources.talks_write_hint
import com.sumizuri.app.ui.kit.page.AppSheet
import com.sumizuri.app.ui.language.stringResource

// Where a comment is written: what it answers, the words, a button that hides a part as a spoiler, and how it will look. It says under which name everyone will see it. Closing it keeps the words for the next time.
@Composable
internal fun WriteSheet(post: PostState, draft: Draft, posting: CommentPosting) {
    val about = draft.about
    val title = when (draft.kind) {
        Draft.Kind.New -> stringResource(Res.string.talks_write)
        Draft.Kind.Reply -> stringResource(Res.string.talks_reply_title, about?.author.orEmpty())
        Draft.Kind.Edit -> stringResource(Res.string.talks_edit_title)
    }
    val focus = remember { FocusRequester() }
    val same = draft.kind == Draft.Kind.Edit && draft.words.trim() == about?.post?.words?.trim()
    val ready = !post.sending && !same && draft.words.isNotBlank()
    AppSheet(posting::onClose, title = title) {
        // A comment that is only a picture or a spoiler has nothing to quote.
        val quote = remember(about?.text) { about?.text?.let(::shownWords).orEmpty() }
        if (draft.kind == Draft.Kind.Reply && quote.isNotEmpty()) {
            Text(
                quote,
                Modifier.quoted(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val reply = draft.kind == Draft.Kind.Reply
        WordsField(
            draft.key,
            draft.words,
            stringResource(if (reply) Res.string.talks_reply_hint else Res.string.talks_write_hint),
            post.me,
            focus,
            posting::onWords,
            { if (ready) posting.onSend() },
        )
        post.problem?.let { ProblemLine(it, TrackerId.AniList) }
        val edits = draft.kind == Draft.Kind.Edit
        SendRow(
            post.me,
            post.sending,
            ready,
            stringResource(if (edits) Res.string.talks_save else Res.string.talks_send),
            posting::onSend,
        )
        Spacer(Modifier.size(2.dp))
    }
    LaunchedEffect(draft.key) { quietly { focus.requestFocus() } }
}

// A line down the left side, as beside a quote.
private fun Modifier.quoted(ink: Color) = drawBehind {
    val x = 1.5.dp.toPx()
    drawLine(ink, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx(), StrokeCap.Round)
}.padding(start = 12.dp)

// The plain words of a comment without its pictures and what gives something away, for showing what is answered.
private fun shownWords(text: String): String = spoilerParts(text)
    .filterNot { it.second }
    .flatMap { talkPieces(it.first) }
    .filterIsInstance<TalkPiece.Words>()
    .joinToString(" ") { it.text }
    .replace(LinkMarks, "$1")
    .replace(TextMarks, "")
    .replace(Regex("\\s+"), " ")
    .trim()

// A link by its name, and the signs that make words thick, slanted, struck out, big or quoted.
private val LinkMarks = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")
private val TextMarks = Regex("\\*\\*|__|~~|`|^\\s*(?:#+|>)\\s*", RegexOption.MULTILINE)
