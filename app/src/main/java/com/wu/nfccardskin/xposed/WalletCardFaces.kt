package com.wu.nfccardskin.xposed

import com.wu.nfccardskin.core.Constants
import com.wu.nfccardskin.core.UrlKey

/** Card types on PayCardInfo / NfcCard differ from the enclosing card package's group IDs. */
internal object WalletCardFaces {
    const val TRANSIT = "5"
    private val payLabels = mapOf("oneplus" to "OnePlus Pay", "realme" to "realme Pay", "oppo" to "OPPO Pay")

    data class Face(val url: String, val title: String?, val source: String)

    fun fromModel(type: String?, url: String?, displayName: String?, brand: String): Face? {
        if (url == null || !isStaticImage(url)) return null
        val name = displayName?.trim()?.takeIf(String::isNotEmpty)
        return when (type) {
            "1", "2", "8" -> Face(url, bankTitle(payLabels[brand.lowercase()], name), "bank")
            TRANSIT -> Face(url, name, "transit")
            "99" -> smartCover(url) ?: Face(url, name ?: "组合卡", "smart")
            else -> null
        }
    }

    /** Only the Pay frame uses its own bank drawable when there is no image URL. */
    fun fromPayFrame(url: String?, displayName: String?, badge: String?): Face? {
        if (badge == null || badge !in payLabels.values) return null
        if (url.isNullOrBlank()) return Face(Constants.DEFAULT_BANK_FACE, "$badge · 共用默认卡面", "bank")
        if (!isStaticImage(url)) return null
        return Face(url, bankTitle(badge, displayName?.trim()), "bank")
    }

    fun smartCover(url: String): Face? {
        val original = UrlKey.smartCardUrl(url) ?: return null
        return Face(original, "智选卡", "smart")
    }

    private fun isStaticImage(url: String): Boolean = UrlKey.isCardCandidate(url) &&
        !url.substringBefore('?').substringBefore('#').endsWith(".json", ignoreCase = true)

    private fun bankTitle(label: String?, name: String?): String {
        if (name.isNullOrBlank()) return label ?: "银行卡"
        if (label == null) return name
        if (name.contains(label, ignoreCase = true)) return name
        return "$label · $name"
    }
}
