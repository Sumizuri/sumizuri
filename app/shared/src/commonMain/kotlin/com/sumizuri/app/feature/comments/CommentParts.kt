package com.sumizuri.app.feature.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.sumizuri.app.core.quietly
import com.sumizuri.app.data.anilist.TalkPiece
import com.sumizuri.app.data.anilist.opensSafely
import com.sumizuri.app.data.anilist.spoilerParts
import com.sumizuri.app.data.anilist.talkPieces
import com.sumizuri.app.shared.resources.Res
import com.sumizuri.app.shared.resources.comments_sort_newest
import com.sumizuri.app.shared.resources.comments_sort_oldest
import com.sumizuri.app.shared.resources.comments_sort_top
import com.sumizuri.app.shared.resources.comments_spoiler
import com.sumizuri.app.shared.resources.talks_picture
import com.sumizuri.app.shared.resources.talks_read_all
import com.sumizuri.app.shared.resources.talks_starter
import com.sumizuri.app.shared.resources.talks_you
import com.sumizuri.app.source.model.CommentSort
import com.sumizuri.app.source.model.SourceComment
import com.sumizuri.app.ui.kit.image.imageRequest
import com.sumizuri.app.ui.kit.text.MarkdownText
import com.sumizuri.app.ui.language.stringResource
import com.sumizuri.app.ui.text.compactCount
import com.sumizuri.app.ui.text.whenText
import org.jetbrains.compose.resources.StringResource

// How many letters of a long comment show at first.
private const val LongComment = 700

// Who wrote a comment and when, how many liked it, and the words, which can be selected and copied. A spoiler stays hidden until it is tapped.
@Composable
internal fun CommentBody(
    comment: SourceComment,
    avatar: Dp,
    look: ThreadLook = ThreadLook(),
    // The color of the line that leads down to its replies, or null when it has none.
    line: Color? = null,
) {
    val posting = look.posting
    // What the person can do with it, which has the likes as well, so they are not named twice.
    val post = comment.post?.takeIf { posting != null }
    Row(
        if (line == null) Modifier else Modifier.lineUnder(avatar, line),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Face(comment.avatarUrl, avatar)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    comment.author,
                    Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                when {
                    comment.post?.mine == true -> NameMark(stringResource(Res.string.talks_you), strong = true)
                    comment.author == look.starter -> NameMark(stringResource(Res.string.talks_starter), strong = false)
                }
                comment.postedAt?.let {
                    Text(
                        whenText(it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                    )
                }
                comment.likes?.takeIf { it > 0 && post == null }?.let { likes ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            Icons.Outlined.ThumbUp,
                            null,
                            Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.outline,
                        )
                        Text(
                            compactCount(likes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            }
            var revealed by rememberSaveable(comment.key()) { mutableStateOf(!comment.spoiler) }
            if (revealed) {
                if (comment.marked) {
                    // What is still being written has no number yet, and shows whole.
                    MarkedWords(comment, if (comment.id == null) Int.MAX_VALUE else LongComment)
                } else {
                    SelectionContainer { Text(comment.text, style = MaterialTheme.typography.bodyMedium) }
                }
            } else {
                HiddenWords { revealed = true }
            }
            if (post != null && posting != null) PostRow(comment, post, posting)
        }
    }
}

// The picture of a person, with a plain figure under it for one who has none.
@Composable
internal fun Face(address: String?, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.Person, null, Modifier.size(size * 0.55f), tint = MaterialTheme.colorScheme.outline)
        address?.let {
            AsyncImage(imageRequest(it, maxWidth = 96), null, Modifier.size(size), contentScale = ContentScale.Crop)
        }
    }
}

// A line from under the face of a comment to its bottom, where the lines of its replies go on.
private fun Modifier.lineUnder(face: Dp, ink: Color) = drawBehind {
    val x = face.toPx() / 2
    drawLine(ink, Offset(x, face.toPx() + 5.dp.toPx()), Offset(x, size.height), LineWidth.toPx())
}

// A small word beside a name: that it is the person themselves, or the one who started the discussion.
@Composable
private fun NameMark(words: String, strong: Boolean) {
    val ink = if (strong) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
    Text(
        words,
        Modifier.clip(CircleShape).background(ink.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = ink,
        maxLines = 1,
    )
}

// Words with marks, where each part marked as a spoiler stays hidden on its own until it is tapped. Longer ones than asked for show their first part and a button for the rest.
@Composable
internal fun MarkedWords(
    comment: SourceComment,
    foldAfter: Int,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    var whole by rememberSaveable(comment.key()) { mutableStateOf(comment.text.length <= foldAfter) }
    val parts =
        remember(comment.text, whole) { spoilerParts(if (whole) comment.text else startOf(comment.text, foldAfter)) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        parts.forEachIndexed { index, (words, hidden) ->
            var open by rememberSaveable(comment.key(), index) { mutableStateOf(!hidden) }
            if (open) TalkPieces(words, style) else HiddenWords { open = true }
        }
        // The words of the button stand in line with those above it.
        if (!whole) {
            SmallButton(stringResource(Res.string.talks_read_all), Modifier.offset(x = (-8).dp)) { whole = true }
        }
    }
}

// Words with the pictures between them. Only addresses of known sites open, as anyone can write a comment.
@Composable
private fun TalkPieces(text: String, style: TextStyle) {
    val pieces = remember(text) { talkPieces(text) }
    for (piece in pieces) {
        when (piece) {
            is TalkPiece.Words -> SelectionContainer { MarkdownText(piece.text, words = style, opens = ::opensSafely) }
            is TalkPiece.Picture -> TalkPicture(piece.address)
        }
    }
}

// A picture of a comment, which a tap shows over the whole window. One that cannot be loaded shows its address.
@Composable
private fun TalkPicture(address: String) {
    var ready by remember(address) { mutableStateOf(false) }
    var failed by remember(address) { mutableStateOf(false) }
    if (failed) return MarkdownText(address, opens = ::opensSafely)
    var big by remember(address) { mutableStateOf(false) }
    if (big) PictureView(address, address.takeIf(::opensSafely)) { big = false }
    AsyncImage(
        imageRequest(address, maxWidth = 900),
        stringResource(Res.string.talks_picture),
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .then(
                if (ready) {
                    Modifier.heightIn(max = 320.dp)
                } else {
                    // Room is kept while it loads, so the words under it move less.
                    Modifier.fillMaxWidth().height(160.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                },
            ).clickable { big = true },
        contentScale = ContentScale.Fit,
        onSuccess = { ready = true },
        onError = { failed = true },
    )
}

// The first paragraphs of a text up to about this many letters. A spoiler that would be cut is left out whole, so its words never show.
private fun startOf(text: String, letters: Int): String {
    val end =
        text.lastIndexOf("\n\n", letters).takeIf { it > letters / 3 } ?: text.lastIndexOf(' ', letters).coerceAtLeast(0)
    val start = text.take(end)
    val opened = start.lastIndexOf("~!")
    val shown = if (opened > start.lastIndexOf("!~")) start.take(opened) else start
    // A cut in the middle of a paragraph says that the words go on.
    return if (shown.isBlank() || text.startsWith("\n\n", shown.length)) shown else shown.trimEnd() + "…"
}

// Stands for words that give something away, until it is tapped.
@Composable
private fun HiddenWords(onShow: () -> Unit) {
    Row(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onShow)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Outlined.VisibilityOff, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
        Text(
            stringResource(Res.string.comments_spoiler),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}

@Composable
internal fun SmallButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(onClick, modifier, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun Quiet(text: String) {
    Text(
        text,
        Modifier.padding(vertical = 24.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.outline,
    )
}

// The name of an order of comments, for the tabs that pick it.
internal fun sortLabel(sort: CommentSort): StringResource = when (sort) {
    CommentSort.Newest -> Res.string.comments_sort_newest
    CommentSort.Oldest -> Res.string.comments_sort_oldest
    CommentSort.Top -> Res.string.comments_sort_top
}
