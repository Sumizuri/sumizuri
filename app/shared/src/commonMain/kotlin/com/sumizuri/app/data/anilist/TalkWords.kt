package com.sumizuri.app.data.anilist

import com.fleeksoft.ksoup.nodes.Entities

// The marks AniList has of its own: a picture with its width, a video, words in the middle, and lines of marks people draw.
private val Picture = Regex("(?i)img\\d*%?\\(\\s*([^)\\s]+)\\s*\\)")
private val Video = Regex("(?i)(?:youtube|webm)\\(\\s*([^)\\s]+)\\s*\\)")
private val Middle = Regex("~{3,}")
private val Breaks = Regex("(?i)<br\\s*/?>")
private val ManyLow = Regex("_{3,}")
private val ManyStars = Regex("\\*{3,}")
private val ManyLines = Regex("\\n{3,}")
private val Spaces = Regex("[ \\t]{2,}")

// The words of a post with the marks AniList has of its own turned into ones the app draws. A picture keeps a mark of its own, and whether it is loaded is settled by its site. What is marked as a spoiler keeps its mark.
internal fun talkWords(text: String): String {
    val plain = (if ('&' in text) Entities.unescape(text) else text)
        .replace("\r\n", "\n")
        .replace(Breaks, "\n")
        .replace(Picture) { "\n![](${it.groupValues[1]})\n" }
        .replace(Video) { found ->
            val at = found.groupValues[1]
            if (at.startsWith("http")) "\n$at\n" else "\nhttps://youtu.be/$at\n"
        }.replace(Middle, "")
        .replace(ManyLow, "__")
        .replace(ManyStars, "**")
        .replace(Spaces, " ")
    // A new line is a new line there, while the marks the app draws need an empty one between.
    return plain
        .split('\n')
        .joinToString("\n") { line -> if (line.isBlank() || line.trimStart().first() in ">-*+") line else "$line\n" }
        .replace(ManyLines, "\n\n")
        .trim()
}

private val Hidden = Regex("~!([\\s\\S]*?)!~")

// The words of a post in the order they stand, each with whether they are marked as a spoiler.
internal fun spoilerParts(text: String): List<Pair<String, Boolean>> = buildList {
    var at = 0
    for (match in Hidden.findAll(text)) {
        add(text.substring(at, match.range.first) to false)
        add(match.groupValues[1] to true)
        at = match.range.last + 1
    }
    add(text.substring(at) to false)
}.map { (words, hidden) -> words.trim() to hidden }.filter { it.first.isNotEmpty() }
