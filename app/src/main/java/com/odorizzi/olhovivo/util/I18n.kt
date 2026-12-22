package com.odorizzi.olhovivo.util

import com.odorizzi.olhovivo.App
import com.odorizzi.olhovivo.data.AppLanguage

/**
 * Tradução simples do app: o texto em português (padrão) é a chave; inglês e
 * espanhol vêm dos dicionários abaixo. Texto sem tradução aparece em português.
 */
fun t(pt: String): String {
    val lang = runCatching { App.settings.value.language }.getOrDefault(AppLanguage.PT_BR)
    return when (lang) {
        AppLanguage.PT_BR -> pt
        AppLanguage.EN -> I18n.en[pt] ?: pt
        AppLanguage.ES -> I18n.es[pt] ?: pt
    }
}

/** t() com valores: t("%d câmeras", 3). */
fun t(pt: String, vararg args: Any): String = String.format(t(pt), *args)

object I18n {
    val en: Map<String, String> by lazy { I18nData.en }
    val es: Map<String, String> by lazy { I18nData.es }
}
