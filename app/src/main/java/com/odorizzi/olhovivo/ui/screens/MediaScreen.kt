package com.odorizzi.olhovivo.ui.screens

import android.app.Activity
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.netip.NetipPool
import com.odorizzi.olhovivo.ui.components.CircleIcon
import com.odorizzi.olhovivo.ui.components.OutlinedCard
import com.odorizzi.olhovivo.ui.components.PillTabs
import com.odorizzi.olhovivo.ui.theme.MonoSmall
import com.odorizzi.olhovivo.util.MediaItem
import com.odorizzi.olhovivo.util.MediaRepo
import com.odorizzi.olhovivo.util.Snapshot
import com.odorizzi.olhovivo.util.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Mídia: as fotos e vídeos do app, separados por câmera (cada câmera tem as
 * pastas Fotos e Vídeos), e as gravações do cartão de memória das câmeras,
 * com filtro por data e horário. Dá para ver, passar de um para o outro
 * arrastando para o lado, compartilhar e excluir (um, vários ou todos).
 */
@Composable
fun MediaScreen(modifier: Modifier = Modifier) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var reload by remember { mutableIntStateOf(0) }
    /** Visualizador aberto: lista e posição. */
    var viewer by remember { mutableStateOf<Pair<List<MediaItem>, Int>?>(null) }
    var viewerCard by remember { mutableStateOf<CardViewerData?>(null) }

    viewer?.let { (list, index) ->
        MediaViewer(
            items = list,
            startIndex = index,
            onClose = { viewer = null },
            onDeleted = { deleted ->
                reload++
                val rest = list - deleted
                viewer = if (rest.isEmpty()) null else rest to list.indexOf(deleted).coerceAtMost(rest.lastIndex)
            }
        )
        return
    }
    viewerCard?.let { data ->
        MediaViewer(
            items = data.items,
            startIndex = data.index,
            onClose = { viewerCard = null },
            onDeleted = { },
            cardCamera = data.camera,
            onSaved = { reload++ }
        )
        return
    }

    Column(modifier) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(t("Mídia"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            PillTabs(listOf(t("No celular"), t("Cartão da câmera")), tab, { tab = it })
        }
        if (tab == 0) {
            PhoneMedia(reload, onReload = { reload++ }, onOpen = { list, i -> viewer = list to i })
        } else {
            CardRecordings(onOpen = { viewerCard = it })
        }
    }
}

private class CardViewerData(val camera: Camera, val items: List<MediaItem>, val index: Int)

// =========================== No celular ===========================

@Composable
private fun PhoneMedia(reload: Int, onReload: () -> Unit, onOpen: (List<MediaItem>, Int) -> Unit) {
    val context = LocalContext.current
    val items by produceState<List<MediaItem>?>(null, reload) { value = MediaRepo.list(context) }
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    val list = items

    if (list == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (list.isEmpty()) {
        EmptyMedia()
        return
    }
    val f = folder
    if (f != null && list.any { it.camera == f }) {
        BackHandler { folder = null }
        CameraFolder(
            name = f,
            items = list.filter { it.camera == f },
            onBack = { folder = null },
            onReload = onReload,
            onOpen = onOpen
        )
        return
    }

    // Pastas: uma por câmera
    val groups = list.groupBy { it.camera }.toList().sortedByDescending { (_, v) -> v.maxOf { it.date } }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(groups, key = { it.first }) { (name, group) ->
            FolderCard(name, group) { folder = name }
        }
    }
}

@Composable
private fun EmptyMedia() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircleIcon(Icons.Rounded.PhotoLibrary, size = 72.dp)
        Spacer(Modifier.height(16.dp))
        Text(t("Nada por aqui ainda"), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            t("As fotos e vídeos que você tirar na tela da câmera, e as gravações baixadas do cartão, aparecem aqui, numa pasta para cada câmera."),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FolderCard(name: String, items: List<MediaItem>, onClick: () -> Unit) {
    val context = LocalContext.current
    val cover = items.first()
    val thumb by produceState<Bitmap?>(null, cover.uri) { value = MediaRepo.thumbnail(context, cover) }
    val photos = items.count { !it.isVideo }
    val videos = items.size - photos
    Column(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.3f).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            thumb?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            Icon(
                Icons.Rounded.Folder, contentDescription = null, tint = Color.White,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.4f), CircleShape).padding(6.dp).size(18.dp)
            )
        }
        Column(Modifier.padding(12.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                t("%d fotos • %d vídeos", photos, videos),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Pasta de uma câmera: Fotos / Vídeos, seleção para excluir ou compartilhar. */
@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CameraFolder(
    name: String,
    items: List<MediaItem>,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onOpen: (List<MediaItem>, Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sub by rememberSaveable { mutableIntStateOf(0) }
    val shown = items.filter { if (sub == 0) !it.isVideo else it.isVideo }
    var selected by remember { mutableStateOf(setOf<android.net.Uri>()) }
    val selecting = selected.isNotEmpty()
    var confirm by remember { mutableStateOf<List<MediaItem>?>(null) }

    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) Toast.makeText(context, t("Excluído"), Toast.LENGTH_SHORT).show()
        onReload()
    }

    fun delete(list: List<MediaItem>) {
        scope.launch {
            val failed = MediaRepo.deleteMany(context, list)
            selected = emptySet()
            val req = MediaRepo.deleteRequest(context, failed)
            if (req != null) {
                deleteLauncher.launch(IntentSenderRequest.Builder(req.intentSender).build())
            } else {
                Toast.makeText(
                    context,
                    if (failed.isEmpty()) t("Excluído") else t("Alguns arquivos não puderam ser excluídos"),
                    Toast.LENGTH_SHORT
                ).show()
                onReload()
            }
        }
    }

    BackHandler(enabled = selecting) { selected = emptySet() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selecting) {
                IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Rounded.Close, t("Cancelar")) }
                Text(t("%d selecionados", selected.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { selected = shown.map { it.uri }.toSet() }) { Icon(Icons.Rounded.SelectAll, t("Selecionar tudo")) }
                IconButton(onClick = { runCatching { MediaRepo.shareMany(context, shown.filter { it.uri in selected }) } }) {
                    Icon(Icons.Rounded.Share, t("Compartilhar"))
                }
                IconButton(onClick = { confirm = shown.filter { it.uri in selected } }) {
                    Icon(Icons.Rounded.Delete, t("Excluir"), tint = MaterialTheme.colorScheme.error)
                }
            } else {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("Voltar")) }
                Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (shown.isNotEmpty()) {
                    TextButton(onClick = { selected = setOf(shown.first().uri) }) { Text(t("Selecionar")) }
                    IconButton(onClick = { confirm = shown }) {
                        Icon(Icons.Rounded.DeleteSweep, t("Excluir tudo"), tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        PillTabs(
            listOf(t("Fotos") + " (${items.count { !it.isVideo }})", t("Vídeos") + " (${items.count { it.isVideo }})"),
            sub, { sub = it; selected = emptySet() },
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        if (shown.isEmpty()) {
            Text(
                if (sub == 0) t("Nenhuma foto desta câmera.") else t("Nenhum vídeo desta câmera."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp)
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // Agrupa por dia
                val byDay = shown.groupBy { dayLabel(it.date) }
                byDay.forEach { (day, dayItems) ->
                    item(span = { GridItemSpan(maxLineSpan) }, key = "h_$day") {
                        Text(day, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                    }
                    items(dayItems, key = { it.uri.toString() }) { item ->
                        val isSel = item.uri in selected
                        MediaTile(
                            item = item,
                            selecting = selecting,
                            selected = isSel,
                            onClick = {
                                if (selecting) selected = if (isSel) selected - item.uri else selected + item.uri
                                else onOpen(shown, shown.indexOf(item))
                            },
                            onLongClick = { selected = selected + item.uri }
                        )
                    }
                }
            }
        }
    }

    confirm?.let { list ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (list.size == 1) t("Excluir do celular?") else t("Excluir %d arquivos?", list.size)) },
            text = { Text(t("Os arquivos serão apagados deste aparelho. Não dá para desfazer.")) },
            confirmButton = {
                TextButton(onClick = { confirm = null; delete(list) }) { Text(t("Excluir"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(t("Cancelar")) } }
        )
    }
}

private fun dayLabel(ms: Long): String {
    val today = Calendar.getInstance()
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    val sameDay = today.get(Calendar.YEAR) == c.get(Calendar.YEAR) && today.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)
    if (sameDay) return t("Hoje")
    today.add(Calendar.DAY_OF_YEAR, -1)
    if (today.get(Calendar.YEAR) == c.get(Calendar.YEAR) && today.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)) return t("Ontem")
    return SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(ms))
}

@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaTile(item: MediaItem, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(null, item.uri) { value = MediaRepo.thumbnail(context, item) }
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        thumb?.let {
            Image(it.asImageBitmap(), contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (item.isVideo) {
            Box(
                Modifier.align(Alignment.Center).size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.PlayArrow, contentDescription = t("Vídeo"), tint = Color.White) }
        }
        if (selecting) {
            Icon(
                if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.3f), CircleShape)
            )
        }
    }
}

// =========================== Visualizador ===========================

/**
 * Foto ou vídeo em tela cheia. Arraste para o lado para ir ao próximo/anterior.
 * Vídeo: agulha para avançar e voltar, play/pausa e volume.
 * [cardCamera] != null: arquivo baixado do cartão (botão Salvar no celular).
 */
@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaViewer(
    items: List<MediaItem>,
    startIndex: Int,
    onClose: () -> Unit,
    onDeleted: (MediaItem) -> Unit,
    cardCamera: Camera? = null,
    onSaved: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    val pager = rememberPagerState(initialPage = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))) { items.size }
    BackHandler { onClose() }
    val current = items.getOrNull(pager.currentPage) ?: run { onClose(); return }

    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) onDeleted(current)
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = t("Voltar"), tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(current.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${pager.currentPage + 1} / ${items.size}",
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        HorizontalPager(
            state = pager,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            key = { items[it].uri.toString() }
        ) { page ->
            val item = items[page]
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (item.isVideo) {
                    if (page == pager.settledPage) VideoPage(item) else VideoPoster(item)
                } else {
                    val bmp by produceState<Bitmap?>(null, item.uri) { value = MediaRepo.fullImage(context, item) }
                    bmp?.let { Image(it.asImageBitmap(), contentDescription = item.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                        ?: CircularProgressIndicator(color = Color.White)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { runCatching { MediaRepo.share(context, current) } },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(t("Compartilhar"))
            }
            if (cardCamera != null) {
                FilledTonalButton(onClick = {
                    scope.launch {
                        val f = current.file ?: return@launch
                        val ok = if (current.isVideo) {
                            val copy = File(context.cacheDir, "save_${System.currentTimeMillis()}.mp4")
                            withContext(Dispatchers.IO) { f.copyTo(copy, overwrite = true) }
                            Snapshot.saveVideo(context, copy, cardCamera.name, "${cardCamera.name}_cartao")
                        } else {
                            val bmp = withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(f.absolutePath) }
                            bmp != null && Snapshot.save(context, bmp, cardCamera.name)
                        }
                        Toast.makeText(
                            context,
                            if (ok) t("Salvo na pasta da câmera em Mídia") else t("Não foi possível salvar"),
                            Toast.LENGTH_SHORT
                        ).show()
                        if (ok) onSaved()
                    }
                }) {
                    Icon(Icons.Rounded.Download, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(t("Salvar"))
                }
            } else {
                FilledTonalButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Rounded.Delete, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(t("Excluir"))
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(t("Excluir do celular?")) },
            text = { Text(t("\"%s\" será apagado deste aparelho. Não dá para desfazer.", current.name)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    val item = current
                    scope.launch {
                        val failed = MediaRepo.deleteMany(context, listOf(item))
                        val req = MediaRepo.deleteRequest(context, failed)
                        when {
                            failed.isEmpty() -> {
                                Toast.makeText(context, t("Excluído"), Toast.LENGTH_SHORT).show()
                                onDeleted(item)
                            }
                            req != null -> deleteLauncher.launch(IntentSenderRequest.Builder(req.intentSender).build())
                            else -> Toast.makeText(context, t("Não foi possível excluir"), Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text(t("Excluir"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("Cancelar")) } }
        )
    }
}

@Composable
private fun VideoPoster(item: MediaItem) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(null, item.uri) { value = MediaRepo.thumbnail(context, item, 720) }
    thumb?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
}

/** Player com agulha (avançar/voltar), play/pausa e volume. */
@OptIn(UnstableApi::class)
@Composable
private fun VideoPage(item: MediaItem) {
    val context = LocalContext.current
    val player = remember(item.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(item.uri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var seeking by remember { mutableStateOf(false) }
    var seekTo by remember { mutableFloatStateOf(0f) }
    var volume by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(player) {
        while (true) {
            if (!seeking) position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.takeIf { it > 0 } ?: 0L
            playing = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
            delay(200)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().clickable {
            if (player.isPlaying) player.pause() else {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                player.play()
            }
        }) {
            AndroidView(
                factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = false } },
                modifier = Modifier.fillMaxSize()
            )
            if (!playing) {
                Box(
                    Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.PlayArrow, contentDescription = t("Reproduzir"), tint = Color.White, modifier = Modifier.size(40.dp)) }
            }
        }
        // Agulha
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                if (player.isPlaying) player.pause() else {
                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                    player.play()
                }
            }) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White)
            }
            Text(timeText(if (seeking) (seekTo * duration).toLong() else position), color = Color.White, style = MaterialTheme.typography.labelSmall)
            Slider(
                value = if (seeking) seekTo else if (duration > 0) position.toFloat() / duration else 0f,
                onValueChange = { seeking = true; seekTo = it },
                onValueChangeFinished = {
                    player.seekTo((seekTo * duration).toLong())
                    position = (seekTo * duration).toLong()
                    seeking = false
                },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            Text(timeText(duration), color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
        // Volume
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                volume = if (volume > 0f) 0f else 1f
                player.volume = volume
            }) {
                Icon(
                    if (volume == 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = t("Volume"), tint = Color.White
                )
            }
            Slider(
                value = volume,
                onValueChange = { volume = it; player.volume = it },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
        }
    }
}

private fun timeText(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
}

// ======================= Cartão de memória da câmera =======================

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun CardRecordings(onOpen: (CardViewerData) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cameras by App.cameras.cameras.collectAsState()
    val nativeCams = cameras.filter { NetipPool.likely(it) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = nativeCams.firstOrNull { it.id == selectedId }

    if (nativeCams.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            CircleIcon(Icons.Rounded.SdCard, size = 72.dp)
            Spacer(Modifier.height(16.dp))
            Text(
                t("As gravações do cartão funcionam com câmeras ICSee/Xmeye. Adicione uma para ver aqui."),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        return
    }

    // Pastas: uma por câmera
    if (camera == null) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(nativeCams, key = { it.id }) { cam ->
                OutlinedCard(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { selectedId = cam.id }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircleIcon(Icons.Rounded.SdCard, size = 44.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(cam.name, style = MaterialTheme.typography.titleMedium)
                            Text(t("Fotos e vídeos do cartão"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        return
    }
    BackHandler { selectedId = null }

    var sub by rememberSaveable { mutableIntStateOf(0) } // 0 vídeos, 1 fotos
    var dayMs by rememberSaveable { mutableLongStateOf(startOfToday()) }
    var hourFrom by rememberSaveable { mutableFloatStateOf(0f) }
    var hourTo by rememberSaveable { mutableFloatStateOf(24f) }
    var pickDate by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<JSONObject>?>(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmClear by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(camera.id, dayMs, sub, reload) {
        files = null
        error = ""
        selected = emptySet()
        val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(dayMs))
        val r = runCatching {
            NetipPool.use(camera) { it.findFiles("$d 00:00:00", "$d 23:59:59", type = if (sub == 0) "h264" else "jpg") }
        }
        files = r.getOrNull()?.sortedByDescending { it.optString("BeginTime") } ?: emptyList()
        error = r.exceptionOrNull()?.message.orEmpty()
    }
    val filtered = files?.filter { f ->
        val h = f.optString("BeginTime").takeLast(8).take(5).split(":").let { (it.getOrNull(0)?.toIntOrNull() ?: 0) + (it.getOrNull(1)?.toIntOrNull() ?: 0) / 60f }
        h >= hourFrom && h <= hourTo
    }

    /** Baixa vários arquivos do cartão para o cache. */
    suspend fun fetch(list: List<JSONObject>): List<MediaItem> {
        val out = mutableListOf<MediaItem>()
        list.forEachIndexed { idx, file ->
            busy = file.optString("FileName")
            progress = 0f
            val expected = (file.optString("FileLength").removePrefix("0x").toLongOrNull(16) ?: 0L) * 1024
            val video = sub == 0
            val raw = File(context.cacheDir, "sd_${System.currentTimeMillis()}.bin")
            val dest = File(context.cacheDir, "card/" + safeName(file.optString("BeginTime")) + if (video) ".mp4" else ".jpg").apply { parentFile?.mkdirs() }
            val ok = if (dest.exists() && dest.length() > 0) true else withContext(Dispatchers.IO) {
                runCatching {
                    val c = NetipPool.newClient(camera, readReplies = false)
                    c.connect()
                    try {
                        raw.outputStream().buffered().use { o ->
                            c.download(file, o) { bytes ->
                                if (expected > 0) progress = ((idx + (bytes.toFloat() / expected).coerceIn(0f, 0.95f)) / list.size)
                            }
                        }
                    } finally {
                        c.close()
                    }
                    if (video) MediaRepo.xmToMp4(raw, dest) else extractJpeg(raw, dest)
                }.getOrDefault(false).also { raw.delete() }
            }
            if (ok) {
                out += MediaItem(MediaRepo.fileUri(context, dest), dest.name, video, dest.lastModified(), dest.length(), camera.name, dest)
            }
        }
        busy = null
        return out
    }

    fun open(file: JSONObject) {
        scope.launch {
            val got = fetch(listOf(file))
            if (got.isEmpty()) Toast.makeText(context, t("Não foi possível baixar do cartão"), Toast.LENGTH_LONG).show()
            else onOpen(CardViewerData(camera, got, 0))
        }
    }

    fun saveSelected() {
        val list = filtered.orEmpty().filter { it.optString("FileName") in selected }
        scope.launch {
            val got = fetch(list)
            var saved = 0
            got.forEach { item ->
                val f = item.file ?: return@forEach
                val ok = if (item.isVideo) {
                    val copy = File(context.cacheDir, "save_${System.currentTimeMillis()}.mp4")
                    withContext(Dispatchers.IO) { f.copyTo(copy, overwrite = true) }
                    Snapshot.saveVideo(context, copy, camera.name, "${camera.name}_cartao")
                } else {
                    val bmp = withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(f.absolutePath) }
                    bmp != null && Snapshot.save(context, bmp, camera.name)
                }
                if (ok) saved++
            }
            selected = emptySet()
            Toast.makeText(context, t("%d salvos na pasta da câmera", saved), Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected.isNotEmpty()) {
                IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Rounded.Close, t("Cancelar")) }
                Text(t("%d selecionados", selected.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { selected = filtered.orEmpty().map { it.optString("FileName") }.toSet() }) { Icon(Icons.Rounded.SelectAll, t("Selecionar tudo")) }
                IconButton(onClick = { saveSelected() }, enabled = busy == null) { Icon(Icons.Rounded.Download, t("Salvar no celular")) }
            } else {
                IconButton(onClick = { selectedId = null }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("Voltar")) }
                Text(camera.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = { confirmClear = true }) {
                    Icon(Icons.Rounded.DeleteSweep, t("Apagar tudo do cartão"), tint = MaterialTheme.colorScheme.error)
                }
            }
        }
        PillTabs(listOf(t("Vídeos"), t("Fotos")), sub, { sub = it }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        // Data (dia, mês, ano) e horário
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(onClick = { pickDate = true }) {
                Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(dayMs)))
            }
            Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "${hourText(hourFrom)} – ${hourText(hourTo)}",
                style = MaterialTheme.typography.labelLarge.merge(MonoSmall),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        RangeSlider(
            value = hourFrom..hourTo,
            onValueChange = { r -> hourFrom = r.start; hourTo = r.endInclusive },
            valueRange = 0f..24f,
            steps = 47,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        busy?.let {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text(t("Baixando do cartão…"), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
        }
        val list = filtered
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error.isNotBlank() -> Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            list.isEmpty() -> Text(
                t("Nenhuma gravação nesse dia e horário (ou a câmera está sem cartão de memória)."),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
            else -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(list, key = { it.optString("FileName") }) { f ->
                    val name = f.optString("FileName")
                    val isSel = name in selected
                    RecordingRow(
                        file = f,
                        video = sub == 0,
                        selecting = selected.isNotEmpty(),
                        selected = isSel,
                        loading = busy == name,
                        onClick = {
                            when {
                                selected.isNotEmpty() -> selected = if (isSel) selected - name else selected + name
                                busy == null -> open(f)
                            }
                        },
                        onLongClick = { selected = selected + name }
                    )
                }
            }
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = toUtcMidnight(dayMs))
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { dayMs = fromUtcMidnight(it) }
                    pickDate = false
                }) { Text(t("OK")) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(t("Cancelar")) } }
        ) { DatePicker(state = state) }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(t("Apagar tudo do cartão?")) },
            text = {
                Text(t("Todas as gravações e fotos do cartão de memória de \"%s\" serão apagadas. As câmeras não deixam apagar um arquivo só; para guardar algum, salve no celular antes.", camera.name))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        val r = runCatching { NetipPool.use(camera) { it.clearCard() } }
                        Toast.makeText(
                            context,
                            if (r.isSuccess) t("Cartão apagado") else t("A câmera não aceitou: %s", r.exceptionOrNull()?.message.orEmpty()),
                            Toast.LENGTH_LONG
                        ).show()
                        reload++
                    }
                }) { Text(t("Apagar tudo"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(t("Cancelar")) } }
        )
    }
}

private fun hourText(h: Float): String {
    val total = (h * 60).toInt().coerceIn(0, 24 * 60)
    return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
}

private fun startOfToday(): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** O seletor de data trabalha em UTC; o app, no fuso do celular. */
private fun toUtcMidnight(localMs: Long): Long {
    val c = Calendar.getInstance().apply { timeInMillis = localMs }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

private fun fromUtcMidnight(utcMs: Long): Long {
    val u = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMs }
    return Calendar.getInstance().apply {
        clear()
        set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

private fun safeName(s: String) = s.replace(Regex("[^0-9A-Za-z]+"), "_").trim('_').ifBlank { System.currentTimeMillis().toString() }

/** As fotos do cartão vêm dentro do formato da câmera: recorta o JPEG. */
private fun extractJpeg(raw: File, dest: File): Boolean {
    val bytes = raw.readBytes()
    var start = -1
    for (i in 0 until bytes.size - 2) {
        if (bytes[i] == 0xFF.toByte() && bytes[i + 1] == 0xD8.toByte() && bytes[i + 2] == 0xFF.toByte()) { start = i; break }
    }
    if (start < 0) return false
    var end = bytes.size
    for (i in bytes.size - 2 downTo start) {
        if (bytes[i] == 0xFF.toByte() && bytes[i + 1] == 0xD9.toByte()) { end = i + 2; break }
    }
    dest.writeBytes(bytes.copyOfRange(start, end))
    return true
}

@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordingRow(
    file: JSONObject,
    video: Boolean,
    selecting: Boolean,
    selected: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val begin = file.optString("BeginTime")
    val end = file.optString("EndTime")
    val sizeKb = file.optString("FileLength").removePrefix("0x").toLongOrNull(16) ?: 0L
    val name = file.optString("FileName")
    val event = when {
        name.contains("[M]") || name.contains("[A]") -> t("Movimento")
        name.contains("[H]") -> t("Pessoa")
        else -> if (video) t("Gravação") else t("Foto")
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selecting) {
                Icon(
                    if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (video) "${begin.takeLast(8)} – ${end.takeLast(8)}" else begin.takeLast(8),
                    style = MaterialTheme.typography.titleMedium.merge(MonoSmall.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize))
                )
                Text(
                    "$event • " + if (sizeKb >= 1024) String.format(Locale.getDefault(), "%.1f MB", sizeKb / 1024.0) else "$sizeKb KB",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (loading) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            } else if (!selecting) {
                Icon(if (video) Icons.Rounded.PlayArrow else Icons.Rounded.PhotoLibrary, contentDescription = t("Ver"), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
