package com.odorizzi.olhovivo.net

import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.data.Camera
import com.odorizzi.olhovivo.netip.NetipPool
import com.odorizzi.olhovivo.util.t
import kotlin.math.abs

/** Configuração do acesso fora de casa (dados móveis). */
object RemoteAccess {

    class Result(val camera: Camera, val warning: String = "")

    /** Portas externas fixas por câmera (não mudam entre uma configuração e outra). */
    fun suggestedPorts(camera: Camera): Pair<Int, Int> {
        val base = 20_000 + (abs(camera.id.hashCode()) % 4_000) * 2
        return base to base + 1
    }

    /**
     * Abre as portas no roteador pelo UPnP e salva o IP público na câmera.
     * Precisa estar no Wi-Fi de casa.
     */
    suspend fun setupAutomatic(camera: Camera): Result {
        val gw = Upnp.findGateway()
        val (netipExt, rtspExt) = suggestedPorts(camera)
        if (NetipPool.likely(camera)) {
            Upnp.addMapping(gw, netipExt, camera.host, camera.netipPort, "OlhoVivo ${camera.name}")
        }
        Upnp.addMapping(gw, rtspExt, camera.host, camera.rtspPort, "OlhoVivo RTSP ${camera.name}")
        val ip = Upnp.externalIp(gw)
        val updated = camera.copy(
            remoteHost = ip,
            remoteNetipPort = netipExt,
            remoteRtspPort = rtspExt,
            remoteAuto = true
        )
        App.cameras.upsert(updated)
        Reach.invalidate()
        val warning = if (!Upnp.isPublic(ip)) {
            t("Atenção: o IP do seu roteador (%s) não é público. Sua operadora usa CGNAT, então as portas abertas não funcionam de fora. Use o Tailscale (explicado abaixo).", ip)
        } else ""
        return Result(updated, warning)
    }

    /** Fecha as portas abertas pelo app e apaga o endereço externo. */
    suspend fun disable(camera: Camera) {
        if (camera.remoteAuto) {
            runCatching {
                val gw = Upnp.findGateway()
                Upnp.deleteMapping(gw, camera.remoteNetipPort)
                Upnp.deleteMapping(gw, camera.remoteRtspPort)
            }
        }
        App.cameras.upsert(camera.copy(remoteHost = "", remoteAuto = false))
        Reach.invalidate()
    }

    /** Em casa: se o IP público mudou, atualiza as câmeras configuradas automaticamente. */
    suspend fun refreshPublicIp() {
        val autos = App.cameras.cameras.value.filter { it.remoteAuto }
        if (autos.isEmpty() || !Reach.onWifi.value) return
        val ip = runCatching { Upnp.externalIp(Upnp.findGateway()) }.getOrNull() ?: return
        autos.filter { it.remoteHost != ip }.forEach { App.cameras.upsert(it.copy(remoteHost = ip)) }
        Reach.invalidate()
    }
}
