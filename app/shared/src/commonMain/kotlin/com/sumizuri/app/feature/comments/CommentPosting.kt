package com.sumizuri.app.feature.comments

import com.sumizuri.app.data.anilist.OwnTalk
import com.sumizuri.app.data.anilist.TalkDepth
import com.sumizuri.app.data.anilist.TalkMe
import com.sumizuri.app.data.anilist.Talks
import com.sumizuri.app.data.tracker.TrackerProblem
import com.sumizuri.app.feature.talks.TalkDraft
import com.sumizuri.app.source.model.SourceComment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// What the person is writing: a new comment, an answer to one, or one of their own again.
data class Draft(val kind: Kind, val about: SourceComment? = null, val words: String = "") {
    enum class Kind { New, Reply, Edit }

    internal val key get() = "$kind ${about?.id}"
}

// What can be written in a discussion: who it is posted as or null when nobody is signed in there, whether the discussion takes no more comments, what is being written, and why the last step did not work. Unsent is a new comment that was begun and closed. New are the ones written just now, which show even among folded replies.
data class PostState(
    val me: TalkMe? = null,
    val closed: Boolean = false,
    val draft: Draft? = null,
    val unsent: String = "",
    val sending: Boolean = false,
    val problem: TrackerProblem? = null,
    val notice: TrackerProblem? = null,
    val new: Set<String> = emptySet(),
    // The discussion itself when the person started it, how it is being changed, its new name once it was, and whether it was deleted.
    val own: OwnTalk? = null,
    val talk: TalkDraft? = null,
    val renamed: String? = null,
    val gone: Boolean = false,
)

// Likes, writes, changes and deletes comments of a discussion on AniList as the person signed in there. Each shows on the page once AniList kept it.
class CommentPosting internal constructor(
    private val talks: Talks,
    private val talk: Long,
    private val state: MutableStateFlow<CommentsState>,
    private val scope: CoroutineScope,
    private val reload: () -> Unit,
) {
    // Words of drafts that were closed, so nothing typed is lost by a tap beside the sheet.
    private val kept = HashMap<String, String>()
    private val liking = HashSet<String>()

    fun onWrite() = begin(Draft(Draft.Kind.New))

    fun onReply(comment: SourceComment) = begin(Draft(Draft.Kind.Reply, comment))

    fun onEdit(comment: SourceComment) = begin(Draft(Draft.Kind.Edit, comment, comment.post?.words.orEmpty()))

    fun onWords(words: String) {
        val draft = state.value.post.draft
            ?.copy(words = words) ?: return
        kept[draft.key] = words
        post { it.copy(draft = draft, unsent = if (draft.kind == Draft.Kind.New) words else it.unsent) }
    }

    fun onClose() {
        if (!state.value.post.sending) post { it.copy(draft = null, problem = null) }
    }

    fun onNoticed() = post { it.copy(notice = null) }

    fun onSend() {
        val now = state.value.post
        val draft = now.draft ?: return
        if (now.sending || draft.words.isBlank()) return
        val about = draft.about?.id?.toLongOrNull()
        post { it.copy(sending = true, problem = null) }
        scope.launch {
            try {
                if (draft.kind == Draft.Kind.Edit) {
                    val changed = talks.edit(about ?: return@launch, draft.words)
                    change(draft.about.key()) { it.copy(text = changed.text, post = changed.post) }
                } else {
                    val wrote = talks.write(talk, draft.words, about)
                    state.update { it.with(wrote, draft.about) }
                }
                kept -= draft.key
                post { it.copy(draft = null, unsent = if (draft.kind == Draft.Kind.New) "" else it.unsent) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                post { it.copy(problem = TrackerProblem.from(error)) }
            } finally {
                post { it.copy(sending = false) }
            }
        }
    }

    // The like shows at once, and is set to what AniList says after.
    fun onLike(comment: SourceComment) {
        val key = comment.key()
        val id = comment.id?.toLongOrNull() ?: return
        val was = comment.post ?: return
        if (!liking.add(key)) return
        val opening = state.value.opening?.let { it.key() == key && it.text == comment.text } == true
        fun show(liked: Boolean, likes: Int?) {
            val set = { it: SourceComment -> it.copy(likes = likes, post = it.post?.copy(liked = liked)) }
            if (opening) state.update { it.copy(opening = it.opening?.let(set)) } else change(key, set)
        }
        show(!was.liked, ((comment.likes ?: 0) + if (was.liked) -1 else 1).coerceAtLeast(0))
        scope.launch {
            try {
                val (liked, likes) = talks.like(id, opening)
                show(liked, likes)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                show(was.liked, comment.likes)
                post { it.copy(notice = TrackerProblem.from(error)) }
            } finally {
                liking -= key
            }
        }
    }

    fun onDelete(comment: SourceComment) {
        val id = comment.id?.toLongOrNull() ?: return
        scope.launch {
            try {
                talks.delete(id)
                // Only AniList knows what becomes of the answers to it.
                if (comment.replies.isNotEmpty()) return@launch reload()
                state.update {
                    it.copy(comments = it.comments.without(comment.key()), total = it.total?.minus(1)?.coerceAtLeast(0))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                post { it.copy(notice = TrackerProblem.from(error)) }
            }
        }
    }

    // The discussion the person started is changed as a whole, its name with its words.
    fun onEditTalk() = post {
        it.copy(talk = it.own?.let { own -> TalkDraft(own.title, own.words) }, problem = null)
    }

    fun onTalk(draft: TalkDraft) = post { it.copy(talk = draft) }

    fun onCloseTalk() {
        if (!state.value.post.sending) post { it.copy(talk = null, problem = null) }
    }

    fun onSendTalk() {
        val now = state.value.post
        val draft = now.talk ?: return
        val own = now.own ?: return
        if (now.sending || !draft.ready) return
        post { it.copy(sending = true, problem = null) }
        scope.launch {
            try {
                talks.change(talk, draft.name, draft.words, own.place)
                val name = draft.name.trim()
                post { it.copy(talk = null, renamed = if (name == own.title) it.renamed else name) }
                reload()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                post { it.copy(problem = TrackerProblem.from(error)) }
            } finally {
                post { it.copy(sending = false) }
            }
        }
    }

    fun onDeleteTalk() {
        scope.launch {
            try {
                talks.deleteTalk(talk)
                post { it.copy(gone = true) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                post { it.copy(notice = TrackerProblem.from(error)) }
            }
        }
    }

    private fun begin(draft: Draft) =
        post { it.copy(draft = draft.copy(words = kept[draft.key] ?: draft.words), problem = null) }

    private fun post(change: (PostState) -> PostState) = state.update { it.copy(post = change(it.post)) }

    private fun change(key: String, how: (SourceComment) -> SourceComment) =
        state.update { it.copy(comments = it.comments.changed(key, how)) }
}

// The page with a comment written just now: on top, or under the one it answers.
private fun CommentsState.with(wrote: SourceComment, about: SourceComment?) = copy(
    comments = if (about == null) listOf(wrote) + comments else comments.answered(about.key(), wrote),
    total = total?.plus(1),
    post = post.copy(new = post.new + wrote.key()),
)

private fun List<SourceComment>.answered(key: String, answer: SourceComment, depth: Int = 0): List<SourceComment> =
    if (depth >= TalkDepth) {
        // The deepest ones stand beside each other, and so does an answer to one of them.
        if (any { it.key() == key }) this + answer else this
    } else {
        map {
            if (it.key() == key) {
                it.copy(replies = it.replies + answer, replyCount = it.replyCount + 1)
            } else {
                it.copy(replies = it.replies.answered(key, answer, depth + 1))
            }
        }
    }

private fun List<SourceComment>.changed(key: String, how: (SourceComment) -> SourceComment): List<SourceComment> =
    map { if (it.key() == key) how(it) else it.copy(replies = it.replies.changed(key, how)) }

private fun List<SourceComment>.without(key: String): List<SourceComment> = filter { it.key() != key }.map {
    val left = it.replies.without(key)
    it.copy(replies = left, replyCount = it.replyCount - (it.replies.size - left.size))
}
