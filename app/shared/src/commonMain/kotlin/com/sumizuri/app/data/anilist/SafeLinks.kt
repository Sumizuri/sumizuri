package com.sumizuri.app.data.anilist

// The sites a link in a comment may open. Anyone can write a comment, so an address of any other site is shown but cannot be tapped. None of these hands out files, and none of the short addresses that lead somewhere else is among them.
private val Pages = setOf(
    "anilist.co",
    "myanimelist.net",
    "mangabaka.org",
    "kitsu.app",
    "imgur.com",
    "ibb.co",
    "postimg.cc",
    "gyazo.com",
    "tenor.com",
    "giphy.com",
    "reddit.com",
    "redd.it",
    "x.com",
    "twitter.com",
    "youtube.com",
    "youtu.be",
    "wikipedia.org",
    "crunchyroll.com",
    "animenewsnetwork.com",
)

// The sites a picture in a comment may be loaded from.
private val Pictures = setOf(
    "i.imgur.com",
    "i.ibb.co",
    "i.postimg.cc",
    "i.gyazo.com",
    "i.redd.it",
    "preview.redd.it",
    "tenor.com",
    "giphy.com",
    "anilist.co",
    "media.kitsu.app",
    "kitsu.imgix.net",
    "cdn.myanimelist.net",
    "pbs.twimg.com",
    "upload.wikimedia.org",
)

// Sites that keep files of every kind, so only what is named as a picture is loaded from them.
private val Files = setOf("files.catbox.moe", "file.garden")

private val PictureName = Regex("(?i)\\.(png|jpe?g|gif|webp|avif)$")

// The site of an address, or null when the address is not a plain secure one. A name before an at sign, a port or a back slash can make an address look like one of another site.
private fun siteOf(address: String): String? {
    if (!address.startsWith("https://", ignoreCase = true) || '\\' in address) return null
    val site = address.drop("https://".length).takeWhile { it != '/' && it != '?' && it != '#' }
    return site.lowercase().takeIf { it.isNotEmpty() && '@' !in it && ':' !in it }
}

private fun String.isOf(sites: Set<String>) = sites.any { this == it || endsWith(".$it") }

// Whether a link in a comment may be opened.
internal fun opensSafely(address: String): Boolean = siteOf(address)?.isOf(Pages) == true

// Whether a picture in a comment may be loaded.
internal fun showsSafely(address: String): Boolean {
    val site = siteOf(address) ?: return false
    val named = PictureName.containsMatchIn(address.substringBefore('?').substringBefore('#'))
    return site.isOf(Pictures) || (named && site.isOf(Files))
}

// A part of a post: words, or a picture from a site it may be loaded from.
internal sealed interface TalkPiece {
    data class Words(val text: String) : TalkPiece
    data class Picture(val address: String) : TalkPiece
}

private val Shown = Regex("!\\[]\\(([^)\\s]+)\\)|^(https://\\S+)$", RegexOption.MULTILINE)

// The words and pictures of a post in the order they stand. A picture from any other site is left as its address, and one that stands alone on a line as a plain address is shown as well.
internal fun talkPieces(text: String): List<TalkPiece> = buildList {
    val words = StringBuilder()
    fun flush() {
        if (words.isNotBlank()) add(TalkPiece.Words(words.toString().trim()))
        words.clear()
    }
    var at = 0
    for (match in Shown.findAll(text)) {
        words.append(text, at, match.range.first)
        at = match.range.last + 1
        val drawn = match.groupValues[1]
        val address = drawn.ifEmpty { match.groupValues[2] }.replaceFirst(Regex("(?i)^http://"), "https://")
        val picture = drawn.isNotEmpty() || PictureName.containsMatchIn(address)
        if (picture && showsSafely(address)) {
            flush()
            add(TalkPiece.Picture(address))
        } else {
            words.append(address)
        }
    }
    words.append(text, at, text.length)
    flush()
}
