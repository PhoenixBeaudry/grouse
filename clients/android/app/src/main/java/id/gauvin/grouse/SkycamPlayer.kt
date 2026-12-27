// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import android.media.MediaMetadataRetriever
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

@Composable
internal fun SkycamClip(url: String, label: String = "Play SkyCam clip") {
    val browser = LocalUriHandler.current
    var open by remember(url) { mutableStateOf(false) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(
                onClick = { error = null; open = !open },
                modifier = Modifier.weight(1f, fill = false),
            ) {
                Icon(if (open) Icons.Filled.Close else Icons.Filled.PlayArrow, contentDescription = null)
                Text(if (open) "Close clip" else label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = {
                try {
                    browser.openUri(url)
                } catch (_: IllegalArgumentException) {
                    error = "Could not open a browser."
                }
            }) { Icon(Icons.Filled.Download, contentDescription = "Download in browser") }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (open) SkycamPlayback(url) { message -> error = message; open = false }
    }
}

@Composable
private fun SkycamPlayback(url: String, close: (String?) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf<File?>(null) }
    var player by remember { mutableStateOf<VideoView?>(null) }
    var prepared by remember { mutableStateOf(false) }
    var frameMs by remember { mutableStateOf<Int?>(null) }

    DisposableEffect(url, lifecycle) {
        val load = scope.launch {
            try {
                file = loadSkycamClip(context.cacheDir, url)
            } catch (e: IOException) {
                if (isActive) close(e.message ?: "Could not load this SkyCam clip.")
            }
        }
        fun release() {
            load.cancel()
            player?.setMediaController(null)
            player?.stopPlayback()
            player = null
            file?.delete()
            file = null
        }
        // The activity can stop before Compose gets another frame to remove this row.
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                release()
                close(null)
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            release()
        }
    }

    val clip = file
    if (clip == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    AndroidView(
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        factory = { ctx ->
            VideoView(ctx).apply {
                player = this
                setMediaController(MediaController(ctx))
                setOnPreparedListener { prepared = true }
                setOnErrorListener { _, _, _ ->
                    close("This clip cannot play here. Try downloading it in your browser.")
                    true
                }
                setVideoPath(clip.absolutePath)
                start()
            }
        },
    )
    TextButton(enabled = prepared, onClick = {
        player?.let {
            it.pause()
            frameMs = it.currentPosition
        }
    }) { Text("View frame") }
    frameMs?.let { SkycamFrame(clip, it) { frameMs = null } }
}

@Composable
private fun SkycamFrame(file: File, positionMs: Int, dismiss: () -> Unit) {
    val frame by produceState<Result<android.graphics.Bitmap>?>(null, file, positionMs) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    checkNotNull(retriever.getFrameAtTime(
                        positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST,
                    ))
                } finally {
                    retriever.release()
                }
            }
        }
    }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).clickable(onClickLabel = "Close frame", onClick = dismiss),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = frame?.getOrNull()
            when {
                bitmap != null -> Image(bitmap.asImageBitmap(), "SkyCam frame",
                    Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                frame == null -> CircularProgressIndicator()
                else -> Text("Could not show this frame.", color = Color.White)
            }
        }
    }
}
