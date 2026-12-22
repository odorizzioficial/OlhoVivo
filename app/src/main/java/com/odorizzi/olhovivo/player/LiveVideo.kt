package com.odorizzi.olhovivo.player

import android.view.LayoutInflater
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.ui.PlayerView
import com.odorizzi.olhovivo.R

/**
 * Cria (e solta ao sair da tela) o fluxo de uma câmera. Para quando o app vai
 * para o fundo e volta sozinho quando ele reaparece.
 */
@Composable
fun rememberLiveStream(url: String, forceTcp: Boolean, muted: Boolean, fallbackUrl: String? = null): LiveStream {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stream = remember(url, forceTcp, fallbackUrl) {
        LiveStream(context.applicationContext, url, forceTcp, muted, scope, fallbackUrl)
    }
    DisposableEffect(stream) {
        onDispose { stream.release() }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, stream) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> stream.pause()
                Lifecycle.Event.ON_START -> stream.resume()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return stream
}

/** A imagem da câmera. [onView] entrega a PlayerView (usada para tirar foto). */
@Composable
fun LiveVideoSurface(
    stream: LiveStream,
    modifier: Modifier = Modifier,
    onView: (PlayerView) -> Unit = {}
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(R.layout.live_player_view, null, false) as PlayerView).also {
                it.player = stream.player
                onView(it)
            }
        },
        update = { view ->
            if (view.player !== stream.player) view.player = stream.player
        },
        onRelease = { view -> view.player = null }
    )
}
