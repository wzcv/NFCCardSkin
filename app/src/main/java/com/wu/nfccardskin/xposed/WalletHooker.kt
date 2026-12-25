package com.wu.nfccardskin.xposed

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.Animatable
import android.os.Build
import android.os.Parcel
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.wu.nfccardskin.core.Constants
import com.wu.nfccardskin.core.SkinConfig
import com.wu.nfccardskin.core.UrlKey
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/**
 * Hook points in the ColorOS wallet (com.finshell.wallet 5.52, see /jadx). The wallet keeps its
 * FinUI widget names unobfuscated, so the card-face hooks are found by name; the Glide layer
 * below them is obfuscated and is found by signature instead.
 *
 * Card face sources (record the URL + card name for the module UI, and replace it):
 *  - `com.finshell.finui.widget.atomic.card.FinUINfcCardFaceView#showCardImg(String url, String title, boolean, int)`
 *    and `#setCardIconAndName(String url, String title, boolean, int)`: card package, home carousel, detail.
 *  - PayCardInfo, NfcCard and CardDetailRspVo: original face and display name in the card list,
 *    NFC carousel and bank details. The getters always return the wallet's original image URL.
 *  - FinBigCardFaceView: transit details. Smart composite backgrounds also use FinUI directly.
 *  - `com.finshell.finui.widget.atomic.card.FinCustomCardView#setCardFaceUrl(String)`.
 *
 * Image loading:
 *  - `com.finshell.finui.widget.imageview.CircleNetworkImageView`: every instance method taking a String
 *    first and returning a Glide RequestBuilder (A0 / x0 / y0 in 5.52). The shared element transition
 *    is handled before FinUI chooses between its SVG and bitmap paths.
 *  - `com.finshell.finui.utils.CardCoverSettingUtil$Companion#fetchBrightness*` / `analyze*`: the wallet
 *    samples the card face to choose black / white text, so it must sample the replacement.
 *  - optional (setting): Glide `RequestManager.load(String|Object)` for any other view.
 */
class WalletHooker(
    private val module: XposedModule,
    private val classLoader: ClassLoader,
    /** The wallet context handed over by a hot reload (Application.attach will not run again). */
    private val initialContext: Context? = null,
) {
    val config = HookConfig(module)
    private val transit = TransitCardFaces()
    @Volatile private var payBrand = Build.BRAND

    @Volatile var installed = 0
        private set

    /**
     * Ids of the hooks this generation installed (API 102). Hooking an executable again with the same
     * id replaces the old hook atomically, which is how a hot-reloaded generation takes over.
     */
    val installedIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val hasHookIds: Boolean = module.apiVersion >= XposedInterface.API_102

    @Volatile private var contextReady = false

    fun start() {
        config.init()
        hookApplication()
        hookCardModel("com.nearme.common.domain.rsp.PayCardInfo", rememberTransit = true)
        hookCardModel("com.nearme.wallet.db.NfcCard")
        hookCardModel("com.nearme.pay.domain.rsp.CardDetailRspVo", bankDetail = true)
        hookCardFaceViews()
        hookSmartComposite()
        hookCircleNetworkImageView()
        hookBrightnessUtil()
        val cfg = config.current()
        if (cfg.glideFallback) hookGlideRequestManager()
        if (cfg.customHook.isSet) hookCustom(cfg.customHook)
        initialContext?.let {
            contextReady = true
            onContext(it)
        }
    }

    /**
     * State for the next generation (API 102 hot reload). Only objects of the wallet / framework, never
     * of this module's class loader, may cross generations.
     */
    fun saveState(): Any = hashMapOf<String, Any?>(
        STATE_CLASS_LOADER to classLoader,
        STATE_CONTEXT to config.context,
    )

    fun close() {
        transit.clear()
        config.close()
    }

    // ---------------------------------------------------------------- context

    private fun hookApplication() {
        val attach = try {
            Application::class.java.getDeclaredMethod("attach", Context::class.java)
        } catch (t: Throwable) {
            XLog.w("Application.attach not found", t)
            return
        }
        try {
            hookWith(attach,
                object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val result = chain.proceed()
                        if (!contextReady) {
                            contextReady = true
                            try {
                                onContext(chain.getArg(0) as Context)
                            } catch (t: Throwable) {
                                XLog.w("context capture failed", t)
                            }
                        }
                        return result
                    }
                },
            )
        } catch (t: Throwable) {
            XLog.e("hook Application.attach failed", t)
        }
    }

    private fun onContext(ctx: Context) {
        // Some OnePlus ROMs expose the brand through a system feature instead of Build.BRAND.
        if (runCatching { ctx.packageManager.hasSystemFeature("com.oneplus.mobilephone") }.getOrDefault(false)) {
            payBrand = "OnePlus"
        }
        config.attachContext(ctx)
        val version = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
        } catch (_: Throwable) {
            "?"
        }
        // Config only reachable through the provider (LSPosed service never bound): late custom hook.
        val cfg = config.current()
        if (!customInstalled && cfg.customHook.isSet) hookCustom(cfg.customHook)
        config.hello(version, Application.getProcessName() ?: "?", installed)
    }

    // ---------------------------------------------------------------- custom hook point (dev option)

    @Volatile private var customInstalled = false

    @Synchronized
    private fun hookCustom(h: com.wu.nfccardskin.core.CustomHook) {
        if (customInstalled) return
        customInstalled = true
        val c = findClass(h.className.trim()) ?: return
        val argTypes: Array<Class<*>> = when (val a = h.argClass.trim()) {
            "" -> emptyArray()
            "String", "java.lang.String" -> arrayOf(String::class.java)
            else -> arrayOf(findClass(a) ?: return)
        }
        val m = try {
            c.getDeclaredMethod(h.methodName.trim(), *argTypes)
        } catch (t: Throwable) {
            XLog.e("custom hook: ${h.className}#${h.methodName}(${h.argClass}) not found", t)
            return
        }
        val label = "custom ${c.simpleName}#${m.name}"
        val argCount = m.parameterTypes.size
        try {
            hookWith(
                m,
                tag = "custom",
                hooker =
                object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        if (h.loadUrlFromArg && argCount > 0) {
                            val url = chain.getArg(0) as? String ?: return chain.proceed()
                            val r = try {
                                if (UrlKey.isCardCandidate(url)) config.report(url, null, "custom")
                                replacementFor(url)
                            } catch (t: Throwable) {
                                XLog.e("$label: module error", t)
                                null
                            } ?: return chain.proceed()
                            return if (h.replaceUrlToArg) chain.proceed(argsWith(chain, argCount, 0, r)) else r
                        }
                        val result = chain.proceed()
                        val url = result as? String ?: return result
                        return try {
                            if (UrlKey.isCardCandidate(url)) config.report(url, null, "custom")
                            replacementFor(url) ?: result
                        } catch (t: Throwable) {
                            XLog.e("$label: module error", t)
                            result
                        }
                    }
                },
            )
            installed++
            XLog.i("hooked $label (fromArg=${h.loadUrlFromArg}, toArg=${h.replaceUrlToArg})")
        } catch (t: Throwable) {
            XLog.e("hook failed: $label", t)
        }
    }

    // ---------------------------------------------------------------- card face views

    private fun hookCardFaceViews() {
        val nfcFace = findClass("com.finshell.finui.widget.atomic.card.FinUINfcCardFaceView")
        if (nfcFace != null) {
            for (m in nfcFace.declaredMethods) {
                val p = m.parameterTypes
                val isTarget = (m.name == "showCardImg" || m.name == "setCardIconAndName") &&
                    p.size == 4 && p[0] == String::class.java && p[1] == String::class.java
                if (!isTarget) continue // the shorter showCardImg overloads delegate to the 4-arg one
                hookArgs(m, "FinUINfcCardFaceView#${m.name}") { chain, n ->
                    replaceUrlArg(chain, n, index = 0, title = chain.getArg(1) as? String, source = "nfc")
                }
            }
        }
        for (cls in listOf(
            "com.finshell.finui.widget.atomic.FinBigCardFaceView",
            "com.finshell.finui.widget.atomic.card.FinCustomCardView",
        )) {
            val c = findClass(cls) ?: continue
            val m = try {
                c.getDeclaredMethod("setCardFaceUrl", String::class.java)
            } catch (_: Throwable) {
                XLog.w("${c.simpleName}#setCardFaceUrl not found")
                null
            } ?: continue
            if (c.simpleName == "FinBigCardFaceView" && hookTransitDetail(m)) continue
            hookArgs(m, "${c.simpleName}#setCardFaceUrl") { chain, n ->
                replaceUrlArg(chain, n, index = 0, title = null, source = c.simpleName)
            }
        }
    }

    // BankCardFrameVH loads NfcCard.cardImg directly. Its Pay badge is a separate TextView.
    // The card package and bank detail use two different response classes for this same image.
    private fun hookCardModel(className: String, rememberTransit: Boolean = false, bankDetail: Boolean = false) {
        val card = findClass(className) ?: return
        try {
            val getters = card.methods.filter { it.parameterCount == 0 && it.returnType == String::class.java }
                .associateBy { it.name }
            val type = getters["getCardType"]
            val name = getters["getDisplayName"]
            hookStringResult(card.getDeclaredMethod("getCardImg")) { instance, url ->
                val cardType = type?.invoke(instance) as? String
                if (rememberTransit && cardType == WalletCardFaces.TRANSIT) {
                    transit.rememberCard(
                        getters["getAppCode"]?.invoke(instance) as? String,
                        url,
                        getters["getAid"]?.invoke(instance) as? String,
                        getters["getCardId"]?.invoke(instance) as? String,
                    )
                }
                val face = WalletCardFaces.fromModel(
                    type = if (bankDetail && cardType.isNullOrBlank()) "1" else cardType,
                    url = url,
                    displayName = name?.invoke(instance) as? String,
                    brand = payBrand,
                )
                if (face != null) config.report(face)
                url
            }
        } catch (t: Throwable) {
            XLog.w("Cannot observe ${card.simpleName} card images", t)
        }
    }

    /**
     * Smart composite rows are built from supercard.net.rsp.CardInfo. The row parcel keeps aid and
     * cardId but drops appCode, so bind its image view before the wallet calls setImageUrl().
     */
    private fun hookSmartComposite() {
        val holder = findClass("com.finshell.wallet.supercard.ui.viewholder.SmartSelectCardViewHolder") ?: return
        val itemName = "com.finshell.wallet.supercard.ui.item.SmartSelectCardItem"
        val bind = holder.declaredMethods.firstOrNull { method ->
            method.returnType == Void.TYPE && method.parameterCount == 1 &&
                method.parameterTypes[0].name == itemName
        } ?: run {
            XLog.w("SmartSelectCardViewHolder bind method not found")
            return
        }
        hookMethod(bind, "SmartSelectCardViewHolder#" + bind.name) { chain ->
            try {
                val item = chain.getArg(0)
                val row = item?.let(::readSmartSelectRow)
                val image = findCircleImage(holderView(chain.thisObject))
                if (image != null) {
                    if (row?.cardType == "TRAFFIC") {
                        row.cardImg?.takeIf(UrlKey::isCardCandidate)?.let {
                            config.report(it, row.cardName?.takeIf(String::isNotBlank), "smart")
                        }
                        val face = transit.bind(
                            image,
                            config.current(),
                            row.cardImg,
                            null,
                            row.aid,
                            row.cardId,
                        )
                        XLog.d("Smart composite: hasUrl=" + !row.cardImg.isNullOrBlank() + ", matched=" + (face != null))
                    } else {
                        transit.unbind(image)
                    }
                }
            } catch (t: Throwable) {
                XLog.w("Smart composite bind failed, keeping wallet row", t)
            }
            chain.proceed()
        }
    }

    private data class SmartSelectRow(
        val cardImg: String?,
        val cardName: String?,
        val cardType: String?,
        val aid: String?,
        val cardId: String?,
    )

    private fun readSmartSelectRow(item: Any): SmartSelectRow? {
        val write = item.javaClass.getMethod("writeToParcel", Parcel::class.java, Int::class.javaPrimitiveType)
        val parcel = Parcel.obtain()
        return try {
            write.invoke(item, parcel, 0)
            parcel.setDataPosition(0)
            val image = parcel.readString()
            val name = parcel.readString()
            parcel.readInt() // position
            parcel.readInt() // selectable
            parcel.readString() // subtitle
            val type = parcel.readString()
            val aid = parcel.readString()
            val cardId = parcel.readString()
            SmartSelectRow(image, name, type, aid, cardId)
        } finally {
            parcel.recycle()
        }
    }

    private fun holderView(holder: Any?): View? {
        if (holder == null) return null
        var c: Class<*>? = holder.javaClass
        while (c != null) {
            try {
                val field = c.getDeclaredField("itemView")
                field.isAccessible = true
                return field.get(holder) as? View
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            } catch (_: Throwable) {
                break
            }
        }
        return holder.javaClass.methods.firstOrNull {
            it.parameterCount == 0 && View::class.java.isAssignableFrom(it.returnType)
        }?.let { runCatching { it.invoke(holder) as? View }.getOrNull() }
    }

    private fun findCircleImage(root: View?): Any? {
        if (root == null) return null
        val circle = findClass("com.finshell.finui.widget.imageview.CircleNetworkImageView")
        if (circle?.isInstance(root) == true) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findCircleImage(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun hookTransitDetail(setFace: Method): Boolean {
        val view = setFace.declaringClass
        val getImage: Method
        val load: Method
        try {
            getImage = view.getMethod("getCardFaceView")
            load = getImage.returnType.getMethod("setImageUrlByTemp", String::class.java)
        } catch (t: Throwable) {
            XLog.w("Transit image view unavailable, using URL replacement", t)
            return false
        }
        return hookMethod(setFace, "FinBigCardFaceView#setCardFaceUrl") { chain ->
            val url = chain.getArg(0) as? String
            val face = try {
                if (url != null && UrlKey.isCardCandidate(url)) config.report(url, null, view.simpleName)
                val image = getImage.invoke(chain.thisObject) as? ImageView
                val code = image?.context?.activity()?.intent?.getStringExtra("appCode")
                val face = image?.let { transit.bind(it, config.current(), url, code) }
                if (face?.local == true) {
                    // The outer setter skips even local images when the wallet considers itself offline.
                    // Use CardPackageListAdapter's Glide method at the detail view's own size.
                    load.invoke(image, face.model)
                }
                face
            } catch (t: Throwable) {
                XLog.w("Transit detail load failed, keeping wallet call", t)
                null
            }
            XLog.d("Transit detail: hasUrl=${!url.isNullOrBlank()}, matched=${face != null}, fromList=${face != null && url != face.source}")
            when {
                face == null -> chain.proceed()
                face.local -> null
                else -> chain.proceed(argsWith(chain, 1, 0, face.model))
            }
        }
    }

    private fun Context.activity(): Activity? {
        var ctx = this
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext ?: break
        }
        return null
    }

    /** Records [index] as a card face and returns the replaced argument array, or null to keep it. */
    private fun replaceUrlArg(
        chain: XposedInterface.Chain,
        argCount: Int,
        index: Int,
        title: String?,
        source: String,
    ): Array<Any?>? {
        val url = chain.getArg(index) as? String
        if (url.isNullOrEmpty()) return null
        if (UrlKey.isCardCandidate(url)) config.report(url, title?.takeIf { it.isNotBlank() }, source)
        val replacement = replacementFor(url) ?: return null
        return argsWith(chain, argCount, index, replacement)
    }

    // ---------------------------------------------------------------- image view sink

    // The Pay badge is a sibling of the main image. Generic list placeholders, change cards and
    // bank logos must never pick up the mapping for a bank frame with an empty cardImg.
    private fun payFrame(image: Any?, placeholder: Int, url: String?): WalletCardFaces.Face? {
        if (placeholder <= 0 || image !is ImageView || image.id <= 0) return null
        val parent = image.parent as? ViewGroup ?: return null
        val resources = image.resources
        val isBankFace = runCatching {
            resources.getResourceEntryName(placeholder) == Constants.BANK_PLACEHOLDER &&
                resources.getResourceEntryName(image.id) == "nfc_consume_card_img"
        }.getOrDefault(false)
        if (!isBankFace) return null
        val badgeId = resources.getIdentifier("nfc_consume_tv_pay_text", "id", Constants.WALLET_PACKAGE)
        if (badgeId == 0) return null
        val badge = parent.findViewById<View>(badgeId) as? TextView ?: return null
        return WalletCardFaces.fromPayFrame(url, image.contentDescription?.toString(), badge.text.toString())
    }

    // SmartCompositeCardFrameVH loads a WebP and then starts a Lottie animation on the same view.
    // With a custom face, take the wallet's static-image branch so the animation cannot cover it.
    private fun hookSmartBackground(imageView: Class<*>) {
        val loader = findClass("com.finshell.wallet.supercard.ui.a0") ?: return
        val parameters = arrayOf(
            imageView, String::class.java, String::class.java,
            Float::class.javaPrimitiveType, Int::class.javaPrimitiveType,
        )
        val load = try {
            loader.declaredMethods.firstOrNull {
                Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE && it.parameterTypes.contentEquals(parameters)
            }
        } catch (t: Throwable) {
            XLog.w("Cannot inspect smart card animation loader", t)
            return
        } ?: return
        val cancelAnimation = runCatching { imageView.getMethod("cancelAnimation") }.getOrNull()
        hookArgs(load, "SmartComposite#background") { chain, n ->
            val url = chain.getArg(1) as? String ?: return@hookArgs null
            val face = WalletCardFaces.smartCover(url) ?: return@hookArgs null
            config.report(face)
            if (config.current().replacementFor(url) == null) return@hookArgs null
            // Taking the static-image branch skips a0.d's animation cleanup, so stop any running Lottie first.
            (chain.getArg(0) as? ImageView)?.let { view ->
                runCatching { (view.drawable as? Animatable)?.stop() }
                runCatching { cancelAnimation?.invoke(view) }
                runCatching { view.clearAnimation() }
            }
            // Keep the original URL for the image hook, suppress only the animation argument.
            argsWith(chain, n, 2, null)
        }
    }

    private fun hookCircleNetworkImageView() {
        val c = findClass("com.finshell.finui.widget.imageview.CircleNetworkImageView") ?: return
        // BusDetailActivity compares both server and database refreshes against getUrl().
        c.declaredMethods.firstOrNull {
            it.name == "getUrl" && it.parameterCount == 0 && it.returnType == String::class.java
        }?.let { getter ->
            hookStringResult(getter) { image, url -> transit.walletUrl(image, config.current(), url) }
        }
        val setCompat = try {
            c.getMethod("setCompatibleSignature", Boolean::class.javaPrimitiveType)
        } catch (_: Throwable) {
            null
        }
        var count = 0
        for (m in c.declaredMethods) {
            if (Modifier.isStatic(m.modifiers) || m.isSynthetic) continue
            val p = m.parameterTypes
            if (p.isEmpty() || p[0] != String::class.java) continue
            // BusDetailActivity.y6 -> e1 -> g1 in 5.52. Keep the original callback and flags.
            // An original .svg would otherwise skip the Glide builder methods below entirely.
            if (m.returnType == Void.TYPE && p.size == 4 && p[1] == Int::class.javaPrimitiveType &&
                p[2] == Boolean::class.javaPrimitiveType && p[3].isInterface &&
                p[3].name.startsWith("com.finshell.finui.widget.imageview.")) {
                hookArgs(m, "CircleNetworkImageView#${m.name}") { chain, n ->
                    val url = chain.getArg(0) as? String
                    val cfg = config.current()
                    val face = url?.let(WalletCardFaces::smartCover)
                        ?: payFrame(chain.thisObject, chain.getArg(1) as Int, url)
                    if (face != null) config.report(face)
                    // Let ordinary bitmap requests reach the Glide hooks with the original URL.
                    val model = transit.modelFor(chain.thisObject, cfg, url)
                        ?: when {
                            face != null -> cfg.replacementFor(url?.takeIf { it.isNotBlank() } ?: face.url)
                            url != null && url.contains(".svg", ignoreCase = true) -> replacementFor(url, cfg)
                            else -> null
                        }
                    model?.let { argsWith(chain, n, 0, it) }
                }
                continue
            }
            if (!m.returnType.name.startsWith("com.bumptech.glide.")) continue
            count++
            hookArgs(m, "CircleNetworkImageView#${m.name}") { chain, n ->
                val url = chain.getArg(0) as? String
                // Dev option: list every network image, for cards shown by views we don't know.
                val cfg = config.current()
                if (url != null && cfg.recordAll && UrlKey.isCardCandidate(url)) {
                    config.report(url, null, "image")
                }
                val replacement = transit.modelFor(chain.thisObject, cfg, url)
                    ?: url?.let { replacementFor(it, cfg) }
                // An upstream card view may have already substituted the provider URI. A GlideUrl
                // cannot load content://, even when this hook has no further replacement to make.
                if ((replacement ?: url)?.let(UrlKey::isLocalImage) == true) {
                    runCatching { setCompat?.invoke(chain.thisObject, false) }
                }
                replacement?.let { argsWith(chain, n, 0, it) }
            }
        }
        if (count == 0) XLog.w("CircleNetworkImageView: no Glide builder method matched")
        hookTransitLoadFailure(c)
        hookSmartBackground(c)
    }

    // The FinUI request listener receives the model and the Glide ViewTarget. Leave the wallet's
    // callback and return value intact, including the shared element transition on failed loads.
    private fun hookTransitLoadFailure(view: Class<*>) {
        // FinUI has separate listener classes for SVG and regular images. Their reflection order
        // is unspecified, so a first-match search can accidentally install only the SVG listener.
        val failures = try {
            view.declaredClasses.flatMap { nested ->
                nested.declaredMethods.filter { m ->
                    m.name == "onLoadFailed" && m.returnType == Boolean::class.javaPrimitiveType &&
                        m.parameterCount == 4 && m.parameterTypes[1] == Any::class.java &&
                        m.parameterTypes[2].name.startsWith("com.bumptech.glide.request.target.")
                }
            }
        } catch (t: Throwable) {
            XLog.w("Cannot inspect FinUI Glide listener", t)
            return
        }
        if (failures.isEmpty()) XLog.w("FinUI Glide listener not found, local retry unavailable")

        for (failure in failures) {
            hookMethod(failure, "${failure.declaringClass.name}#onLoadFailed") { chain ->
                val result = chain.proceed()
                val model = chain.getArg(1) as? String
                if (result == false && model != null && UrlKey.isLocalImage(model)) {
                    try {
                        chain.getArg(2)?.let { retryTransitImage(it, model) }
                    } catch (t: Throwable) {
                        XLog.w("Cannot retry transit detail image", t)
                    }
                }
                result
            }
        }
    }

    private fun retryTransitImage(target: Any, model: String) {
        val image = target.javaClass.getMethod("getView").invoke(target) as? ImageView ?: return
        val face = transit.localFace(image, config.current(), model) ?: return
        val getRequest = target.javaClass.getMethod("getRequest")
        val request = WeakReference(getRequest.invoke(target) ?: return)
        val weakTarget = WeakReference(target)
        val weakImage = WeakReference(image)
        XLog.d("Transit detail: retrying failed Glide load from provider")
        config.readCardImage(model) { bitmap ->
            // Glide stores the current request on the view. A transition or another bind can
            // supersede this request while the provider is being read on the background thread.
            val current = weakImage.get() ?: return@readCardImage
            if (!current.isAttachedToWindow || transit.localFace(current, config.current(), model) !== face) return@readCardImage
            val activity = current.context.activity()
            if (activity != null && (activity.isFinishing || activity.isDestroyed)) return@readCardImage
            val original = request.get() ?: return@readCardImage
            if (getRequest.invoke(weakTarget.get() ?: return@readCardImage) !== original) return@readCardImage
            current.setImageBitmap(bitmap)
            XLog.d("Transit detail: local retry displayed")
        }
    }

    private fun hookBrightnessUtil() {
        val c = findClass("com.finshell.finui.utils.CardCoverSettingUtil\$Companion") ?: return
        for (m in c.declaredMethods) {
            if (Modifier.isStatic(m.modifiers) || m.isSynthetic) continue
            if (!(m.name.startsWith("fetchBrightness") || m.name.startsWith("analyze"))) continue
            val idx = m.parameterTypes.indexOfFirst { it == String::class.java }
            if (idx < 0) continue
            hookArgs(m, "CardCoverSettingUtil#${m.name}") { chain, n ->
                val url = chain.getArg(idx) as? String
                val replacement = url?.let { replacementFor(it) }
                if (replacement == null) null else argsWith(chain, n, idx, replacement)
            }
        }
    }

    /** RequestManager is obfuscated: it is the type of RequestBuilder's ComponentCallbacks2 field. */
    private fun hookGlideRequestManager() {
        val cnv = findClass("com.finshell.finui.widget.imageview.CircleNetworkImageView") ?: return
        val builder = cnv.declaredMethods.firstOrNull {
            it.parameterTypes.size == 1 && it.parameterTypes[0] == String::class.java &&
                it.returnType.name.startsWith("com.bumptech.glide.")
        }?.returnType ?: return
        var rm: Class<*>? = null
        var k: Class<*>? = builder
        while (k != null && rm == null) {
            rm = k.declaredFields.map { it.type }.firstOrNull {
                it.name.startsWith("com.bumptech.glide.") && ComponentCallbacks2::class.java.isAssignableFrom(it)
            }
            k = k.superclass
        }
        val requestManager = rm ?: run {
            XLog.w("Glide RequestManager not found")
            return
        }
        for (m in requestManager.declaredMethods) {
            val p = m.parameterTypes
            if (p.size != 1 || !builder.isAssignableFrom(m.returnType)) continue
            if (p[0] != String::class.java && p[0] != Any::class.java) continue
            hookArgs(m, "RequestManager#${m.name}(${p[0].simpleName})") { chain, n ->
                val url = chain.getArg(0) as? String
                val replacement = url?.let { replacementFor(it) }
                if (replacement == null) null else argsWith(chain, n, 0, replacement)
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun replacementFor(url: String, cfg: SkinConfig = config.current()): String? {
        val r = cfg.replacementFor(url)
        if (r != null) XLog.d("replace $url -> $r")
        return r
    }

    private fun argsWith(chain: XposedInterface.Chain, argCount: Int, index: Int, value: Any?): Array<Any?> =
        Array(argCount) { i -> if (i == index) value else chain.getArg(i) }

    /** module.hook(…).intercept(…) with a stable hook id on API 102 frameworks. */
    private fun hookWith(
        method: Method,
        hooker: XposedInterface.Hooker,
        tag: String = "builtin",
    ): XposedInterface.HookHandle {
        val builder = module.hook(method)
        // The tag keeps a custom hook point from replacing a built-in hook on the same method.
        val id = if (hasHookIds) hookId(method, tag) else null
        if (id != null) builder.setId(id)
        val handle = builder.intercept(hooker)
        if (id != null) installedIds += id
        return handle
    }

    private fun findClass(name: String): Class<*>? = try {
        Class.forName(name, false, classLoader)
    } catch (t: Throwable) {
        XLog.w("class not found: $name")
        null
    }

    /**
     * Installs a hook whose [prepare] returns replacement arguments (or null to keep the call as
     * is). Module errors are contained in [prepare]; exceptions of the original method propagate
     * unchanged and the original is never invoked twice.
     */
    private fun hookArgs(
        method: Method,
        label: String,
        prepare: (chain: XposedInterface.Chain, argCount: Int) -> Array<Any?>?,
    ) {
        val argCount = method.parameterTypes.size
        hookMethod(method, label) { chain ->
            val args = try {
                prepare(chain, argCount)
            } catch (t: Throwable) {
                XLog.e("$label: module error, keeping original call", t)
                null
            }
            if (args == null) chain.proceed() else chain.proceed(args)
        }
    }

    private fun hookStringResult(method: Method, transform: (Any, String?) -> String?) {
        val label = "${method.declaringClass.simpleName}#${method.name}"
        hookMethod(method, label) { chain ->
            val result = chain.proceed()
            val instance = chain.thisObject
            if (instance == null || (result != null && result !is String)) return@hookMethod result
            try {
                transform(instance, result)
            } catch (t: Throwable) {
                XLog.w("$label: keeping wallet result", t)
                result
            }
        }
    }

    private fun hookMethod(method: Method, label: String, body: (XposedInterface.Chain) -> Any?): Boolean {
        try {
            hookWith(method,
                object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? = body(chain)
                },
            )
            installed++
            XLog.i("hooked $label")
            return true
        } catch (t: Throwable) {
            XLog.e("hook failed: $label", t)
            return false
        }
    }
}

const val STATE_CLASS_LOADER = "classLoader"
const val STATE_CONTEXT = "context"

/** Stable across module generations: one hook per executable. */
fun hookId(method: Method, tag: String): String =
    "nfcskin:$tag:" + method.declaringClass.name + "#" + method.name +
        method.parameterTypes.joinToString(",", "(", ")") { it.name }
