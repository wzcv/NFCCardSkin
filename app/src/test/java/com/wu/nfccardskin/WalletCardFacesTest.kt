package com.wu.nfccardskin

import com.wu.nfccardskin.core.Constants
import com.wu.nfccardskin.core.SeenCard
import com.wu.nfccardskin.core.SkinConfig
import com.wu.nfccardskin.core.UiState
import com.wu.nfccardskin.core.UrlKey
import com.wu.nfccardskin.xposed.WalletCardFaces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WalletCardFacesTest {
    private val images = "https://cdn.example.com/wallet/static/resources/android/images/nfc/"
    private val bank = images + "bank.webp"
    private val active = images + "smart_composite_card2.webp"
    private val inactive = images + "smart_composite_unactive_card2.webp"
    private val animation = "https://cdn.example.com/resources/android/animations/smart_composite_card2.json"

    @Test
    fun payCardsUseTheBackgroundAndTheBankName() {
        for (type in listOf("1", "2", "8")) {
            val face = requireNotNull(WalletCardFaces.fromModel(type, bank, " 招商银行储蓄卡 ", "ONEPLUS"))
            assertEquals(bank, face.url)
            assertEquals("OnePlus Pay · 招商银行储蓄卡", face.title)
            assertEquals("bank", face.source)
        }
        assertEquals("OnePlus Pay", WalletCardFaces.fromModel("2", bank, " ", "OnePlus")?.title)
        assertEquals("OnePlus Pay", WalletCardFaces.fromModel("1", bank, "OnePlus Pay", "OnePlus")?.title)
        assertEquals("OPPO Pay", WalletCardFaces.fromModel("8", bank, null, "OPPO")?.title)
        assertEquals(
            WalletCardFaces.fromModel("1", bank, "招商银行储蓄卡", "OnePlus"),
            WalletCardFaces.fromPayFrame(bank, "招商银行储蓄卡", "OnePlus Pay"),
        )
    }

    @Test
    fun emptyBankFrameIsSharedOnlyWhenTheWalletShowsAPayBadge() {
        val face = requireNotNull(WalletCardFaces.fromPayFrame(null, "招商银行储蓄卡", "OnePlus Pay"))
        assertEquals("OnePlus Pay · 共用默认卡面", face.title)
        assertEquals(face, WalletCardFaces.fromPayFrame(" ", "另一家银行", "OnePlus Pay"))
        assertEquals(Constants.DEFAULT_BANK_FACE, face.url)
        assertNull(WalletCardFaces.fromPayFrame(null, "零钱", null))
        assertNull(WalletCardFaces.fromPayFrame("", null, "公交卡"))
        assertNull(WalletCardFaces.fromPayFrame(Constants.TEST_IMAGE_URI, null, "OnePlus Pay"))
        assertNull(WalletCardFaces.fromModel("3", bank, null, "OnePlus"))

        val local = Constants.IMAGE_URI_PREFIX + "default.png?v=1"
        val config = SkinConfig(mappings = mapOf(face.url to local))
        assertEquals(local, SkinConfig.fromJson(config.toJson())?.replacementFor(face.url))
        assertNull(config.replacementFor(bank))
        assertNull(config.replacementFor(""))
        assertNull(config.copy(enabled = false).replacementFor(face.url))
    }

    @Test
    fun genericImagesCannotReportWalletDrawables() {
        val url = Constants.DEFAULT_BANK_FACE
        assertEquals(true, UrlKey.isCardReport(url, "bank"))
        assertEquals(false, UrlKey.isCardCandidate(url))
        assertEquals(false, UrlKey.isCardReport(url, "image"))
        assertEquals(false, UrlKey.isCardReport(url.replace("bank_place_holder", "bank_default_card"), "bank"))
        assertEquals(false, UrlKey.isCardReport(Constants.TEST_IMAGE_URI, "bank"))
    }

    @Test
    fun individualTransitTypeDiffersFromThePackageGroup() {
        val face = requireNotNull(WalletCardFaces.fromModel("5", images + "bus.png", "公交卡", "OnePlus"))
        assertEquals("transit", face.source)
        assertEquals("公交卡", face.title)
        assertEquals("bank", WalletCardFaces.fromModel("2", bank, null, "OnePlus")?.source)
    }

    @Test
    fun smartCardDetailAndAnimatedFrameShareTheSameStaticBackground() {
        val frame = requireNotNull(WalletCardFaces.smartCover(active))
        assertEquals("智选卡", frame.title)
        assertEquals(frame, WalletCardFaces.smartCover("$inactive?ts=52"))
        assertEquals(frame, WalletCardFaces.fromModel("99", active, null, "OnePlus"))
        val local = Constants.IMAGE_URI_PREFIX + "smart.png?v=2"
        val config = SkinConfig(mappings = mapOf(frame.url to local))
        assertEquals(local, config.replacementFor(inactive))
        assertEquals(local, config.copy(mappings = mapOf(inactive to local)).replacementFor(active))
        assertNull(config.copy(enabled = false).replacementFor(active))
        assertNull(config.replacementFor(animation))
        assertNull(config.replacementFor(images + "supercard_static.webp"))
    }

    @Test
    fun mergesOldSmartImagesAndPreservesUserChoices() {
        val old = "$inactive?v=2"
        val original = UiState(
            cards = listOf(
                SeenCard(old, null, "image", 1, 4),
                SeenCard(bank, "银行卡", "bank", 2, 5),
                SeenCard(active, null, "image", 2, 3),
            ),
            mappings = mapOf(old to "img:cover.png"),
            aliases = mapOf(old to "我的智选"),
            hidden = setOf(old, active),
        )
        val merged = original.mergeSmartCovers()
        assertEquals(listOf(original.cards[1]), merged.visibleCards)
        assertEquals(listOf(SeenCard(active, "智选卡", "smart", 1, 4)), merged.hiddenCards)
        assertEquals(mapOf(active to "img:cover.png"), merged.mappings)
        assertEquals(mapOf(active to "我的智选"), merged.aliases)
        assertEquals(merged, merged.mergeSmartCovers())
        val distinct = original.copy(mappings = original.mappings + (active to "img:other.png"))
        assertEquals(distinct.mappings, distinct.mergeSmartCovers().mappings)
        assertEquals(distinct.cards.toSet(), distinct.mergeSmartCovers().cards.toSet())
    }

    @Test
    fun excludesAnimationsUnrelatedIconsAndLocalReplacements() {
        assertNull(WalletCardFaces.smartCover(animation))
        assertNull(WalletCardFaces.smartCover(images + "smart_composite_icon.webp"))
        assertNull(WalletCardFaces.smartCover("https://cdn.example.com/icon?next=$active"))
        assertNull(WalletCardFaces.fromModel("99", "$animation?v=1", null, "OnePlus"))
        assertNull(WalletCardFaces.fromModel("1", Constants.TEST_IMAGE_URI, null, "OnePlus"))
        assertNull(WalletCardFaces.fromModel("1", "", null, "OnePlus"))
        assertNull(WalletCardFaces.fromModel("19", images + "banner.webp", null, "OnePlus"))
    }
}
