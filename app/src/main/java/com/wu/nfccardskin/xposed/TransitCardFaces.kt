package com.wu.nfccardskin.xposed

import com.wu.nfccardskin.core.SkinConfig
import com.wu.nfccardskin.core.UrlKey
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** The card package opens BusDetailActivity with appCode, often without cardImg. */
internal class TransitCardFaces {
    // Keep only source URLs in this wallet process. A change of skin must take effect on the next bind.
    private val listed = ConcurrentHashMap<String, String>()
    /** Smart-composite rows keep aid/cardId but drop appCode. */
    private val identified = ConcurrentHashMap<String, String>()
    private val bindings = Collections.synchronizedMap(WeakHashMap<Any, Face>())

    fun remember(appCode: String?, url: String?) = rememberCard(appCode, url)

    fun rememberCard(
        appCode: String?,
        url: String?,
        aid: String? = null,
        cardId: String? = null,
    ) {
        val keys = listOfNotNull(
            appCode?.takeIf { it.isNotBlank() }?.let { "appCode:$it" },
            aid?.takeIf { it.isNotBlank() }?.let { "aid:$it" },
            cardId?.takeIf { it.isNotBlank() }?.let { "cardId:$it" },
        )
        if (keys.isEmpty()) return
        if (url != null && UrlKey.isCardCandidate(url)) {
            if (!appCode.isNullOrBlank()) listed[appCode] = url
            for (key in keys) {
                if (!key.startsWith("appCode:")) identified[key] = url
            }
        } else {
            if (!appCode.isNullOrBlank()) listed.remove(appCode)
            keys.forEach(identified::remove)
        }
    }

    /**
     * Preserve the wallet's URL for getUrl() comparisons, even when the mapping came from the list.
     * Each bind also serves as a new request token, even if two cards use the same image.
     */
    class Face(val walletUrl: String, val source: String, val model: String) {
        val local = UrlKey.isLocalImage(model)

        fun currentModel(config: SkinConfig): String? = config.replacementFor(walletUrl)
            ?: if (source != walletUrl) config.replacementFor(source) else null
    }

    fun bind(
        image: Any,
        config: SkinConfig,
        url: String?,
        appCode: String?,
        aid: String? = null,
        cardId: String? = null,
    ): Face? {
        val face = resolve(config, url, appCode, aid, cardId)
        if (face == null) bindings.remove(image) else bindings[image] = face
        return face
    }

    fun unbind(image: Any) {
        bindings.remove(image)
    }

    // BusDetailActivity also loads the original URL directly for the shared element transition.
    fun modelFor(image: Any?, config: SkinConfig, url: String?): String? {
        val face = bindings[image] ?: return null
        if (!url.isNullOrBlank() && url != face.walletUrl) return null
        return face.currentModel(config)
    }

    fun walletUrl(image: Any, config: SkinConfig, loaded: String?): String? {
        val face = bindings[image] ?: return loaded
        return if (loaded == face.model && face.currentModel(config) == loaded) face.walletUrl else loaded
    }

    fun localFace(image: Any, config: SkinConfig, model: String): Face? = bindings[image]?.takeIf {
        it.local && it.model == model && it.currentModel(config) == model
    }

    fun clear() {
        bindings.clear()
        listed.clear()
        identified.clear()
    }

    private fun resolve(
        config: SkinConfig,
        url: String?,
        appCode: String?,
        aid: String?,
        cardId: String?,
    ): Face? {
        if (!config.enabled) return null
        val original = url?.takeIf { it.isNotBlank() }
        if (original != null) {
            if (UrlKey.isOwnUrl(original)) return null
            config.replacementFor(original)?.let { return Face(original, original, it) }
        }
        val source = sequenceOf("aid" to aid, "cardId" to cardId)
            .mapNotNull { (kind, value) -> value?.takeIf(String::isNotBlank)?.let { identified["$kind:$it"] } }
            .firstOrNull()
            ?: appCode?.let { listed[it] }
            ?: return null
        val model = config.replacementFor(source) ?: return null
        return Face(original ?: source, source, model)
    }
}
