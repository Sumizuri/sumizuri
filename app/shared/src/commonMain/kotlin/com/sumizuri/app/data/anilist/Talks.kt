package com.sumizuri.app.data.anilist

import com.sumizuri.app.data.text.nowMillis
import com.sumizuri.app.data.tracker.AniListClient
import com.sumizuri.app.data.tracker.TrackerAccount
import com.sumizuri.app.data.tracker.TrackerAccounts
import com.sumizuri.app.data.tracker.TrackerId
import com.sumizuri.app.data.tracker.TrackerProblem
import com.sumizuri.app.data.tracker.list
import com.sumizuri.app.data.tracker.long
import com.sumizuri.app.data.tracker.obj
import com.sumizuri.app.data.tracker.signedIn
import com.sumizuri.app.data.tracker.text
import com.sumizuri.app.feature.profile.blocks.name
import com.sumizuri.app.source.model.CommentPage
import com.sumizuri.app.source.model.CommentSort
import com.sumizuri.app.source.model.SourceComment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

private const val Row = "threads { id title replyCount createdAt }"

// How many talks are read of the newest ones, three pages of fifty, and of the ones most people joined.
private const val PageOfTalks = 50
private const val Busiest = 25

private const val CommentsAtOnce = 25

// How long the list of discussions of a title is kept, so going back to it asks nothing again.
private const val KeepMs = 5 * 60_000L

// One discussion of a title on AniList. One about certain episodes or chapters says which, and any other has none.
class Talk(val id: Long, val title: String, val from: Double?, val to: Double?, val replies: Int, val at: Long)

// The discussions of a title, with the name AniList has for it and its page there, which tell a person whether it is the one they mean.
class TitleTalks(val name: String?, val address: String?, val entry: TalkEntry?, val talks: List<Talk>)

// Where a discussion stands on AniList: the parts of the forum, and the titles it is about.
class TalkPlace(val parts: List<Long>, val shows: List<Long>)

// A discussion the person started, as they typed it, for changing it.
class OwnTalk(val title: String, val words: String, val place: TalkPlace)

// A discussion that was changed, or deleted when there is no talk.
class TalkChange(val id: Long, val talk: Talk?)

// What a discussion holds: the words it began with, its page on the site, how many wrote in it, and some of the comments. Me is the person signed in there, and a closed one takes no more comments.
class TalkPage(
    val opening: SourceComment?,
    val address: String?,
    val comments: CommentPage,
    val me: TalkMe?,
    val closed: Boolean,
    val own: OwnTalk? = null,
)

// The person signed in to AniList, by their name and their picture.
data class TalkMe(val name: String, val face: String?)

// The discussions people have about a title on AniList. Anyone can read them with no account, and a person signed in there can like and write.
class Talks(private val accounts: TrackerAccounts, private val client: AniListClient) {
    private val recent = HashMap<Pair<Long, Int?>, Pair<Long, TitleTalks>>()
    private val mutableChanges = MutableSharedFlow<TalkChange>(extraBufferCapacity = 8)

    // The discussions of the person that were changed or deleted, for pages that list them.
    val changes: SharedFlow<TalkChange> = mutableChanges

    // The number of the person signed in to AniList, or null while nobody is.
    val signedIn: Flow<Long?> =
        accounts.accounts.map { all -> all[TrackerId.AniList]?.takeIf { !it.ended }?.userId }.distinctUntilChanged()

    // The newest discussions of the title and the busiest ones. A long show has more than that, so the one of the place the person is at is asked for by its number. Fresh asks again even when they were read a moment ago.
    suspend fun of(show: Long, near: Double?, fresh: Boolean): TitleTalks {
        val key = show to near?.toInt()
        recent[key]?.takeIf { !fresh && nowMillis() - it.first < KeepMs }?.let { return it.second }
        val pages = (1..3).joinToString(" ") { "p$it: ${talks("sort: [ID_DESC]", PageOfTalks, it)}" }
        val data = askAniList(
            "query(\$id: Int, \$near: String) { $pages top: ${talks("sort: [REPLY_COUNT_DESC]", Busiest, 1)} " +
                "near: ${talks("search: \$near", 10, 1)} Media(id: \$id) { $TalkEntryFields } }",
        ) {
            put("id", show)
            // With no place to look for, the words are ones no discussion has.
            put("near", near?.toInt()?.toString() ?: "none to look for")
        }
        val found = listOf("p1", "p2", "p3", "top", "near")
            .flatMap { data[it].obj()?.get("threads").list() }
            .mapNotNull { talk(it.obj()) }
            .distinctBy { it.id }
        val media = data["Media"].obj()
        val title = media?.get("title").obj()
        val all = TitleTalks(
            title.text("english") ?: title.text("romaji"),
            media.text("siteUrl"),
            media?.let { talkEntry(it) },
            found,
        )
        recent[key] = nowMillis() to all
        return all
    }

    // Whether the title has any discussion at all, which one small request tells.
    suspend fun any(show: Long): Boolean {
        val data = askAniList("query(\$id: Int) { Page(perPage: 1) { threads(mediaCategoryId: \$id) { id } } }") {
            put("id", show)
        }
        val page = data["Page"].obj() ?: throw IllegalStateException("AniList did not say")
        return page["threads"].list().isNotEmpty()
    }

    // A page of the comments of a discussion, with the words it began with. AniList puts them in order by time alone.
    suspend fun page(id: Long, sort: CommentSort, page: Int): TalkPage {
        val order = if (sort == CommentSort.Oldest) "ID" else "ID_DESC"
        val query = "query(\$id: Int, \$page: Int) { " +
            "Thread(id: \$id) { id title categories { id } mediaCategories { id } body likeCount isLiked isLocked replyCount createdAt siteUrl $TalkPerson } " +
            "Page(page: \$page, perPage: $CommentsAtOnce) { pageInfo { hasNextPage } " +
            "threadComments(threadId: \$id, sort: [$order]) { $TalkComment childComments } } }"
        val words: JsonObjectBuilder.() -> Unit = {
            put("id", id)
            put("page", page)
        }
        val account = me()
        // Read as the person, so their likes show. Anyone can read it, so a login that does not work is no reason to show nothing.
        val mine = account?.let {
            try {
                client.talk(it.token, query, buildJsonObject(words))
            } catch (problem: TrackerProblem) {
                // Asking once more without the login would only make a wait longer.
                if (problem == TrackerProblem.Limited) throw problem
                null
            }
        }
        val data = mine ?: awaited { askAniList(query, words) }
        val by = account?.userId?.takeIf { mine != null }
        val talk = data["Thread"].obj()
        val shown = data["Page"].obj()
        val more = (shown?.get("pageInfo").obj()?.get("hasNextPage") as? JsonPrimitive)?.booleanOrNull
        return TalkPage(
            opening = talk?.let { talkOpening(it, by) },
            address = talk.text("siteUrl"),
            comments = CommentPage(
                shown?.get("threadComments").list().mapNotNull { row -> row.obj()?.let { talkComment(it, by) } },
                hasNextPage = more ?: false,
                total = talk.long("replyCount")?.toInt(),
            ),
            me = account?.takeIf { mine != null }?.let { TalkMe(it.name, it.avatar) },
            closed = talk.flag("isLocked"),
            own = talk?.takeIf { by != null && it["user"].obj()?.long("id") == by }?.let(::ownTalk),
        )
    }

    // Who the person is on AniList, or null while nobody is signed in there.
    suspend fun who(): TalkMe? = me()?.let { TalkMe(it.name, it.avatar) }

    // Starts a discussion as the person, and gives it as AniList kept it.
    suspend fun start(title: String, words: String, place: TalkPlace): Talk = save(null, title, words, place)

    // Changes a discussion of the person. Its place goes along, as AniList takes the whole of it again.
    suspend fun change(id: Long, title: String, words: String, place: TalkPlace): Talk =
        save(id, title, words, place).also { mutableChanges.tryEmit(TalkChange(id, it)) }

    suspend fun deleteTalk(id: Long) {
        asMe("mutation(\$id: Int) { DeleteThread(id: \$id) { deleted } }") { put("id", id) }
        recent.clear()
        mutableChanges.tryEmit(TalkChange(id, null))
    }

    private suspend fun save(id: Long?, title: String, words: String, place: TalkPlace): Talk {
        val row = asMe(
            "mutation(\$id: Int, \$title: String, \$body: String, \$parts: [Int], \$shows: [Int]) { " +
                "SaveThread(id: \$id, title: \$title, body: \$body, categories: \$parts, mediaCategories: \$shows) " +
                "{ id title replyCount createdAt } }",
        ) {
            id?.let { put("id", it) }
            put("title", title.trim())
            put("body", wordsToKeep(words))
            putJsonArray("parts") { place.parts.forEach { add(it) } }
            putJsonArray("shows") { place.shows.forEach { add(it) } }
        }["SaveThread"].obj()
        recent.clear()
        return talk(row) ?: throw TrackerProblem.Other("")
    }

    // Writes a comment, under another when it answers one, and gives it as AniList kept it.
    suspend fun write(talk: Long, words: String, under: Long?): SourceComment = kept(
        "mutation(\$talk: Int, \$parent: Int, \$comment: String) { " +
            "SaveThreadComment(threadId: \$talk, parentCommentId: \$parent, comment: \$comment) { $TalkComment } }",
    ) {
        put("talk", talk)
        under?.let { put("parent", it) }
        put("comment", wordsToKeep(words))
    }

    suspend fun edit(id: Long, words: String): SourceComment = kept(
        "mutation(\$id: Int, \$comment: String) { SaveThreadComment(id: \$id, comment: \$comment) { $TalkComment } }",
    ) {
        put("id", id)
        put("comment", wordsToKeep(words))
    }

    suspend fun delete(id: Long) {
        asMe("mutation(\$id: Int) { DeleteThreadComment(id: \$id) { deleted } }") { put("id", id) }
    }

    // Likes a comment or a whole discussion, or takes the like back, and gives whether it is liked now and by how many.
    suspend fun like(id: Long, talk: Boolean): Pair<Boolean, Int> {
        val now = asMe(
            "mutation(\$id: Int, \$type: LikeableType) { ToggleLikeV2(id: \$id, type: \$type) { " +
                "... on Thread { isLiked likeCount } ... on ThreadComment { isLiked likeCount } } }",
        ) {
            put("id", id)
            put("type", if (talk) "THREAD" else "THREAD_COMMENT")
        }["ToggleLikeV2"].obj()
        return now.flag("isLiked") to (now.long("likeCount")?.toInt() ?: 0)
    }

    private suspend fun kept(query: String, words: JsonObjectBuilder.() -> Unit): SourceComment {
        val row = asMe(query, words)["SaveThreadComment"].obj() ?: throw TrackerProblem.Other("")
        return talkComment(row, me()?.userId)
    }

    // The account on AniList while its login works, or null.
    private suspend fun me(): TrackerAccount? = try {
        accounts.signedIn(TrackerId.AniList)
    } catch (problem: TrackerProblem) {
        null
    }

    private suspend fun asMe(query: String, words: JsonObjectBuilder.() -> Unit): JsonObject = try {
        client.talk(accounts.signedIn(TrackerId.AniList).token, query, buildJsonObject(words))
    } catch (problem: TrackerProblem) {
        // The person is told on the page, and the next look asks nothing with a login that ended.
        if (problem == TrackerProblem.Refused) accounts.markEnded(TrackerId.AniList)
        throw problem
    }

    private fun talks(by: String, many: Int, page: Int) =
        "Page(page: $page, perPage: $many) { ${Row.replaceFirst("threads", "threads(mediaCategoryId: \$id, $by)")} }"

    private fun talk(row: JsonObject?): Talk? {
        val title = row.text("title")?.trim() ?: return null
        val about = placeOf(title)
        return Talk(
            id = row.long("id") ?: return null,
            title = title,
            from = about?.first,
            to = about?.second,
            replies = row.long("replyCount")?.toInt() ?: 0,
            at = (row.long("createdAt") ?: 0) * 1000,
        )
    }
}

private val Place = Regex(
    "(?i)\\b(?:episodes?|ep|chapters?|ch)\\.?\\s*(\\d+(?:\\.\\d+)?)(?:\\s*(?:-|–|&|to)\\s*(\\d+(?:\\.\\d+)?))?",
)

// The episodes or chapters a discussion is about, read from its title. Only one that calls itself a discussion or warns of spoilers counts, as others name an episode in passing.
internal fun placeOf(title: String): Pair<Double, Double>? {
    if (listOf("discussion", "spoiler").none { title.contains(it, ignoreCase = true) }) return null
    val found = Place.find(title)?.groupValues ?: return null
    val from = found[1].toDoubleOrNull() ?: return null
    return from to (found[2].toDoubleOrNull()?.takeIf { it > from } ?: from)
}
