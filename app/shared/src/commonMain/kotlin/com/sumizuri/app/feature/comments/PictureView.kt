package com.sumizuri.app.feature.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.sumizuri.app.core.quietly
import com.sumizuri.app.shared.resources.Res
import com.sumizuri.app.shared.resources.close
import com.sumizuri.app.shared.resources.talks_picture
import com.sumizuri.app.shared.resources.talks_picture_site
import com.sumizuri.app.ui.kit.image.imageRequest
import com.sumizuri.app.ui.language.stringResource

private const val MostZoom = 5f
private const val TapZoom = 2.5f

// A picture of a comment over the whole window. Two fingers or two taps make it bigger, and a tap beside its buttons closes it. Its site is opened only when it is one that may be.
@Composable
internal fun PictureView(address: String, site: String?, onClose: () -> Unit) {
    val uri = LocalUriHandler.current
    var zoom by remember { mutableFloatStateOf(1f) }
    var moved by remember { mutableStateOf(Offset.Zero) }
    var room by remember { mutableStateOf(IntSize.Zero) }

    // The spot under the fingers stays where it is, and moving stops at the edges, so the picture never leaves the window.
    fun to(next: Float, at: Offset, by: Offset = Offset.Zero) {
        val was = zoom
        zoom = next.coerceIn(1f, MostZoom)
        val spot = at - Offset(room.width / 2f, room.height / 2f)
        val now = spot - (spot - moved) * (zoom / was) + by
        val far = Offset(room.width * (zoom - 1) / 2, room.height * (zoom - 1) / 2)
        moved = Offset(now.x.coerceIn(-far.x, far.x), now.y.coerceIn(-far.y, far.y))
    }
    val pinch = rememberTransformableState { at, by, pan, _ -> to(zoom * by, at, pan) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { quietly { focus.requestFocus() } }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .onSizeChanged { room = it }
                .onKeyEvent { event ->
                    (event.key == Key.Escape && event.type == KeyEventType.KeyDown).also { if (it) onClose() }
                }.focusRequester(focus)
                .focusable()
                .transformable(pinch, canPan = { zoom > 1f })
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { to(if (zoom > 1f) 1f else TapZoom, it) }) {
                        if (zoom > 1f) to(1f, it) else onClose()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                imageRequest(address, original = true),
                stringResource(Res.string.talks_picture),
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = moved.x
                    translationY = moved.y
                },
                contentScale = ContentScale.Fit,
            )
            Row(
                Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                site?.let {
                    RoundKey(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(Res.string.talks_picture_site)) {
                        quietly { uri.openUri(it) }
                    }
                }
                RoundKey(Icons.Outlined.Close, stringResource(Res.string.close), onClose)
            }
        }
    }
}

@Composable
private fun RoundKey(icon: ImageVector, says: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).size(44.dp)) {
        Icon(icon, says, tint = Color.White)
    }
}
