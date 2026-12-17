package com.smartvideodub.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.smartvideodub.app.DubViewModel
import com.smartvideodub.app.UiState
import java.io.File

@Composable
fun ResultScreen(ui: UiState, vm: DubViewModel) {
    val ctx = LocalContext.current
    val path = ui.resultPath ?: return
    val exo = remember { ExoPlayer.Builder(ctx).build() }
    DisposableEffect(exo) { onDispose { exo.release() } }
    LaunchedEffect(path) {
        exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
        exo.prepare()
        exo.playWhenReady = true
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        ScreenHeader("Dubbed video", onBack = { vm.back() })
        AndroidView(
            factory = { c -> PlayerView(c).apply { player = exo; setBackgroundColor(android.graphics.Color.BLACK) } },
            modifier = Modifier.fillMaxWidth().height(300.dp)
        )
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ui.error?.let { Banner(it, true) { vm.dismissError() } }
            Text(
                "The dub and the original sound are mixed into one audio track that is exactly as long as the picture. The video stream itself was not re-encoded.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ui.savedTo?.let { Text("Saved to $it", style = MaterialTheme.typography.bodyMedium, color = Pal.Dub) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryButton("Save to gallery", Icons.Rounded.Download, Modifier.weight(1f)) { vm.saveResult() }
                SecondaryButton("Share", Icons.Rounded.Share, Modifier.weight(1f)) {
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File(path))
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "video/mp4"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    ctx.startActivity(Intent.createChooser(send, "Share dubbed video"))
                }
            }
            TextButton({ vm.back() }) { Text("Back to editing") }
        }
    }
}
