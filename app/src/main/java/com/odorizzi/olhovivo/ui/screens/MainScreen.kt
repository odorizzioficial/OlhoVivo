package com.odorizzi.olhovivo.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.foundation.layout.fillMaxWidth
import com.odorizzi.olhovivo.data.PreviewMode
import com.odorizzi.olhovivo.util.t
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.player.LensView
import com.odorizzi.olhovivo.ui.components.CircleIcon
import com.odorizzi.olhovivo.update.UpdateManager
import com.odorizzi.olhovivo.update.UpdateNav

private sealed interface Route {
    data object Tabs : Route
    data class Add(val editId: String? = null, val back: Route = Tabs) : Route
    data class Live(val id: String, val lens: LensView = LensView.BOTH, val fullscreen: Boolean = false, val ptz: Boolean = false) : Route
    data class Settings(val id: String, val back: Route, val page: String? = null) : Route
}

@Composable
fun MainScreen() {
    val context = LocalContext.current
    val cameras by App.cameras.cameras.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var route by remember { mutableStateOf<Route>(Route.Tabs) }
    /** Página aberta dentro de Ajustes (ex.: "update" vindo da notificação). */
    var settingsPage by remember { mutableStateOf<String?>(null) }
    val openUpdate by UpdateNav.abrir.collectAsState()
    val externalPage by com.odorizzi.olhovivo.AppNav.settingsPage.collectAsState()
    val settings by App.settings.state.collectAsState()

    LaunchedEffect(externalPage) {
        externalPage?.let {
            tab = 2
            settingsPage = it
            route = Route.Tabs
            com.odorizzi.olhovivo.AppNav.settingsPage.value = null
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !App.settings.value.onboardedNotifications) {
            App.settings.update { it.copy(onboardedNotifications = true) }
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        UpdateManager.autoCheck(context)
    }

    LaunchedEffect(openUpdate) {
        if (openUpdate) {
            tab = 2
            settingsPage = "update"
            route = Route.Tabs
            UpdateNav.abrir.value = false
        }
    }

    when (val r = route) {
        is Route.Add -> {
            BackHandler { route = r.back }
            AddCameraScreen(editId = r.editId, onClose = { route = r.back })
            return
        }
        is Route.Live -> {
            BackHandler { route = Route.Tabs }
            CameraScreen(
                cameraId = r.id,
                initialLens = r.lens,
                startFullscreen = r.fullscreen,
                startPtz = r.ptz,
                onClose = { route = Route.Tabs },
                onSettings = { route = Route.Settings(r.id, back = r) }
            )
            return
        }
        is Route.Settings -> {
            CameraSettingsScreen(
                cameraId = r.id,
                initialPage = r.page,
                onBack = { route = r.back },
                onEditConnection = { route = Route.Add(r.id, back = r) },
                onDeleted = { route = Route.Tabs }
            )
            return
        }
        Route.Tabs -> Unit
    }

    Scaffold(
        topBar = {
            if (tab == 0) TopBar(
                count = cameras.size,
                mode = settings.previewMode,
                canLock = settings.hasLock,
                onMode = { m -> App.settings.update { it.copy(previewMode = m) } },
                onLock = { com.odorizzi.olhovivo.AppNav.lockNow.value = true },
                onAdd = { route = Route.Add() }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                NavItem(tab == 0, t("Câmeras"), Icons.Rounded.Videocam, Icons.Outlined.Videocam) { tab = 0 }
                NavItem(tab == 1, t("Mídia"), Icons.Rounded.PhotoLibrary, Icons.Outlined.PhotoLibrary) { tab = 1 }
                NavItem(tab == 2, t("Ajustes"), Icons.Rounded.Settings, Icons.Outlined.Settings) { tab = 2 }
            }
        }
    ) { padding ->
        val mod = Modifier.fillMaxSize().padding(padding)
        when (tab) {
            0 -> CamerasScreen(
                modifier = mod,
                onAdd = { route = Route.Add() },
                onOpen = { id, lens -> route = Route.Live(id, lens) },
                onFullscreen = { id -> route = Route.Live(id, LensView.BOTH, fullscreen = true) },
                onPtz = { id -> route = Route.Live(id, LensView.BOTH, ptz = true) },
                onEdit = { route = Route.Add(it) },
                onSettings = { route = Route.Settings(it, back = Route.Tabs) }
            )
            1 -> MediaScreen(modifier = mod)
            else -> SettingsScreen(
                modifier = mod,
                page = settingsPage,
                onPage = { settingsPage = it },
                onCameraPage = { id, page -> route = Route.Settings(id, back = Route.Tabs, page = page) }
            )
        }
    }
}

@Composable
private fun RowScope.NavItem(
    selected: Boolean,
    label: String,
    selectedIcon: ImageVector,
    icon: ImageVector,
    onClick: () -> Unit
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(if (selected) selectedIcon else icon, contentDescription = null) },
        label = { Text(label) },
        colors = NavigationBarItemDefaults.colors(
            indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer
        )
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(
    count: Int,
    mode: PreviewMode,
    canLock: Boolean,
    onMode: (PreviewMode) -> Unit,
    onLock: () -> Unit,
    onAdd: () -> Unit
) {
    Column(Modifier.statusBarsPadding()) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleIcon(
                Icons.Rounded.Videocam,
                size = 36.dp,
                container = MaterialTheme.colorScheme.primary,
                content = MaterialTheme.colorScheme.onPrimary
            )
            Column(Modifier.padding(start = 8.dp).weight(1f)) {
                Text("OlhoVivo", style = MaterialTheme.typography.titleLarge)
                Text(
                    when (count) {
                        0 -> t("Nenhuma câmera")
                        1 -> t("1 câmera")
                        else -> t("%d câmeras", count)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (canLock) {
                IconButton(onClick = onLock) { Icon(Icons.Rounded.Lock, contentDescription = t("Bloquear agora")) }
            }
            Button(
                onClick = onAdd,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 40.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(t("Adicionar dispositivos"), maxLines = 1)
            }
        }
        if (count > 0) {
            // Como ver as câmeras: ao vivo (padrão), imagem parada ou lista.
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                val modes = listOf(
                    Triple(PreviewMode.LIVE, t("Ao vivo"), Icons.Rounded.PlayCircle),
                    Triple(PreviewMode.STATIC, t("Imagem"), Icons.Rounded.Image),
                    Triple(PreviewMode.LIST, t("Lista"), Icons.AutoMirrored.Rounded.ViewList)
                )
                modes.forEachIndexed { i, (m, label, icon) ->
                    SegmentedButton(
                        selected = mode == m,
                        onClick = { onMode(m) },
                        shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                        icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    ) { Text(label, maxLines = 1) }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
    }
}
