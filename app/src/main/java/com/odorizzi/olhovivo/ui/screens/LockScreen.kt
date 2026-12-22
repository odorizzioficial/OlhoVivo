package com.odorizzi.olhovivo.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.auth.Biometric
import com.odorizzi.olhovivo.auth.findActivity
import com.odorizzi.olhovivo.ui.components.CircleIcon
import kotlinx.coroutines.launch

/** Pede o PIN do OlhoVivo ou a digital/rosto/senha do celular antes de mostrar as câmeras. */
@Composable
fun LockScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val settings = remember { App.settings.value }
    val biometric = remember { settings.biometricEnabled && Biometric.isAvailable(context) }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val shake = remember { Animatable(0f) }
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }

    fun askBiometric() {
        val act = activity ?: return
        Biometric.prompt(
            act,
            title = "Desbloquear OlhoVivo",
            subtitle = "Use digital, rosto ou a senha do celular",
            onSuccess = onUnlocked,
            onError = { message = it }
        )
    }

    LaunchedEffect(Unit) {
        when {
            biometric -> askBiometric()
            !settings.hasPin -> onUnlocked() // nada para pedir (bloqueio do celular foi removido)
        }
    }

    fun type(d: String) {
        if (pin.length >= 8) return
        pin += d
        message = ""
        val target = settings.pinLength.takeIf { it in 4..8 } ?: 8
        if (pin.length >= 4 && App.settings.checkPin(pin)) {
            onUnlocked()
        } else if (pin.length >= target) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            message = "PIN incorreto"
            pin = ""
            scope.launch {
                for (x in listOf(18f, -18f, 12f, -12f, 6f, 0f)) shake.animateTo(x)
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircleIcon(
            Icons.Rounded.Lock,
            size = 64.dp,
            container = MaterialTheme.colorScheme.primary,
            content = MaterialTheme.colorScheme.onPrimary
        )
        Spacer(Modifier.height(16.dp))
        Text("OlhoVivo bloqueado", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            if (settings.hasPin) "Digite seu PIN" else "Confirme que é você para ver as câmeras.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        if (settings.hasPin) {
            Spacer(Modifier.height(24.dp))
            Row(
                Modifier.offset { IntOffset(shake.value.toInt(), 0) },
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                repeat(maxOf(settings.pinLength.coerceIn(4, 8), pin.length)) { i ->
                    Box(
                        Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .then(
                                if (i < pin.length) Modifier.background(MaterialTheme.colorScheme.primary)
                                else Modifier.border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                            )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(16.dp))
            val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("bio", "0", "del"))
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    row.forEach { key ->
                        Box(
                            Modifier
                                .padding(vertical = 8.dp)
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(
                                    if (key.length == 1) MaterialTheme.colorScheme.surfaceContainerHigh
                                    else MaterialTheme.colorScheme.background
                                )
                                .clickable(enabled = key != "bio" || biometric) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    when (key) {
                                        "del" -> pin = pin.dropLast(1)
                                        "bio" -> askBiometric()
                                        else -> type(key)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            when (key) {
                                "del" -> Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = "Apagar")
                                "bio" -> if (biometric) Icon(Icons.Rounded.Fingerprint, contentDescription = "Digital ou rosto")
                                else -> Text(key, style = MaterialTheme.typography.headlineSmall)
                            }
                        }
                    }
                }
            }
        } else {
            if (message.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(24.dp))
            TextButton(onClick = { askBiometric() }) {
                Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Desbloquear")
            }
        }
    }
}
