package com.sumizuri.app.feature.comments

import com.sumizuri.app.shared.resources.talks_delete_talk_ask
import com.sumizuri.app.shared.resources.talks_delete_talk_hint
import com.sumizuri.app.shared.resources.talks_sign_in_action
import com.sumizuri.app.shared.resources.talks_draft
import kotlinx.coroutines.launch
import com.sumizuri.app.ui.motion.motionMs
import com.sumizuri.app.ui.motion.AppMotion
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
import com.sumizuri.app.ui.kit.glass.FloatSurface
import com.sumizuri.app.data.anilist.TalkMe
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sumizuri.app.shared.resources.Res
import com.sumizuri.app.shared.resources.talks_closed
import com.sumizuri.app.shared.resources.talks_delete
import com.sumizuri.app.shared.resources.talks_delete_ask
import com.sumizuri.app.shared.resources.talks_delete_hint
import com.sumizuri.app.shared.resources.talks_edit
import com.sumizuri.app.shared.resources.talks_like
import com.sumizuri.app.shared.resources.talks_liked
import com.sumizuri.app.shared.resources.talks_more
import com.sumizuri.app.shared.resources.talks_reply
import com.sumizuri.app.shared.resources.talks_sign_in
import com.sumizuri.app.shared.resources.talks_write
import com.sumizuri.app.source.model.CommentPost
import com.sumizuri.app.source.model.SourceComment
import com.sumizuri.app.ui.kit.card.AppCard
import com.sumizuri.app.ui.kit.dialog.ConfirmDialog
import com.sumizuri.app.ui.kit.menu.AppMenu
import com.sumizuri.app.ui.kit.menu.AppMenuItem
import com.sumizuri.app.ui.language.stringResource
import com.sumizuri.app.ui.text.compactCount

// How much room the bar to write in takes over the end of the list.
internal val WriteBarRoom = 68.dp

// Why nothing can be written in a discussion, with the way to sign in when that is what is missing.
@Composable
internal fun CannotWrite(post: PostState, onSignIn: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(
        stringResource(if (post.closed) Res.string.talks_closed else Res.string.talks_sign_in),
        Modifier.weight(1f),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.outline,
    )
    if (!post.closed) SmallButton(stringResource(Res.string.talks_sign_in_action), onClick = onSignIn)
}

// The way to write in a discussion, which stays at the bottom of the page: the face it is posted with and a field to tap. Words that were begun and not posted show in it.
@Composable
internal fun WriteBar(
    me: TalkMe,
    unsent: String,
    onWrite: () -> Unit,
    modifier: Modifier = Modifier,
    asks: String = stringResource(Res.string.talks_write),
) {
    FloatSurface(CircleShape, modifier.fillMaxWidth(), shadow = 6.dp) {
        Row(
            Modifier.clickable(role = Role.Button, onClick = onWrite).padding(start = 9.dp, end = 18.dp).height(52.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Face(me.face, 34.dp)
            Text(
                if (unsent.isBlank()) {
                    asks
                } else {
                    stringResource(Res.string.talks_draft, unsent.trim().replace('\n', ' '))
                },
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                color = if (unsent.isBlank()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Outlined.Edit, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

// What can be done with a comment, under its words: like it, answer it, and change or delete one of the person's own. The words a discussion began with stand for the whole of it.
@Composable
internal fun PostRow(comment: SourceComment, post: CommentPost, posting: CommentPosting, opening: Boolean = false) {
    val quiet = MaterialTheme.colorScheme.outline
    // Moved out by the room around the first icon, so it stands under the words.
    Row(Modifier.offset(x = (-10).dp), verticalAlignment = Alignment.CenterVertically) {
        val likes = comment.likes ?: 0
        val pop = remember { Animatable(1f) }
        val scope = rememberCoroutineScope()
        val moves = motionMs(AppMotion.Fast) > 0
        PostAction(
            if (post.liked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
            if (likes > 0) compactCount(likes) else null,
            stringResource(if (post.liked) Res.string.talks_liked else Res.string.talks_like),
            if (post.liked) MaterialTheme.colorScheme.primary else quiet,
            { pop.value },
        ) {
            // The thumb springs a little when it is given, and not when it is taken back.
            if (moves && !post.liked) {
                scope.launch {
                    pop.snapTo(0.6f)
                    pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 500f))
                }
            }
            posting.onLike(comment)
        }
        if (!post.closed) {
            val reply = stringResource(Res.string.talks_reply)
            PostAction(Icons.AutoMirrored.Outlined.Reply, reply, null, quiet) { posting.onReply(comment) }
        }
        if (post.mine) OwnActions(comment, posting, opening)
    }
}

// The menu of a comment the person wrote. Deleting asks first, since AniList has no way back.
@Composable
private fun RowScope.OwnActions(comment: SourceComment, posting: CommentPosting, opening: Boolean) {
    var open by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    Box {
        PostAction(
            Icons.Outlined.MoreHoriz,
            null,
            stringResource(Res.string.talks_more),
            MaterialTheme.colorScheme.outline,
        ) { open = true }
        AppMenu(open, { open = false }) {
            AppMenuItem(stringResource(Res.string.talks_edit), Icons.Outlined.Edit, {
                open = false
                if (opening) posting.onEditTalk() else posting.onEdit(comment)
            })
            AppMenuItem(stringResource(Res.string.talks_delete), Icons.Outlined.Delete, {
                open = false
                asking = true
            }, danger = true)
        }
    }
    if (asking) {
        ConfirmDialog(
            stringResource(if (opening) Res.string.talks_delete_talk_ask else Res.string.talks_delete_ask),
            stringResource(if (opening) Res.string.talks_delete_talk_hint else Res.string.talks_delete_hint),
            stringResource(Res.string.talks_delete),
            {
                asking = false
                if (opening) posting.onDeleteTalk() else posting.onDelete(comment)
            },
            { asking = false },
        )
    }
}

@Composable
private fun PostAction(
    icon: ImageVector,
    words: String?,
    says: String?,
    ink: Color,
    size: () -> Float = { 1f },
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 38.dp)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            icon,
            says,
            Modifier.size(17.dp).graphicsLayer {
                scaleX = size()
                scaleY = size()
            },
            tint = ink,
        )
        words?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, color = ink)
        }
    }
}
