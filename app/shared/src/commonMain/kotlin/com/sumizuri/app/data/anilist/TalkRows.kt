package com.sumizuri.app.data.anilist

import com.fleeksoft.ksoup.nodes.Entities
import com.sumizuri.app.data.tracker.list
import com.sumizuri.app.data.tracker.long
import com.sumizuri.app.data.tracker.obj
import com.sumizuri.app.data.tracker.text
import com.sumizuri.app.source.model.CommentPost
import com.sumizuri.app.source.model.SourceComment
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

// How deep the replies under a comment go before they stand beside each other, as deeper ones leave no room for words.
internal const val TalkDepth = 2

// What is asked for of the one who wrote something, and of each comment.
internal const val TalkPerson = "user { id name avatar { medium } }"
internal const val TalkComment = "id comment likeCount isLiked isLocked createdAt $TalkPerson"

internal fun JsonObject?.flag(name: String): Boolean = (this?.get(name) as? JsonPrimitive)?.booleanOrNull ?: false

// A comment as AniList gives it, with its replies. Me is the number of the person signed in, who can change what they wrote, or null when nobody is.
internal fun talkComment(row: JsonObject, me: Long?, depth: Int = 0): SourceComment {
    val below = row["childComments"].list().mapNotNull { it.obj() }
    // Below the last step the replies to replies follow the one they answer.
    val replies = if (depth + 1 < TalkDepth) {
        below.map { talkComment(it, me, depth + 1) }
    } else {
        below.flatMap(::flat).map { talkComment(JsonObject(it - "childComments"), me, depth + 1) }
    }
    val by = row["user"].obj()?.long("id")
    return written(row, "comment").copy(
        replyCount = replies.size,
        replies = replies,
        post = me?.let {
            CommentPost(
                plainWords(row.text("comment").orEmpty()),
                row.flag("isLiked"),
                mine = by == it,
                closed = row.flag("isLocked"),
            )
        },
    )
}

// The words a discussion began with. They can be liked, and what answers them is a comment of its own.
internal fun talkOpening(row: JsonObject, me: Long?): SourceComment? = written(row, "body")
    .copy(
        post = me?.let {
            CommentPost("", row.flag("isLiked"), mine = row["user"].obj()?.long("id") == it, closed = true)
        },
    ).takeIf { it.text.isNotBlank() }

// A discussion of the person, with the words as they typed them.
internal fun ownTalk(row: JsonObject): OwnTalk = OwnTalk(
    row.text("title")?.trim().orEmpty(),
    plainWords(row.text("body").orEmpty()),
    TalkPlace(numbersOf(row, "categories"), numbersOf(row, "mediaCategories")),
)

private fun numbersOf(row: JsonObject, name: String): List<Long> = row[name].list().mapNotNull { it.obj()?.long("id") }

private fun written(row: JsonObject, words: String): SourceComment {
    val person = row["user"].obj()
    return SourceComment(
        // Someone who left AniList has no name any more.
        author = person.text("name") ?: "?",
        text = talkWords(row.text(words).orEmpty()),
        postedAt = row.long("createdAt")?.let { it * 1000 },
        avatarUrl = person?.get("avatar").obj().text("medium"),
        id = row.long("id")?.toString(),
        likes = row.long("likeCount")?.toInt(),
        marked = true,
    )
}

private fun flat(row: JsonObject): List<JsonObject> =
    listOf(row) + row["childComments"].list().mapNotNull { it.obj() }.flatMap(::flat)

// The words as the person typed them, for changing them.
private fun plainWords(text: String): String = if ('&' in text) Entities.unescape(text) else text

// The words as AniList can keep them. It loses small pictures such as smileys unless they are written as their number.
internal fun wordsToKeep(text: String): String = buildString {
    val words = text.trim()
    var at = 0
    while (at < words.length) {
        val now = words[at]
        val next = words.getOrNull(at + 1)
        if (now.isHighSurrogate() && next != null && next.isLowSurrogate()) {
            append("&#").append(0x10000 + ((now.code - 0xD800) shl 10) + (next.code - 0xDC00)).append(';')
            at += 2
        } else {
            append(now)
            at++
        }
    }
}
