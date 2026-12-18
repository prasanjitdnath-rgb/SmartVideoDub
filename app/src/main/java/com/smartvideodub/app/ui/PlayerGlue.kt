package com.smartvideodub.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.smartvideodub.app.player.InPagePlayer
import com.smartvideodub.app.player.PlayerRegistry

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun setSystemBars(act: Activity, show: Boolean) {
    val c = WindowCompat.getInsetsController(act.window, act.window.decorView)
    c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (show) c.show(WindowInsetsCompat.Type.systemBars()) else c.hide(WindowInsetsCompat.Type.systemBars())
}

/** Creates the PJ Player for [uri] and releases it when the screen leaves composition. */
@Composable
fun rememberInPagePlayer(uri: Uri?, title: String, autoPlay: Boolean, onSave: (() -> Unit)? = null): InPagePlayer? {
    val ctx = LocalContext.current
    val act = remember(ctx) { ctx.findActivity() }
    val player = remember(uri) {
        if (uri == null || act == null) null
        else InPagePlayer(
            act = act,
            root = act.findViewById<ViewGroup>(android.R.id.content),
            title = title,
            uri = uri,
            onFullChanged = { full -> setSystemBars(act, !full) },
            autoPlay = autoPlay,
            onSave = onSave
        )
    }
    DisposableEffect(player) {
        if (player != null) PlayerRegistry.current = player
        onDispose {
            if (player != null) {
                player.close()
                if (PlayerRegistry.current === player) PlayerRegistry.current = null
            }
        }
    }
    return player
}

/** An empty black slot in the layout; the player draws itself exactly over it. */
@Composable
fun PlayerSlot(player: InPagePlayer?, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val root = remember(ctx) { ctx.findActivity()?.findViewById<ViewGroup>(android.R.id.content) }
    Box(
        modifier.background(Color.Black).onGloballyPositioned { c ->
            val p = player ?: return@onGloballyPositioned
            val r = root ?: return@onGloballyPositioned
            val b = c.boundsInWindow()
            val loc = IntArray(2)
            r.getLocationInWindow(loc)
            p.place(b.left - loc[0], b.top - loc[1], b.width, b.height, 0f, r.height.toFloat())
        }
    )
}
