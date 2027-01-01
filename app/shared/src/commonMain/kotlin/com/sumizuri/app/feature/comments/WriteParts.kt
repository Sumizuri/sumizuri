package com.sumizuri.app.feature.comments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sumizuri.app.data.anilist.TalkMe
import com.sumizuri.app.data.anilist.talkWords
import com.sumizuri.app.shared.resources.Res
import com.sumizuri.app.shared.resources.talks_posts_as
import com.sumizuri.app.shared.resources.talks_preview
import com.sumizuri.app.shared.resources.talks_spoiler
import com.sumizuri.app.source.model.SourceComment
import com.sumizuri.app.ui.kit.art.InkButton
import com.sumizuri.app.ui.kit.art.InkCircularProgressIndicator
import com.sumizuri.app.ui.kit.chips.SoftActionChip
import com.sumizuri.app.ui.kit.chips.ToggleChip
import com.sumizuri.app.ui.kit.input.AppTextField
import com.sumizuri.app.ui.language.stringResource

// Where the words for AniList are typed, with a button that hides a part as a spoiler and a look at how they will stand there. The key tells one draft from another, which starts the field anew.
@Composable
internal fun WordsField(
    key: Any,
    words: String,
    hint: String,
    me: TalkMe?,
    focus: FocusRequester,
    onWords: (String) -> Unit,
    onSend: () -> Unit,
) {
    var field by remember(key) { mutableStateOf(TextFieldValue(words, TextRange(words.length))) }
    var preview by remember(key) { mutableStateOf(false) }
    val type = { now: TextFieldValue ->
        field = now
        onWords(now.text)
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppTextField(
            field,
            type,
            Modifier
                .fillMaxWidth()
                .heightIn(min = 130.dp, max = 260.dp)
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    // Enter starts a new line, and with Ctrl or Command it posts.
                    val sends = event.key == Key.Enter && (event.isCtrlPressed || event.isMetaPressed)
                    if (sends && event.type == KeyEventType.KeyDown) onSend()
                    sends
                },
            textStyle = MaterialTheme.typography.bodyLarge,
            placeholder = { Text(hint) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SoftActionChip(
                {
                    type(field.hidden())
                    focus.requestFocus()
                },
                { Text(stringResource(Res.string.talks_spoiler)) },
                leadingIcon = { Icon(Icons.Outlined.VisibilityOff, null, Modifier.size(18.dp)) },
            )
            ToggleChip(
                stringResource(Res.string.talks_preview),
                preview,
                { preview = !preview },
                Icons.Outlined.Visibility,
            )
        }
        if (preview && words.isNotBlank()) {
            CommentBody(
                SourceComment(me?.name.orEmpty(), talkWords(words), avatarUrl = me?.face, marked = true),
                avatar = 32.dp,
            )
        }
    }
}

// The end of a sheet to write in: under which name everyone will see it, and the button that posts it.
@Composable
internal fun SendRow(me: TalkMe?, sending: Boolean, ready: Boolean, label: String, onSend: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(Res.string.talks_posts_as, me?.name.orEmpty()),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
        )
        if (sending) InkCircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        InkButton(onSend, enabled = ready && !sending) { Text(label) }
    }
}

// The picked words marked as a spoiler, or an empty spoiler with the cursor in it when none are picked.
private fun TextFieldValue.hidden(): TextFieldValue {
    val picked = text.substring(selection.min, selection.max)
    val words = text.replaceRange(selection.min, selection.max, "~!$picked!~")
    val at = selection.min + 2
    return TextFieldValue(words, TextRange(if (picked.isEmpty()) at else at + picked.length + 2))
}
