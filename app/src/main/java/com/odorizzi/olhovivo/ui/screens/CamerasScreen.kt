package com.odorizzi.olhovivo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.odorizzi.olhovivo.App
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.clip
import com.odorizzi.olhovivo.auth.findActivity
import com.odorizzi.olhovivo.data.PreviewMode
import com.odorizzi.olhovivo.floating.Floating
import com.odorizzi.olhovivo.net.Reach
import com.odorizzi.olhovivo.net.Route
import com.odorizzi.olhovivo.net.rememberReachable
import com.odorizzi.olhovivo.netip.NetipPool
import com.odorizzi.olhovivo.util.t
import com.odorizzi.olhovivo.data.AppSettings
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.player.LiveStatus
import com.odorizzi.olhovivo.player.LiveStream
import com.odorizzi.olhovivo.player.LensView
import com.odorizzi.olhovivo.player.LiveVideoSurface
import com.odorizzi.olhovivo.player.ThumbCache
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.odorizzi.olhovivo.player.rememberLiveStream
import com.odorizzi.olhovivo.ui.components.CircleIcon
import com.odorizzi.olhovivo.ui.components.OutlinedCard
import com.odorizzi.olhovivo.ui.components.VideoPill
import com.odorizzi.olhovivo.ui.theme.LiveRed
import com.odorizzi.olhovivo.ui.theme.MonoSmall

@Composable
fun CamerasScreen(
    modifier: Modifier = Modifier,
    onAdd: () -> Unit,
    onOpen: (String, LensView) -> Unit,
    onEdit: (String) -> Unit,
    onSettings: (String) -> Unit,
    onFullscreen: (String) -> Unit = { onOpen(it, LensView.BOTH) },
    onPtz: (String) -> Unit = { onOpen(it, LensView.BOTH) }
) {
    val cameras by App.cameras.cameras.collectAsState()
    val settings by App.settings.state.collectAsState()
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var toDelete by remember { mutableStateOf<Camera?>(null) }
    val screenContext = LocalContext.current

    if (cameras.isEmpty()) {
        EmptyState(modifier, onAdd)
        return
    }

    val brands = cameras.map { it.brand }.distinct()
    val active = filter?.takeIf { f -> brands.any { it.name == f } }
    val visible = cameras.filter { active == null || it.brand.name == active }

    Column(modifier) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                BrandChip(t("Todas") + " (${cameras.size})", active == null) { filter = null }
            }
            items(brands, key = { it.name }) { brand ->
                BrandChip(brand.chip, active == brand.name) { filter = brand.name }
            }
        }
        val listMode = settings.previewMode == PreviewMode.LIST
        var refreshing by remember { mutableStateOf(false) }
        val refreshScope = androidx.compose.runtime.rememberCoroutineScope()
        @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                PreviewRefresh.refreshAll()
                refreshScope.launch { delay(1_500); refreshing = false }
            },
            modifier = Modifier.fillMaxSize()
        ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (listMode) 1 else settings.gridColumns.coerceIn(1, 2)),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (listMode) 8.dp else 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(visible, key = { it.id }) { cam ->
                CameraCard(
                    camera = cam,
                    settings = settings,
                    compact = settings.gridColumns > 1 && !listMode,
                    onOpen = { lens -> onOpen(cam.id, lens) },
                    onFullscreen = { onFullscreen(cam.id) },
                    onPtz = { onPtz(cam.id) },
                    onEdit = { onEdit(cam.id) },
                    onSettings = { onSettings(cam.id) },
                    onDelete = { toDelete = cam },
                    onMove = { delta -> App.cameras.move(cam.id, delta) }
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    t("Toque na imagem para abrir • câmeras de 2 lentes: dois toques na lente escolhida"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
            }
        }
        }
    }

    toDelete?.let { cam ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Remover câmera?") },
            text = { Text(t("\"%s\" sai deste aparelho. A câmera em si não é alterada.", cam.name)) },
            confirmButton = {
                TextButton(onClick = {
                    App.cameras.remove(cam.id)
                    ThumbCache.remove(screenContext, cam.id)
                    toDelete = null
                }) { Text(t("Remover"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun BrandChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        border = null
    )
}

@Composable
private fun EmptyState(modifier: Modifier, onAdd: () -> Unit) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircleIcon(Icons.Rounded.VideocamOff, size = 72.dp)
        Spacer(Modifier.height(16.dp))
        Text(t("Nenhuma câmera ainda"), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            t("Busque na sua rede Wi-Fi, leia o QR Code da etiqueta ou digite o IP. Funciona com ICSee, Yoosee, Xmeye, Intelbras e qualquer câmera ONVIF."),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAdd) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text("Adicionar câmera")
        }
        Spacer(Modifier.height(8.dp))
        val restore = rememberRestoreBackup()
        androidx.compose.material3.TextButton(onClick = restore) {
            Icon(Icons.Rounded.Restore, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(t("Restaurar backup"))
        }
    }
}

@Composable
private fun CameraCard(
    camera: Camera,
    settings: AppSettings,
    compact: Boolean,
    onOpen: (LensView) -> Unit,
    onFullscreen: () -> Unit,
    onPtz: () -> Unit,
    onEdit: () -> Unit,
    onSettings: () -> Unit,
    onDelete: () -> Unit,
    onMove: (Int) -> Unit
) {
    val context = LocalContext.current
    val mode = settings.previewMode
    // Em casa: IP local; fora (dados móveis): endereço externo.
    val target = rememberReachable(camera)
    val routes by Reach.routes.collectAsState()
    val remote = (routes[camera.id] == Route.REMOTE && camera.hasRemote) || target?.isCloudView == true
    var cloudPlayer by remember { mutableStateOf<com.odorizzi.olhovivo.p2p.CloudPlayer?>(null) }

    // Última imagem da câmera: aparece na hora, enquanto o vídeo conecta.
    var thumb by remember(camera.id) { mutableStateOf(ThumbCache.peek(camera.id)) }
    LaunchedEffect(camera.id) { if (thumb == null) thumb = ThumbCache.load(context, camera.id) }
    // Imagem parada / lista: conecta só até pegar uma imagem nova e desliga.
    // Atualiza no máximo a cada 1 minuto (rolar a lista não reconecta).
    var capturing by remember(camera.id, mode) { mutableStateOf(mode != PreviewMode.LIVE && PreviewRefresh.due(camera.id)) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(camera.id, mode) {
        if (mode == PreviewMode.LIVE) return@LaunchedEffect
        while (true) {
            delay(PreviewRefresh.waitMs(camera.id))
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && PreviewRefresh.due(camera.id)) {
                capturing = true
            } else delay(5_000)
        }
    }

    val wantStream = target != null && (mode == PreviewMode.LIVE || capturing)

    var muted by rememberSaveable(camera.id) { mutableStateOf(settings.startMuted) }
    var menu by remember { mutableStateOf(false) }
    var streamRef by remember { mutableStateOf<LiveStream?>(null) }
    val refreshTick by PreviewRefresh.tick.collectAsState()
    LaunchedEffect(refreshTick) {
        if (refreshTick == 0) return@LaunchedEffect
        if (mode == PreviewMode.LIVE) streamRef?.reconnect() else capturing = true
    }

    val thumbAspect = thumb?.let { it.width.toFloat() / it.height }
    val st = streamRef
    val dual = when (camera.lenses) {
        2 -> true
        1 -> false
        else -> (st?.looksDual() == true) || ((st == null || st.videoWidth == 0) && thumbAspect != null && thumbAspect < 1.2f)
    }
    val aspect = when {
        st != null && st.videoWidth > 0 && st.videoHeight > 0 -> st.videoWidth.toFloat() / st.videoHeight
        thumbAspect != null -> thumbAspect
        camera.lenses == 2 -> 16f / 18f
        else -> 16f / 9f
    }.coerceIn(0.5f, 2.4f)
    val openLens by rememberUpdatedState(onOpen)
    val isDual by rememberUpdatedState(dual)

    @Composable
    fun VideoBox(modifier: Modifier, small: Boolean) {
        Box(
            modifier = modifier
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { openLens(LensView.BOTH) },
                        onDoubleTap = { pos ->
                            openLens(
                                when {
                                    !isDual -> LensView.BOTH
                                    pos.y < size.height / 2f -> LensView.TOP
                                    else -> LensView.BOTTOM
                                }
                            )
                        }
                    )
                }
        ) {
            if (target != null && target.isCloudView) {
                // Fora de casa pela nuvem P2P: só no modo ao vivo (economiza dados).
                if (mode == PreviewMode.LIVE) {
                    val p = rememberCloudPlayer(target, hq = false, muted = muted)
                    LaunchedEffect(p) { cloudPlayer = p }
                    LaunchedEffect(muted) { p.setMuted(muted) }
                    CloudVideo(p, Modifier.fillMaxSize(), compact = true)
                } else {
                    LaunchedEffect(Unit) { cloudPlayer = null }
                }
            } else if (wantStream && target != null) {
                CardStream(
                    camera = camera,
                    target = target,
                    settings = settings,
                    muted = muted || mode != PreviewMode.LIVE,
                    onStream = { streamRef = it },
                    onThumb = { bmp ->
                        thumb = bmp
                        PreviewRefresh.done(camera.id)
                        if (mode != PreviewMode.LIVE) capturing = false
                    }
                )
            } else {
                LaunchedEffect(Unit) { streamRef = null }
            }
            val t0 = thumb
            val live = mode == PreviewMode.LIVE && (st?.status == LiveStatus.LIVE ||
                (target?.isCloudView == true && cloudPlayer?.status != com.odorizzi.olhovivo.p2p.CloudPlayer.Status.FAILED))
            if (!live && t0 != null) {
                Image(
                    bitmap = t0.asImageBitmap(),
                    contentDescription = null,
                    contentScale = if (small) ContentScale.Crop else ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            when {
                target == null -> CircularProgressIndicator(
                    color = Color.White, strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.Center).size(20.dp)
                )
                mode == PreviewMode.LIVE && st != null && (live || t0 == null) -> VideoOverlay(st, compact || small)
                capturing && st?.status != LiveStatus.ERROR -> CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(16.dp)
                )
                mode == PreviewMode.LIVE && st != null -> CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).size(18.dp)
                )
                t0 == null && st?.status == LiveStatus.ERROR -> VideoOverlay(st, true)
            }
            if (mode == PreviewMode.STATIC && !capturing && t0 != null && !small) {
                VideoPill(t("Imagem parada"), Modifier.align(Alignment.TopStart).padding(8.dp))
            }
            if (remote && !small) {
                VideoPill(t("Remoto"), Modifier.align(Alignment.BottomEnd).padding(8.dp))
            }
            if (dual && live) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.25f))
                )
                if (!compact) {
                    VideoPill(t("2 lentes"), Modifier.align(Alignment.BottomStart).padding(8.dp))
                }
            }
        }
    }

    @Composable
    fun Menu() {
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = t("Mais opções"))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (compact || mode != PreviewMode.LIVE) {
                    DropdownMenuItem(
                        text = { Text("Atualizar imagem") },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                        onClick = { menu = false; if (mode == PreviewMode.LIVE) streamRef?.reconnect() else capturing = true }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Tela cheia") },
                    leadingIcon = { Icon(Icons.Rounded.Fullscreen, null) },
                    onClick = { menu = false; onFullscreen() }
                )
                DropdownMenuItem(
                    text = { Text("Câmera flutuante") },
                    leadingIcon = { Icon(Icons.Rounded.PictureInPicture, null) },
                    onClick = {
                        menu = false
                        if (Floating.open(context, camera.id, LensView.BOTH)) context.findActivity()?.moveTaskToBack(true)
                    }
                )
                DropdownMenuItem(
                    text = { Text("Configurações da câmera") },
                    leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                    onClick = { menu = false; onSettings() }
                )
                DropdownMenuItem(
                    text = { Text("Editar conexão") },
                    leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                    onClick = { menu = false; onEdit() }
                )
                DropdownMenuItem(
                    text = { Text("Mover para cima") },
                    leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) },
                    onClick = { menu = false; onMove(-1) }
                )
                DropdownMenuItem(
                    text = { Text("Mover para baixo") },
                    leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null) },
                    onClick = { menu = false; onMove(1) }
                )
                DropdownMenuItem(
                    text = { Text(t("Remover"), color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; onDelete() }
                )
            }
        }
    }

    if (mode == PreviewMode.LIST) {
        // Lista compacta: miniatura pequena, nome e atalhos.
        OutlinedCard(padding = PaddingValues(0.dp)) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                VideoBox(
                    Modifier
                        .size(width = 112.dp, height = 72.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    small = true
                )
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(camera.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        camera.detail + if (remote) " • " + t("Remoto") else "",
                        style = MaterialTheme.typography.bodySmall.merge(MonoSmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (camera.hasPtz || NetipPool.likely(camera)) RoundIcon(Icons.Rounded.OpenWith, t("Controle PTZ")) { onPtz() }
                RoundIcon(Icons.Rounded.Fullscreen, t("Tela cheia")) { onFullscreen() }
                Menu()
            }
        }
        return
    }

    OutlinedCard(padding = PaddingValues(0.dp)) {
        VideoBox(Modifier.fillMaxWidth().aspectRatio(aspect), small = false)
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    camera.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!compact) {
                    Text(
                        camera.detail,
                        style = MaterialTheme.typography.bodySmall.merge(MonoSmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!compact) {
                if (mode == PreviewMode.LIVE && st?.status == LiveStatus.ERROR) {
                    FilledTonalButton(onClick = { st.reconnect() }) { Text("Reconectar") }
                } else {
                    if (mode == PreviewMode.LIVE) {
                        RoundIcon(if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, t("Áudio")) { muted = !muted }
                    }
                    if (camera.hasPtz || NetipPool.likely(camera)) RoundIcon(Icons.Rounded.OpenWith, t("Controle PTZ")) { onPtz() }
                    // Abre direto na tela cheia (deitada).
                    RoundIcon(Icons.Rounded.Fullscreen, t("Tela cheia")) { onFullscreen() }
                }
            }
            Menu()
        }
    }
}

/** O vídeo do cartão (RTSP leve); também guarda a última imagem da câmera. */
@Composable
private fun CardStream(
    camera: Camera,
    target: Camera,
    settings: AppSettings,
    muted: Boolean,
    onStream: (LiveStream?) -> Unit,
    onThumb: (android.graphics.Bitmap) -> Unit
) {
    val context = LocalContext.current
    val mainUrl = target.playUrl(sub = false)
    // Fora de casa usa sempre o fluxo leve (economiza dados móveis).
    val listUrl = target.playUrl(sub = settings.useSubstream || target.isRemoteView)
    val stream = rememberLiveStream(
        url = listUrl,
        forceTcp = settings.rtspTcp,
        muted = muted,
        fallbackUrl = mainUrl.takeIf { it != listUrl }
    )
    DisposableEffect(stream) {
        onStream(stream)
        onDispose { onStream(null) }
    }
    LaunchedEffect(muted, stream) { stream.setMuted(muted) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    val thumbCb by rememberUpdatedState(onThumb)
    LaunchedEffect(stream.status) {
        if (stream.status == LiveStatus.LIVE) {
            delay(1_500)
            val tv = playerView?.videoSurfaceView as? TextureView
            val w = stream.videoWidth
            val h = stream.videoHeight
            if (tv != null && w > 0 && h > 0) {
                tv.getBitmap(480, (480f * h / w).toInt().coerceAtLeast(1))?.let {
                    ThumbCache.save(context, camera.id, it)
                    thumbCb(it)
                }
            }
        }
    }
    LiveVideoSurface(stream, Modifier.fillMaxSize(), onView = { playerView = it })
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    FilledTonalIconButton(
        onClick = onClick,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
    }
}

/** Selos e avisos por cima da imagem (ao vivo, resolução, conectando, sem sinal). */
@Composable
fun VideoOverlay(stream: com.odorizzi.olhovivo.player.CameraStream, compact: Boolean = false) {
    Box(Modifier.fillMaxSize()) {
        when (stream.status) {
            LiveStatus.LIVE -> {
                VideoPill(t("AO VIVO"), Modifier.align(Alignment.TopStart).padding(8.dp), dot = LiveRed)
                if (stream.resolution.isNotBlank()) {
                    VideoPill(stream.resolution, Modifier.align(Alignment.TopEnd).padding(8.dp))
                }
            }
            LiveStatus.CONNECTING, LiveStatus.PAUSED -> Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
                if (!compact) {
                    Spacer(Modifier.height(8.dp))
                    Text("Conectando…", color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
            }
            LiveStatus.ERROR -> Column(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    Icons.Rounded.WifiOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stream.errorMessage.ifBlank { t("Sem sinal") },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                if (!compact) {
                    Text(
                        t("Tentando de novo…"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        }
    }
}

/** Imagem parada da lista: quando cada câmera pegou a última foto, e o "puxar para atualizar". */
object PreviewRefresh {
    private const val EVERY_MS = 60_000L
    private val last = java.util.concurrent.ConcurrentHashMap<String, Long>()
    val tick = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun due(id: String) = System.currentTimeMillis() - (last[id] ?: 0L) >= EVERY_MS
    fun waitMs(id: String) = (EVERY_MS - (System.currentTimeMillis() - (last[id] ?: 0L))).coerceIn(1_000L, EVERY_MS)
    fun done(id: String) { last[id] = System.currentTimeMillis() }
    fun refreshAll() { last.clear(); tick.value++ }
}
