package com.odorizzi.olhovivo.net

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.p2p.Cloud

/**
 * A câmera pronta para conectar: na rede de casa, ela mesma; fora de casa,
 * com o endereço externo. Null enquanto testa (menos de 1 segundo).
 * Câmeras sem endereço externo voltam na hora.
 */
@Composable
fun rememberReachable(camera: Camera): Camera? {
    val onWifi by Reach.onWifi.collectAsState()
    val cloud by Cloud.state.collectAsState()
    if (!Reach.canLeave(camera)) return camera
    // Só refaz o teste quando muda o endereço ou a rede; mudar nome, PTZ,
    // posições etc. não pode derrubar o vídeo que está passando.
    val latest by rememberUpdatedState(camera)
    val resolved by produceState<Camera?>(null, camera.id, camera.host, camera.remoteHost, camera.serial, onWifi, cloud) {
        value = Reach.resolve(latest)
    }
    return resolved
}
