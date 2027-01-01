package com.sumizuri.app.feature.talks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.sumizuri.app.core.quietly
import com.sumizuri.app.data.anilist.TalkEntry
import com.sumizuri.app.data.tracker.TrackerId
import com.sumizuri.app.feature.trackers.ProblemLine
import com.sumizuri.app.feature.trackers.formatWords
import com.sumizuri.app.shared.resources.Res
import com.sumizuri.app.shared.resources.talks_change
import com.sumizuri.app.shared.resources.talks_open_site
import com.sumizuri.app.shared.resources.talks_pick_current
import com.sumizuri.app.shared.resources.talks_pick_hint
import com.sumizuri.app.shared.resources.talks_pick_title
import com.sumizuri.app.shared.resources.talks_searching
import com.sumizuri.app.shared.resources.talks_unknown
import com.sumizuri.app.shared.resources.talks_unknown_hides
import com.sumizuri.app.shared.resources.tracker_search
import com.sumizuri.app.shared.resources.tracker_search_none
import com.sumizuri.app.ui.kit.card.AppSectionLabel
import com.sumizuri.app.ui.kit.input.AppTextField
import com.sumizuri.app.ui.kit.page.AppSheet
import com.sumizuri.app.ui.kit.setting.SettingsSection
import com.sumizuri.app.ui.kit.sync.CoverRow
import com.sumizuri.app.ui.kit.text.NoteText
import com.sumizuri.app.ui.kit.text.WorkingRow
import com.sumizuri.app.ui.language.stringResource

// The title the page shows the discussions of, with the way to another one when it is not the right one.
@Composable
internal fun CurrentTitle(entry: TalkEntry, onChange: () -> Unit, modifier: Modifier = Modifier) = Column(modifier) {
    SettingsSection {
        row {
            CoverRow(
                entry.name,
                entry.kind,
                entry.cover,
                entry.facts(),
                trailing = {
                    Text(
                        stringResource(Res.string.talks_change),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = onChange,
            )
        }
    }
}

// What the page shows while the title is not settled: the ones it may be, or why there are none. Hides says that its button goes away when none is picked.
@Composable
internal fun AskTitle(state: PickState, picking: TalkPicking, unknown: Boolean, hides: Boolean) =
    Column(Modifier.padding(top = 8.dp)) {
        if (unknown) {
            NoteText(stringResource(Res.string.talks_unknown))
            if (hides) NoteText(stringResource(Res.string.talks_unknown_hides))
        } else {
            AppSectionLabel(Res.string.talks_pick_title)
        }
        PickTitle(state, picking, hint = !unknown)
    }

@Composable
internal fun PickSheet(state: PickState, picking: TalkPicking) {
    AppSheet(picking::onClose, title = stringResource(Res.string.talks_pick_title)) { PickTitle(state, picking) }
}

// The titles on AniList the name may mean, to tap the right one, and a search for when none of them is.
@Composable
internal fun PickTitle(state: PickState, picking: TalkPicking, hint: Boolean = true) {
    val uri = LocalUriHandler.current
    val label = stringResource(Res.string.tracker_search, TrackerId.AniList.label)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (hint) NoteText(stringResource(Res.string.talks_pick_hint))
        AppTextField(
            state.query,
            picking::onQuery,
            Modifier.fillMaxWidth(),
            label = { Text(label) },
            singleLine = true,
            trailingIcon = {
                IconButton(picking::onSearch, enabled = !state.busy) { Icon(Icons.Outlined.Search, label) }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { picking.onSearch() }),
        )
        if (state.busy) WorkingRow(stringResource(Res.string.talks_searching))
        state.problem?.let { ProblemLine(it, TrackerId.AniList) }
        val found = state.found ?: return@Column
        // Right after opening the page says itself that nothing was found.
        if (found.isEmpty() && !state.busy &&
            (hint || state.searched)
        ) {
            NoteText(stringResource(Res.string.tracker_search_none))
        }
        if (found.isNotEmpty()) {
            SettingsSection {
                for (entry in found) {
                    row {
                        CoverRow(
                            entry.name,
                            entry.kind,
                            entry.cover,
                            entry.facts(),
                            trailing = {
                                if (entry.id == state.current) {
                                    Icon(
                                        Icons.Outlined.Check,
                                        stringResource(Res.string.talks_pick_current),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                } else {
                                    entry.address?.let { address ->
                                        IconButton({ quietly { uri.openUri(address) } }) {
                                            Icon(
                                                Icons.AutoMirrored.Outlined.OpenInNew,
                                                stringResource(Res.string.talks_open_site),
                                                tint = MaterialTheme.colorScheme.outline,
                                            )
                                        }
                                    }
                                }
                            },
                            onClick = { picking.onPick(entry) },
                        )
                    }
                }
            }
        }
    }
}

// What tells a title from others of the same name.
private fun TalkEntry.facts(): String = listOfNotNull(formatWords(form), year?.toString(), other).joinToString(" · ")
