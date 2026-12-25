package com.wu.nfccardskin.xposed

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import com.wu.nfccardskin.core.Constants
import com.wu.nfccardskin.core.SkinConfig
import com.wu.nfccardskin.core.UrlKey
import io.github.libxposed.api.XposedModule
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Config inside the wallet process.
 *
 * 1. LSPosed remote preferences (`config/json`): synchronous, pushed live by the framework, works on
 *    cold start before the wallet has a Context. Read-only in the hooked process.
 * 2. Fallback: `SkinProvider.call("get_config")` once a Context exists, refreshed at most every 5 s
 *    on a background thread (used when the module app never reached the LSPosed service).
 *
 * Reports (card faces seen, hook heartbeat) always go to the provider, off the UI thread.
 */
class HookConfig(private val module: XposedModule) {

    @Volatile private var remote: SharedPreferences? = null
    @Volatile private var remoteJson: String? = null
    @Volatile private var remoteConfig: SkinConfig? = null

    @Volatile private var providerConfig: SkinConfig? = null
    @Volatile private var providerFetchedAt = 0L
    private val fetching = AtomicBoolean(false)

    /** The wallet's application context, once Application.attach ran (or handed over by a hot reload). */
    @Volatile var context: Context? = null
        private set
    // The idle thread times out, so an old module generation is not kept alive after a hot reload.
    private val io = ThreadPoolExecutor(1, 1, 10L, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread(r, "NfcCardSkin-io").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }
    private val reported = HashMap<String, WalletCardFaces.Face>()

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ -> readRemote(prefs) }

    fun init() {
        try {
            val prefs = module.getRemotePreferences(Constants.REMOTE_GROUP)
            remote = prefs
            readRemote(prefs)
            prefs.registerOnSharedPreferenceChangeListener(listener)
        } catch (t: Throwable) {
            XLog.w("remote preferences unavailable, will use provider", t)
        }
    }

    private fun readRemote(prefs: SharedPreferences) {
        try {
            val json = prefs.getString(Constants.REMOTE_KEY_JSON, null)
            if (json != remoteJson) {
                remoteJson = json
                remoteConfig = SkinConfig.fromJson(json)
                XLog.debug = current().debug
                XLog.i("config from LSPosed: ${remoteConfig?.mappings?.size ?: 0} mappings")
            }
        } catch (t: Throwable) {
            XLog.w("read remote config failed", t)
        }
    }

    /** Drops the framework listener before a hot reload, so the old generation can be collected. */
    fun close() {
        try {
            remote?.unregisterOnSharedPreferenceChangeListener(listener)
        } catch (_: Throwable) {
        }
    }

    fun attachContext(ctx: Context) {
        if (context != null) return
        context = ctx.applicationContext ?: ctx
        refreshFromProvider(force = true)
    }

    /** Only used when the wallet failed to decode a local card face through Glide. */
    internal fun readCardImage(model: String, onDecoded: (Bitmap) -> Unit) {
        if (!UrlKey.isLocalImage(model)) return
        val ctx = context ?: return
        io.execute {
            try {
                // The provider serves the already cropped card PNG. Avoid Glide's transformations.
                val bitmap = ctx.contentResolver.openInputStream(Uri.parse(model))?.use {
                    BitmapFactory.decodeStream(it)
                } ?: error("Cannot decode card PNG")
                ctx.mainExecutor.execute {
                    try {
                        onDecoded(bitmap)
                    } catch (t: Throwable) {
                        XLog.w("Transit detail: cannot display local card image", t)
                    }
                }
            } catch (t: Throwable) {
                XLog.w("Transit detail: cannot read local card image", t)
            }
        }
    }

    /** The config to use right now. Never blocks. */
    fun current(): SkinConfig {
        val r = remoteConfig
        val p = providerConfig
        if (System.currentTimeMillis() - providerFetchedAt > 5_000L) refreshFromProvider(force = false)
        return when {
            r != null && p != null -> if (p.version > r.version) p else r
            r != null -> r
            p != null -> p
            else -> SkinConfig.EMPTY
        }
    }

    private fun refreshFromProvider(force: Boolean) {
        val ctx = context ?: return
        if (!force && System.currentTimeMillis() - providerFetchedAt < 5_000L) return
        if (!fetching.compareAndSet(false, true)) return
        io.execute {
            try {
                val out = ctx.contentResolver.call(providerUri(), Constants.CALL_GET_CONFIG, null, null)
                val cfg = SkinConfig.fromJson(out?.getString(Constants.EXTRA_JSON))
                if (cfg != null) {
                    providerConfig = cfg
                    XLog.debug = current().debug
                }
            } catch (t: Throwable) {
                XLog.d("provider config unavailable: $t")
            } finally {
                providerFetchedAt = System.currentTimeMillis()
                fetching.set(false)
            }
        }
    }

    fun report(url: String, title: String?, source: String) {
        report(WalletCardFaces.smartCover(url) ?: WalletCardFaces.Face(url, title, source))
    }

    /** Keep the named card when a lower-level image loader sees the same URL. */
    internal fun report(face: WalletCardFaces.Face) {
        val ctx = context ?: return
        synchronized(reported) {
            val previous = reported[face.url]
            if (previous != null) {
                if (previous == face || face.source == "image") return
                if (face.title.isNullOrBlank() && previous.title != null) return
                if (previous.source == "bank" && face.source != "bank") return
            }
            reported[face.url] = face
        }
        io.execute {
            try {
                val extras = Bundle().apply {
                    putString(Constants.EXTRA_URL, face.url)
                    putString(Constants.EXTRA_TITLE, face.title)
                    putString(Constants.EXTRA_SOURCE, face.source)
                }
                ctx.contentResolver.call(providerUri(), Constants.CALL_REPORT, null, extras)
            } catch (t: Throwable) {
                synchronized(reported) { reported.remove(face.url, face) }
                XLog.d("report failed: $t")
            }
        }
    }

    fun hello(version: String, process: String, hooks: Int) {
        val ctx = context ?: return
        io.execute {
            try {
                val extras = Bundle().apply {
                    putString(Constants.EXTRA_VERSION, version)
                    putString(Constants.EXTRA_PROCESS, process)
                    putInt(Constants.EXTRA_HOOKS, hooks)
                }
                ctx.contentResolver.call(providerUri(), Constants.CALL_HELLO, null, extras)
            } catch (t: Throwable) {
                XLog.d("hello failed: $t")
            }
        }
    }

    private fun providerUri(): Uri = Uri.parse("content://${Constants.AUTHORITY}")
}
