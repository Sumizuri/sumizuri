package com.sumizuri.app.feature.comments

import com.sumizuri.app.data.anilist.OwnTalk
import com.sumizuri.app.data.anilist.TalkMe
import com.sumizuri.app.data.anilist.Talks
import com.sumizuri.app.source.Source
import com.sumizuri.app.source.SourceError
import com.sumizuri.app.source.SourceResult
import com.sumizuri.app.source.model.CommentPage
import com.sumizuri.app.source.model.CommentSort
import com.sumizuri.app.source.model.SourceChapter
import com.sumizuri.app.source.model.SourceComment
import com.sumizuri.app.source.model.SourceEntry
import kotlinx.coroutines.CancellationException

// Where the comments of a page come from.
internal interface CommentFeed {
    // Whether more replies of a comment can be asked for, and the orders the comments can be read in.
    val canLoadReplies: Boolean
    val orders: List<CommentSort>

    // What the comments answer, and the page they are on, once the first of them are read.
    val opening: SourceComment? get() = null
    val address: String? get() = null

    // Who the person writes as, or null when they cannot, and whether it takes no more comments.
    val me: TalkMe? get() = null
    val closed: Boolean get() = false

    // The discussion as the person typed it, when they started it.
    val own: OwnTalk? get() = null

    suspend fun page(sort: CommentSort, page: Int): SourceResult<CommentPage>
    suspend fun replies(id: String, page: Int): SourceResult<CommentPage>
}

// The comments a source has of a title or a chapter.
internal class SourceFeed(private val source: Source, private val target: CommentsTarget) : CommentFeed {
    override val canLoadReplies = source.info.hasCommentReplies
    override val orders: List<CommentSort> = CommentSort.entries

    override suspend fun page(sort: CommentSort, page: Int): SourceResult<CommentPage> {
        val chapterUrl = target.chapterUrl
        return if (chapterUrl != null) {
            source.chapterComments(SourceChapter(url = chapterUrl, title = target.chapterName.orEmpty()), sort, page)
        } else {
            source.comments(SourceEntry(url = target.url, title = target.name), sort, page)
        }
    }

    override suspend fun replies(id: String, page: Int) = source.commentReplies(id, page)
}

// The comments of a discussion on AniList, which come with all their replies.
internal class TalkFeed(private val talks: Talks, private val id: Long) : CommentFeed {
    override val canLoadReplies = false
    override val orders = listOf(CommentSort.Newest, CommentSort.Oldest)
    override var opening: SourceComment? = null
        private set
    override var address: String? = null
        private set
    override var me: TalkMe? = null
        private set
    override var closed = false
        private set
    override var own: OwnTalk? = null
        private set

    override suspend fun page(sort: CommentSort, page: Int): SourceResult<CommentPage> = try {
        val read = talks.page(id, sort, page)
        opening = read.opening
        address = read.address
        me = read.me
        closed = read.closed
        own = read.own
        SourceResult.Ok(read.comments)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        SourceResult.Err(SourceError.Network(error.message ?: "AniList could not be reached"))
    }

    override suspend fun replies(id: String, page: Int): SourceResult<CommentPage> =
        SourceResult.Err(SourceError.NotImplemented("comments"))
}
