package com.odorizzi.olhovivo.player

import android.view.Surface

/** Um fluxo de vídeo ao vivo, venha ele por RTSP ([LiveStream]) ou pelo protocolo nativo ([NetipStream]). */
interface CameraStream {
    /** Identifica o fluxo (para saber qual qualidade está na tela). */
    val url: String
    val status: LiveStatus
    val resolution: String
    val errorMessage: String
    val videoWidth: Int
    val videoHeight: Int

    fun setSurface(surface: Surface?)
    fun setMuted(muted: Boolean)
    fun reconnect()
    fun pause()
    fun resume()
    fun release()

    /** Imagem com as duas lentes empilhadas (mais alta que larga). */
    fun looksDual(): Boolean = videoWidth > 0 && videoHeight > 0 && videoWidth.toFloat() / videoHeight < 1.2f
}
