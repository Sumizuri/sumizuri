package com.sumizuri.app.data.anilist

import com.sumizuri.app.core.log.AppLog
import com.sumizuri.app.data.db.tracker.TrackerLinkEntity
import com.sumizuri.app.data.library.likeness
import com.sumizuri.app.data.library.seasonQueries
import com.sumizuri.app.data.model.Kind
import com.sumizuri.app.data.tracker.TrackerId
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

private const val Tag = "anilist"

// How alike a found name must be to the one asked for, as the share of words they have in common.
private const val Alike = 0.75

// The most names of one title that are asked for in one request.
private const val MostTries = 8

private const val Names = "title { romaji english native } synonyms"
private const val Card = "id type format isAdult $Names coverImage { large } startDate { year }"

// A title as AniList lists it, with the number MyAnimeList has for it.
class AniListEntry(val id: Long, val malId: Long?)

// A title that goes with another one, either of the same story, with how the two are related, or liked by the same people.
class SimilarTitle(
    val id: Long,
    val name: String,
    val names: List<String>,
    val kind: Kind,
    val cover: String?,
    val year: Int?,
    val adult: Boolean,
    val relation: String?,
)

// Finds a title on AniList by its names, and the titles that go with it. It needs no account, and nothing is asked until a page wants it.
class AniListLookup {
    private val http = HttpClient { install(HttpTimeout) { requestTimeoutMillis = 10_000 } }
    private val lock = Mutex()
    private val found = HashMap<String, AniListEntry?>()
    private val similar = HashMap<Long, List<SimilarTitle>>()

    // The entry a tracker already names for the title, which needs no guess.
    suspend fun linked(links: List<TrackerLinkEntity>): AniListEntry? {
        val aniList = links.firstOrNull { it.tracker == TrackerId.AniList.id }
        val mal = links.firstOrNull { it.tracker == TrackerId.Mal.id }
        if (aniList != null && mal != null) return AniListEntry(aniList.remoteId, mal.remoteId)
        val link = aniList ?: mal ?: return null
        val type = if (Kind.fromCode(link.kind) == Kind.Anime) "ANIME" else "MANGA"
        val by = if (aniList != null) "id" else "idMal"
        return remembered("$by:${link.remoteId}:$type") {
            entryOf(
                ask(
                    "query(\$id: Int) { Media($by: \$id, type: $type) { id idMal } }",
                ) { put("id", link.remoteId) }["Media"],
            )
        }
    }

    // The entry of the first of the names something alike is found for. Each name is also tried without the notes a source adds to it.
    suspend fun find(names: List<String>, kind: Kind): AniListEntry? {
        val tries = names
            .flatMap(::seasonQueries)
            .filter { it.isNotBlank() }
            .distinct()
            .take(MostTries)
        if (tries.isEmpty()) return null
        return remembered("${kind.name}:${tries.first().lowercase()}") {
            val type = if (kind == Kind.Anime) "ANIME" else "MANGA"
            val fields = tries.indices.joinToString(" ") {
                "a$it: Page(perPage: 5) { media(search: \$s$it, type: $type) { id idMal format $Names } }"
            }
            val params = tries.indices.joinToString(", ") { "\$s$it: String" }
            val data =
                ask("query($params) { $fields }") { tries.forEachIndexed { index, name -> put("s$index", name) } }
            tries.indices.firstNotNullOfOrNull { index -> best(tries[index], kind, data["a$index"]) }
        }
    }

    // The titles of the same story first, then those the people who liked it like, the most agreed on first.
    suspend fun similarTo(id: Long): List<SimilarTitle> {
        lock.withLock { similar[id] }?.let { return it }
        val media = ask(
            "query(\$id: Int) { Media(id: \$id) { " +
                "relations { edges { relationType(version: 2) node { $Card } } } " +
                "recommendations(sort: RATING_DESC, perPage: 25) { nodes { rating mediaRecommendation { $Card } } } } }",
        ) { put("id", id) }["Media"] as? JsonObject
        val related = media.list("relations", "edges").mapNotNull { card(it["node"], it.text("relationType")) }
        val liked = media
            .list("recommendations", "nodes")
            .filter { (it.number("rating") ?: 0) > 0 }
            .mapNotNull { card(it["mediaRecommendation"], null) }
        val all = (related + liked).distinctBy { it.id }
        lock.withLock { similar[id] = all }
        return all
    }

    private suspend fun remembered(key: String, look: suspend () -> AniListEntry?): AniListEntry? {
        lock.withLock { if (key in found) return found[key] }
        val entry = look()
        lock.withLock { found[key] = entry }
        return entry
    }

    // The entry most alike to the name. For a novel the books win, as AniList lists them together with the comics of the same name.
    private fun best(name: String, kind: Kind, answer: Any?): AniListEntry? = (answer as? JsonObject)
        .list("media")
        .filter { (it.text("format") == "NOVEL") == (kind == Kind.Novel) }
        .map { it to likeness(name, namesOf(it)) }
        .filter { it.second >= Alike }
        .maxByOrNull { it.second }
        ?.let { entryOf(it.first) }

    private fun entryOf(media: Any?): AniListEntry? =
        (media as? JsonObject)?.let { one -> one.number("id")?.let { AniListEntry(it, one.number("idMal")) } }

    // Music and the like have no kind here, so they are left out.
    private fun card(media: Any?, relation: String?): SimilarTitle? {
        val one = media as? JsonObject ?: return null
        val names = namesOf(one)
        val title = one["title"] as? JsonObject
        val name = title?.text("english") ?: title?.text("romaji") ?: names.firstOrNull() ?: return null
        val kind = when {
            one.text("format") == "MUSIC" -> return null
            one.text("type") == "ANIME" -> Kind.Anime
            one.text("format") == "NOVEL" -> Kind.Novel
            else -> Kind.Manga
        }
        return SimilarTitle(
            id = one.number("id") ?: return null,
            name = name,
            names = names,
            kind = kind,
            cover = (one["coverImage"] as? JsonObject)?.text("large"),
            year = (one["startDate"] as? JsonObject)?.number("year")?.toInt(),
            adult = (one["isAdult"] as? JsonPrimitive)?.booleanOrNull == true,
            relation = relation,
        )
    }

    private fun namesOf(media: JsonObject): List<String> {
        val title = media["title"] as? JsonObject
        val synonyms = (media["synonyms"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        return listOf("english", "romaji", "native").mapNotNull { title?.text(it) } + synonyms
    }

    private suspend fun ask(query: String, words: JsonObjectBuilder.() -> Unit): JsonObject {
        val body = buildJsonObject {
            put("query", query)
            put("variables", buildJsonObject(words))
        }
        val answer = http.post("https://graphql.anilist.co") {
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        // A title AniList no longer has is answered as missing, which is an answer and no fault.
        if (answer.status.value == 404) return JsonObject(emptyMap())
        if (!answer.status.isSuccess()) throw IllegalStateException("AniList answered ${answer.status.value}")
        return Json.parseToJsonElement(answer.bodyAsText()).jsonObject["data"] as? JsonObject ?: JsonObject(emptyMap())
    }
}

// Runs a lookup that a page can do without, and gives null when the site could not be asked.
suspend fun <T> quietLookup(what: String, look: suspend () -> T?): T? = try {
    look()
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    AppLog.info(Tag, "$what could not be looked up: ${error.message}")
    null
}

private fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.number(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

private fun JsonObject?.list(vararg path: String): List<JsonObject> {
    var at: JsonObject? = this
    for (key in path.dropLast(1)) at = at?.get(key) as? JsonObject
    return (at?.get(path.last()) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
}
