package com.wu.nfccardskin

import com.wu.nfccardskin.core.Constants
import com.wu.nfccardskin.core.SkinConfig
import com.wu.nfccardskin.xposed.TransitCardFaces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TransitCardFacesTest {
    private val list = "https://cdn.example.com/sz/w320h200/face.png?sign=1"
    private val detail = "https://detail.example.com/shenzhen.png"
    private val local = Constants.IMAGE_URI_PREFIX + "sz.png?v=42"
    private val config = SkinConfig(mappings = mapOf(list to local))
    private val image = Any()
    private val faces = TransitCardFaces().apply { remember("sz", list) }

    @Test
    fun cardPackageLaunchThenDetailResponseAndDatabaseRefresh() {
        // Normal card-package launch has only appCode. The response may use another CDN.
        assertEquals(local, faces.bind(image, config, null, "sz")?.model)
        assertEquals(list, faces.walletUrl(image, config, local))
        assertEquals(local, faces.bind(image, config, detail, "sz")?.model)
        assertEquals(detail, faces.walletUrl(image, config, local))
        assertEquals(detail, faces.walletUrl(image, config, detail))
    }

    @Test
    fun transitionUsesTheSameFaceOnlyForTheBoundImageAndUrl() {
        faces.bind(image, config, detail, "sz")
        assertEquals(local, faces.modelFor(image, config, detail))
        assertNull(faces.modelFor(Any(), config, detail))
        assertNull(faces.modelFor(image, config, "https://cdn.example.com/icon.png"))
        assertNull(faces.modelFor(image, config, local))
        assertEquals(local, faces.walletUrl(Any(), config, local))
    }

    @Test
    fun transitionCanReplaceAnSvgBeforeTheWidgetChoosesADecoder() {
        val svg = "https://cdn.example.com/transit/large.svg?ver=2"
        val direct = SkinConfig(mappings = mapOf(svg to local))
        faces.bind(image, direct, svg, null)
        assertEquals(local, faces.modelFor(image, direct, svg))
        assertEquals(svg, faces.walletUrl(image, direct, local))
        assertNull(faces.modelFor(image, direct, local))
        assertNull(faces.modelFor(image, SkinConfig.EMPTY, svg))
    }

    @Test
    fun explicitDetailMappingWinsAndNormalizedUrlsWorkWithoutTheList() {
        val web = "https://example.com/user.jpg"
        val both = config.copy(mappings = config.mappings + (detail to web))
        assertEquals(web, faces.bind(image, both, detail, "sz")?.model)
        assertEquals(detail, faces.walletUrl(image, both, web))
        val large = "https://cdn.example.com/sz/face.png?sign=2"
        assertEquals(local, faces.bind(image, config, large, null)?.model)
        assertEquals(large, faces.walletUrl(image, config, local))
    }

    @Test
    fun differentCardsOrMissingListImageCannotReuseThePreviousBinding() {
        faces.bind(image, config, detail, "sz")
        assertNull(faces.bind(image, config, detail, "sh"))
        assertNull(faces.modelFor(image, config, detail))
        assertEquals(local, faces.walletUrl(image, config, local))
        faces.remember("sz", null)
        assertNull(faces.bind(image, config, null, "sz"))
        assertNull(faces.bind(image, config, "", null))
    }

    @Test
    fun liveConfigChangesDoNotKeepTheOldSkin() {
        faces.bind(image, config, detail, "sz")
        val changed = config.copy(mappings = mapOf(list to "${local}1"))
        assertEquals("${local}1", faces.modelFor(image, changed, detail))
        assertEquals(local, faces.walletUrl(image, changed, local))
        assertNull(faces.modelFor(image, SkinConfig.EMPTY, detail))
        assertNull(faces.bind(image, config.copy(enabled = false), detail, "sz"))
        assertNull(faces.bind(image, SkinConfig(), detail, "sz"))
    }

    @Test
    fun testModeKeepsProviderUrisAndUsesTheListForAnEmptyLaunch() {
        val test = SkinConfig(testMode = true)
        assertEquals(Constants.TEST_IMAGE_URI, faces.bind(image, test, "", "sz")?.model)
        assertNull(faces.bind(image, test, local, "sz"))
    }

    @Test
    fun smartCompositeCanMatchTrafficRowWithoutAppCodeOrImageUrl() {
        val smart = TransitCardFaces().apply {
            rememberCard(null, list, aid = "aid-sz", cardId = "id-sz")
        }
        assertEquals(local, smart.bind(image, config, "", null, "aid-sz", "id-sz")?.model)
        assertEquals(local, smart.modelFor(image, config, ""))
        assertEquals(local, smart.modelFor(image, config, null))
        assertEquals(list, smart.walletUrl(image, config, local))
        assertNull(smart.bind(image, config, "", null, "aid-other", "id-other"))
    }

    @Test
    fun onlyTheFailingLocalDetailImageCanBeRetried() {
        val first = requireNotNull(faces.bind(image, config, detail, "sz"))
        assertSame(first, faces.localFace(image, config, local))
        assertNull(faces.localFace(Any(), config, local))
        assertNull(faces.localFace(image, config, Constants.TEST_IMAGE_URI))
        val otherModels = listOf(
            "https://cdn.example.com/face.png",
            "content://other/images/card.png",
            "content://${Constants.AUTHORITY}.other/images/card.png",
        )
        for (model in otherModels) {
            val other = config.copy(mappings = mapOf(detail to model))
            assertEquals(model, faces.bind(image, other, detail, "sz")?.model)
            assertNull(faces.localFace(image, other, model))
        }
    }

    @Test
    fun lateResultsCannotOverrideRebindingDisableOrHotReload() {
        val first = requireNotNull(faces.bind(image, config, detail, "sz"))
        assertNull(faces.localFace(image, config.copy(enabled = false), local))
        val remapped = config.copy(mappings = config.mappings + (detail to "${local}1"))
        assertNull(faces.localFace(image, remapped, local))
        assertEquals(local, faces.walletUrl(image, remapped, local))
        faces.remember("sh", list)
        val next = requireNotNull(faces.bind(image, config, detail, "sh"))
        assertNotSame(first, faces.localFace(image, config, local))
        assertSame(next, faces.localFace(image, config, local))
        faces.clear()
        assertNull(faces.localFace(image, config, local))
        assertNull(faces.bind(image, config, null, "sh"))
    }
}
