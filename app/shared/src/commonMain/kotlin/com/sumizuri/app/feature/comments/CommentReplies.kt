package com.sumizuri.app.feature.comments

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sumizuri.app.shared.resources.Res
import com.sumizuri.app.shared.resources.comments_hide_replies
import com.sumizuri.app.shared.resources.comments_more_replies
import com.sumizuri.app.shared.resources.comments_replies_failed
import com.sumizuri.app.shared.resources.comments_show_replies
import com.sumizuri.app.shared.resources.talks_show_replies
import com.sumizuri.app.source.model.SourceComment
import com.sumizuri.app.ui.kit.art.InkCircularProgressIndicator
import com.sumizuri.app.ui.kit.card.AppCard
import com.sumizuri.app.ui.language.pluralStringResource
import com.sumizuri.app.ui.language.stringResource
import com.sumizuri.app.ui.motion.AppMotion
import com.sumizuri.app.ui.motion.motionMs
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

// How many replies a comment shows before the rest fold away behind a button.
private const val RepliesAtFirst = 3

// The size of the picture of a person at each step of a thread, and how far the replies stand in from it.
private val Faces = listOf(36.dp, 28.dp, 24.dp)
private val StepIn = listOf(34.dp, 28.dp)

// The room between a comment and the next one of its thread, which the line runs through.
private val Between = 10.dp
internal val LineWidth = 1.5.dp

// How far down the button under the replies has its middle.
private val FootMiddle = 28.dp

// How much of the replies under a comment shows.
private enum class Fold { Closed, Some, All }

// What every comment of a page needs to know: how to write, or null when that cannot be done, who started the discussion, and the ones written just now.
internal class ThreadLook(
    val posting: CommentPosting? = null,
    val starter: String? = null,
    val new: Set<String> = emptySet(),
)

// The replies of one comment that a source is asked for: what came so far, whether there are more to ask for, and how to ask.
internal class MoreReplies(val asked: RepliesState?, val canLoad: Boolean, val onAsk: () -> Unit)

// One comment with its replies under it. A line leads from it to each of its replies.
@Composable
internal fun CommentCard(comment: SourceComment, look: ThreadLook, more: MoreReplies) {
    AppCard(Modifier.fillMaxWidth()) {
        // The row of what can be done has room of its own under it.
        val foot = if (look.posting != null) 6.dp else 14.dp
        Column(
            Modifier
                .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = foot)
                .animateContentSize(tween(motionMs(AppMotion.Medium))),
        ) { Thread(comment, 0, look, more) }
    }
}

// A comment and what answers it, as deep as a thread goes. A tap on the line folds the answers away. The first few show at once, and a source is asked for the ones it did not give.
@Composable
private fun Thread(comment: SourceComment, depth: Int, look: ThreadLook, more: MoreReplies? = null) {
    val all = more?.asked?.replies ?: comment.replies
    val waiting = if (more == null) 0 else (comment.replyCount - all.size).coerceAtLeast(0)
    val canAsk = more != null && more.canLoad && comment.id != null && more.asked?.ended != true && waiting > 0
    val face = Faces[depth.coerceAtMost(Faces.lastIndex)]
    if (all.isEmpty() && !canAsk) return CommentBody(comment, face, look)

    var fold by rememberSaveable(comment.key()) { mutableStateOf(Fold.Some) }
    val touch = remember { MutableInteractionSource() }
    val near by touch.collectIsHoveredAsState()
    val pressed by touch.collectIsPressedAsState()
    val colors = MaterialTheme.colorScheme
    val ink = if (near || pressed) colors.primary else colors.outline.copy(alpha = 0.45f)
    val shown = when (fold) {
        Fold.Closed -> emptyList()

        // One the person just wrote shows among the first ones, so they see it arrived.
        Fold.Some -> all.filterIndexed { index, it -> index < RepliesAtFirst || it.key() in look.new }

        Fold.All -> all
    }
    val folded = all.size - shown.size
    val asking = more?.asked?.loading == true
    val foot = folded > 0 || canAsk || asking || (fold == Fold.All && all.size > RepliesAtFirst)
    CommentBody(comment, face, look, line = ink)
    val step = StepIn[depth.coerceAtMost(StepIn.lastIndex)]
    shown.forEachIndexed { index, reply ->
        val last = index == shown.lastIndex && !foot
        Box {
            val nextFace = Faces[(depth + 1).coerceAtMost(Faces.lastIndex)]
            Column(
                Modifier
                    .fillMaxWidth()
                    .branch(
                        face / 2,
                        step,
                        Between + nextFace / 2,
                        ink,
                        last,
                    ).padding(start = step, top = Between),
            ) {
                ComesIntoView(reply.key() in look.new, reply.key()) { Thread(reply, depth + 1, look) }
            }
            Box(
                Modifier.matchParentSize().wrapContentWidth(Alignment.Start).width(step - 4.dp).clickable(
                    touch,
                    indication = null,
                    onClickLabel = stringResource(Res.string.comments_hide_replies),
                    role = Role.Button,
                ) { fold = Fold.Closed },
            )
        }
    }
    if (!foot) return
    Row(
        Modifier.fillMaxWidth().branch(face / 2, step, FootMiddle, ink, last = true).padding(start = step, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            asking -> InkCircularProgressIndicator(Modifier.padding(6.dp).size(18.dp), strokeWidth = 2.dp)

            fold == Fold.Closed -> SmallButton(pluralStringResource(Res.plurals.talks_show_replies, folded, folded)) {
                fold = Fold.Some
            }

            folded > 0 -> SmallButton(pluralStringResource(Res.plurals.comments_show_replies, folded, folded)) {
                fold = Fold.All
            }

            canAsk -> SmallButton(pluralStringResource(Res.plurals.comments_more_replies, waiting, waiting)) {
                fold = Fold.All
                more.onAsk()
            }

            else -> SmallButton(stringResource(Res.string.comments_hide_replies)) { fold = Fold.Some }
        }
    }
    if (more?.asked?.error != null) {
        Text(
            stringResource(Res.string.comments_replies_failed),
            Modifier.padding(start = step + 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = colors.error,
        )
    }
}

// Brings a reply the person just wrote into sight once, above the bar at the bottom, as the end of a long thread can be far down.
@Composable
private fun ComesIntoView(new: Boolean, key: String, content: @Composable () -> Unit) {
    if (!new) return content()
    val asker = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var seen by rememberSaveable(key) { mutableStateOf(false) }
    val room = with(LocalDensity.current) { (WriteBarRoom + 16.dp).toPx() }
    Column(Modifier.bringIntoViewRequester(asker).onSizeChanged { size = it }) { content() }
    LaunchedEffect(key) {
        if (seen) return@LaunchedEffect
        seen = true
        // The card grows first, and there is nothing to scroll to before that.
        delay(AppMotion.Medium.milliseconds)
        asker.bringIntoView(Rect(0f, 0f, size.width.toFloat(), size.height + room))
    }
}

// The line beside a reply: down from the comment it answers and around a soft corner to the face of the one who wrote it, and on to the next reply unless it is the last.
private fun Modifier.branch(from: Dp, step: Dp, middle: Dp, ink: Color, last: Boolean) = drawBehind {
    val wide = LineWidth.toPx()
    val x = from.toPx()
    val y = middle.toPx()
    val end = step.toPx() - 4.dp.toPx()
    val turn = minOf(end - x, 9.dp.toPx())
    val path = Path().apply {
        moveTo(x, 0f)
        lineTo(x, y - turn)
        quadraticTo(x, y, x + turn, y)
        lineTo(end, y)
    }
    drawPath(path, ink, style = Stroke(wide, cap = StrokeCap.Round))
    if (!last) drawLine(ink, Offset(x, y - turn), Offset(x, size.height), wide)
}
