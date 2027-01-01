package com.sumizuri.app.data.anilist

import com.sumizuri.app.data.db.AppDatabase
import com.sumizuri.app.data.db.setting.SettingEntity
import com.sumizuri.app.data.library.likeness
import com.sumizuri.app.data.library.seasonQueries
import com.sumizuri.app.data.model.Kind
import com.sumizuri.app.data.tracker.flag
import com.sumizuri.app.data.tracker.long
import com.sumizuri.app.data.tracker.obj
import com.sumizuri.app.data.tracker.text
import com.sumizuri.app.source.model.AgeLimit
import kotlinx.serialization.json.JsonObject

private const val Prefix = "memo.talks.pick."

// The most names of one title that are asked for in one request, how many are found for each, and how many are offered.
private const val MostTries = 8
private const val ForEach = 8
private const val MostShown = 20

// What is asked for of a title, so a person can tell it from others of the same name.
internal const val TalkEntryFields =
    "id type format isAdult countryOfOrigin siteUrl $AniListNames coverImage { medium } startDate { year }"

// A title as AniList has it, as it is shown for picking the right one. Other is a second name it goes by there, alike how much its names have in common with the one looked for, and own whether one of its real titles is that name and not only something people call it.
class TalkEntry(
    val id: Long,
    val name: String,
    val other: String?,
    val kind: Kind,
    val form: String?,
    val year: Int?,
    val cover: String?,
    val address: String?,
    val alike: Double,
    val own: Boolean,
)

// Finds the titles on AniList a title may be, and remembers which one a person picked.
class TalkEntries(private val db: AppDatabase) {
    private val recent = HashMap<String, List<TalkEntry>>()

    // The titles any of the names may mean, those of the same kind and most alike first.
    suspend fun find(names: List<String>, kind: Kind): List<TalkEntry> {
        val tries = names
            .flatMap(::seasonQueries)
            .filter { it.isNotBlank() }
            .distinct()
            .take(MostTries)
        if (tries.isEmpty()) return emptyList()
        val key = "${kind.name}:${tries.joinToString("\n").lowercase()}"
        recent[key]?.let { return it }
        val rows = searchAniList(tries, ForEach, TalkEntryFields) { kind == Kind.Anime }.flatten()
        val found = rows
            .distinctBy { it.long("id") }
            .mapNotNull { row -> talkEntry(row, tries) }
            .sortedWith(
                compareByDescending<TalkEntry> {
                    it.kind == kind
                }.thenByDescending { it.own }.thenByDescending { it.alike },
            ).take(MostShown)
        recent[key] = found
        return found
    }

    // The one a person picked for the title, unless it was linked to another entry since then.
    suspend fun picked(name: String, kind: Kind, season: String?, linked: Long?): Long? {
        val kept = db.settings().get(key(name, kind, season)) ?: return null
        return kept.substringBefore(' ').toLongOrNull()?.takeIf { kept.substringAfter(' ').toLongOrNull() == linked }
    }

    suspend fun pick(name: String, kind: Kind, season: String?, linked: Long?, show: Long) =
        db.settings().put(SettingEntity(key(name, kind, season), "$show ${linked ?: "-"}"))

    private fun key(name: String, kind: Kind, season: String?) =
        "$Prefix${kind.name}.${season.orEmpty()}.${name.trim().lowercase()}"
}

// The only title of the kind whose name is the one looked for, or null when that is not certain. A real title goes before a name people only call something by.
internal fun List<TalkEntry>.certain(kind: Kind): TalkEntry? {
    val same = filter { it.kind == kind && it.alike >= 1.0 }
    return same.filter { it.own }.ifEmpty { same }.singleOrNull()
}

// A title of an answer, or null for one the person does not want to see.
internal fun talkEntry(row: JsonObject, names: List<String> = emptyList()): TalkEntry? {
    if (row.flag("isAdult") && AgeLimit.hides(18)) return null
    val title = row["title"].obj()
    val all = aniListNamesOf(row)
    val name = title.text("english") ?: title.text("romaji") ?: all.firstOrNull() ?: return null
    val real = listOf("english", "romaji", "native").mapNotNull { title.text(it) }
    val format = row.text("format")
    val land = row.text("countryOfOrigin")
    return TalkEntry(
        id = row.long("id") ?: return null,
        name = name,
        other = title.text("romaji")?.takeIf { it != name },
        kind = when {
            row.text("type") == "ANIME" -> Kind.Anime
            format == "NOVEL" -> Kind.Novel
            else -> Kind.Manga
        },
        // AniList calls every comic a manga and tells them apart by their land.
        form = when {
            format == "MANGA" && land == "KR" -> "MANHWA"
            format == "MANGA" && (land == "CN" || land == "TW") -> "MANHUA"
            else -> format
        },
        year = row["startDate"].obj().long("year")?.toInt(),
        cover = row["coverImage"].obj().text("medium"),
        address = row.text("siteUrl"),
        alike = names.maxOfOrNull { likeness(it, all) } ?: 0.0,
        own = names.any { likeness(it, real) >= 1.0 },
    )
}
