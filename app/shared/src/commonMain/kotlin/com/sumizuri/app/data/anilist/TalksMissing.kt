package com.sumizuri.app.data.anilist

import com.sumizuri.app.data.db.AppDatabase
import com.sumizuri.app.data.db.setting.SettingEntity
import com.sumizuri.app.data.model.Kind
import com.sumizuri.app.data.text.nowMillis
import com.sumizuri.app.data.tracker.TrackerId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

private const val Prefix = "memo.talks.missing."

// How long a title counts as missing. AniList adds titles all the time, so it is looked for again after that.
private const val MissingForMs = 7 * 24 * 60 * 60 * 1000L

// The same for titles AniList has and nobody talks about, where somebody may start sooner.
private const val EmptyPrefix = "memo.talks.empty."
private const val EmptyForMs = 3 * 24 * 60 * 60 * 1000L

// Why a title has no discussion to open: AniList does not have it, or nobody started one there.
enum class TalkGap { Unknown, Empty }

// Remembers the titles AniList does not have and those nobody talks about there, so their pages offer no discussions that nobody can open.
class TalksMissing(private val db: AppDatabase) {
    // The titles looked at since the app started, which need no second look.
    private val seen = HashSet<String>()

    fun needsLook(name: String, kind: Kind): Boolean = key(name, kind) !in seen

    fun looked(name: String, kind: Kind) {
        seen += key(name, kind)
    }

    // What is known to be missing for the title, or null. One linked to a tracker that leads to AniList never counts as missing.
    fun of(titleId: Long, name: String, kind: Kind): Flow<TalkGap?> = combine(
        db.settings().observe(key(name, kind)),
        db.settings().observe(emptyKey(name, kind)),
        db.trackerLinks().observeOf(titleId),
    ) { since, empty, links ->
        val gone =
            isRecent(since) && links.none { it.tracker == TrackerId.AniList.id || it.tracker == TrackerId.Mal.id }
        when {
            gone -> TalkGap.Unknown
            isEmpty(empty, links.firstOrNull { it.tracker == TrackerId.AniList.id }?.remoteId) -> TalkGap.Empty
            else -> null
        }
    }.distinctUntilChanged()

    suspend fun remember(name: String, kind: Kind) {
        for (old in db.settings().withPrefix(Prefix)) if (!isRecent(old.value)) db.settings().delete(old.name)
        db.settings().put(SettingEntity(key(name, kind), nowMillis().toString()))
    }

    // Keeps that nobody talks about the title, with its number on AniList, as the answer is about that entry alone.
    suspend fun rememberEmpty(name: String, kind: Kind, show: Long) {
        for (old in db.settings().withPrefix(EmptyPrefix)) if (!isEmpty(old.value, null)) db.settings().delete(old.name)
        db.settings().put(SettingEntity(emptyKey(name, kind), "${nowMillis()} $show"))
    }

    suspend fun forgetEmpty(name: String, kind: Kind) = db.settings().delete(emptyKey(name, kind))

    suspend fun forget(name: String, kind: Kind) = db.settings().delete(key(name, kind))

    private fun key(name: String, kind: Kind) = "$Prefix${kind.name}.${name.trim().lowercase()}"

    private fun emptyKey(name: String, kind: Kind) = "$EmptyPrefix${kind.name}.${name.trim().lowercase()}"

    // A title linked to another entry since then has to be asked for again.
    private fun isEmpty(kept: String?, linked: Long?): Boolean {
        val at = kept?.substringBefore(' ')?.toLongOrNull() ?: return false
        val show = kept.substringAfter(' ').toLongOrNull()
        return nowMillis() - at in 0..<EmptyForMs && (linked == null || linked == show)
    }

    private fun isRecent(since: String?): Boolean {
        val at = since?.toLongOrNull() ?: return false
        return nowMillis() - at in 0..<MissingForMs
    }
}
