package com.wu.nfccardskin.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.chip.ChipTab
import com.itos.coui.chip.ChipTabRow
import com.itos.coui.chip.CouiChipTabItem
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Group
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.wu.nfccardskin.R
import com.wu.nfccardskin.core.Constants
import com.wu.nfccardskin.core.Repository
import com.wu.nfccardskin.core.UiState
import com.wu.nfccardskin.core.catalog.CatalogCategory
import com.wu.nfccardskin.core.catalog.CatalogLine
import com.wu.nfccardskin.core.catalog.CatalogItem
import com.wu.nfccardskin.core.catalog.OnlineCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Categories of the online library, in tab order; null = local favourites. */
private val LIBRARY_TABS: List<CatalogCategory?> = listOf(CatalogCategory.TRANSIT, CatalogCategory.IP, CatalogCategory.BANK, null)

/** UI state of the online library (卡面库) inside the gallery. */
@Stable
class OnlineLibraryState internal constructor(
    private val catalog: OnlineCatalog,
    initialLine: CatalogLine,
) {
    var tab by mutableIntStateOf(0)
        private set
    var group by mutableStateOf<String?>(null)
    // Keep the selected group in view while the search results replace the browsing grid.
    val groupScroll = LazyListState()
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var activeLine by mutableStateOf(initialLine)
    private var loadToken = 0
    private val loaded = mutableStateMapOf<Pair<CatalogLine, CatalogCategory>, List<CatalogItem>>()
    private var favorites by mutableStateOf(catalog.favorites())

    val category: CatalogCategory? get() = LIBRARY_TABS[tab]

    /** The whole current category (or the favourites). */
    val items: List<CatalogItem>
        get() = when (val c = category) {
            null -> favorites
            else -> loaded[activeLine to c].orEmpty()
        }

    fun selectTab(index: Int) {
        if (index == tab) return
        loadToken++
        tab = index
        group = null
        groupScroll.requestScrollToItem(0)
        loading = false
        error = null
    }

    fun isFavorite(item: CatalogItem): Boolean = favorites.any { it.key == item.key }

    fun toggleFavorite(item: CatalogItem) {
        catalog.setFavorite(item, !isFavorite(item))
        favorites = catalog.favorites()
        if (category == null && favorites.none { it.group == group }) group = null
    }

    suspend fun load(force: Boolean, line: CatalogLine = activeLine) {
        val token = ++loadToken
        activeLine = line
        val c = category
        if (c == null) {
            loading = false
            error = null
            favorites = catalog.favorites()
            if (favorites.none { it.group == group }) group = null
            return
        }
        val cacheKey = line to c
        if (!force && loaded.containsKey(cacheKey)) {
            loading = false
            error = null
            if (loaded[cacheKey].orEmpty().none { it.group == group }) group = null
            return
        }
        loading = true
        error = null
        try {
            val items = catalog.load(c, line, force)
            loaded[cacheKey] = items
            if (token == loadToken && category == c && activeLine == line && items.none { it.group == group }) {
                group = null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (token == loadToken && category == c && activeLine == line) {
                error = failure.message ?: failure.javaClass.simpleName
            }
        } finally {
            if (token == loadToken) loading = false
        }
    }
}

/** The library state; loads the current category whenever the library is [active]. */
@Composable
fun rememberOnlineLibraryState(
    catalog: OnlineCatalog,
    line: CatalogLine,
    active: Boolean,
): OnlineLibraryState {
    val s = remember(catalog) { OnlineLibraryState(catalog, line) }
    val tab = s.tab
    LaunchedEffect(s, active, tab, line) { if (active) s.load(force = false, line = line) }
    return s
}

/** The grid used by the gallery: card faces in columns of at least 150dp. */
@Composable
fun CardGrid(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    state: LazyGridState = rememberLazyGridState(),
    content: LazyGridScope.() -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 150.dp),
        modifier = modifier,
        state = state,
        overscrollEffect = rememberCouiOverscrollEffect(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

fun LazyGridScope.fullSpan(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

/** Section title inside a [CardGrid] (the grid already has the 16dp page margin). */
@Composable
fun GridTitle(title: String, modifier: Modifier = Modifier) {
    CouiText(
        modifier = modifier.padding(horizontal = CouiPageDefaults.rowPadding),
        text = title,
        kind = CouiTextKind.GroupTitle,
        color = COUITheme.colorScheme.labelSecondary,
    )
}

/** Category tabs, group chips and tiles of the online library. */
fun LazyGridScope.onlineLibraryItems(
    lib: OnlineLibraryState,
    groups: List<Pair<String, Int>>,
    shown: List<CatalogItem>,
    total: Int,
    proxy: Boolean,
    onOpen: (CatalogItem) -> Unit,
) {
    fullSpan("lib_tabs") {
        LibraryFilters(lib, groups, total)
    }
    fullSpan("lib_status") {
        GridTitle(
            title = when {
                lib.loading -> stringResource(R.string.online_loading)
                lib.error != null -> stringResource(R.string.online_error, lib.error.orEmpty())
                lib.category == null && total == 0 -> stringResource(R.string.online_favorites_empty)
                else -> stringResource(R.string.online_count, shown.size)
            },
        )
    }
    items(shown, key = { "lib:" + it.key }) { item ->
        OnlineTile(item = item, proxy = proxy, onClick = { onOpen(item) })
    }
}

@Composable
private fun LibraryFilters(lib: OnlineLibraryState, groups: List<Pair<String, Int>>, total: Int) {
    val backdrop = rememberCouiBackdrop()
    val categories = listOf(
        R.string.online_transit, R.string.online_ip, R.string.online_bank, R.string.online_favorites,
    ).mapIndexed { index, label -> CouiChipTabItem(index, stringResource(label)) }
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().couiBackdrop(backdrop).background(COUITheme.colorScheme.backgroundWithCard))
        Column {
            ChipTabRow(
                modifier = Modifier.fillMaxWidth(),
                items = categories,
                selectedKey = lib.tab,
                onSelectedKeyChange = { lib.selectTab(it as Int) },
                backdrop = backdrop,
            )
            // Some categories contain hundreds of groups. Only render chips in the viewport.
            if (groups.size > 1) key(lib.tab) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    state = lib.groupScroll,
                    contentPadding = PaddingValues(horizontal = CouiPageDefaults.horizontalMargin, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        ChipTab(
                            label = stringResource(R.string.online_group_all) + "  $total",
                            selected = lib.group == null,
                            onClick = { lib.group = null },
                            backdrop = backdrop,
                        )
                    }
                    items(groups, key = { it.first }) { (group, count) ->
                        ChipTab(
                            label = "$group  $count",
                            selected = lib.group == group,
                            onClick = { lib.group = if (lib.group == group) null else group },
                            backdrop = backdrop,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun OnlineTile(
    item: CatalogItem,
    proxy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier, insideMargin = PaddingValues(8.dp), onClick = onClick) {
        OnlineImage(item = item, proxy = proxy, width = 360, modifier = Modifier.fillMaxWidth())
        Text(
            text = item.title.ifBlank { stringResource(R.string.card_untitled) },
            modifier = Modifier.padding(top = 6.dp),
            style = COUITheme.textStyles.bodyM,
            color = COUITheme.colorScheme.labelPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.group.isNotBlank()) {
            Text(
                text = item.group,
                style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Library image: proxied thumbnail first, the original when the proxy fails or is off. */
@Composable
fun OnlineImage(
    item: CatalogItem,
    proxy: Boolean,
    width: Int,
    modifier: Modifier = Modifier,
) {
    var original by remember(item.key, proxy) { mutableStateOf(!proxy) }
    Box(
        modifier = modifier
            .aspectRatio(Constants.CARD_RATIO)
            .clip(RoundedCornerShape(10.dp))
            .background(COUITheme.colorScheme.fillThin),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = if (original) item.imageUrl else OnlineCatalog.thumbnailUrl(item.imageUrl, width),
            contentDescription = item.title,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            onError = { if (!original) original = true },
        )
    }
}

/**
 * Bottom sheet of an online card face: apply (to [pickFor], or to a card picked from the list),
 * crop first, save to the gallery, favourite, copy the original URL.
 */
@Composable
fun OnlineItemSheet(
    item: CatalogItem?,
    onDismiss: () -> Unit,
    pickFor: String?,
    lib: OnlineLibraryState,
    state: UiState,
    repo: Repository,
    nav: Navigator,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    // Keeps the item while the sheet animates out.
    var last by remember { mutableStateOf<CatalogItem?>(null) }
    SideEffect { if (item != null) last = item }
    val shown = item ?: last
    val proxy = state.settings.catalogProxy
    val line = CatalogLine.fromPreferenceIndex(state.settings.catalogLine)

    fun launchBusy(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            runCatching { block() }.onFailure { context.toast(R.string.online_download_failed) }
            busy = false
        }
    }

    ActionSheet(
        show = item != null,
        title = shown?.title?.ifBlank { stringResource(R.string.card_untitled) },
        onDismiss = { if (!busy) onDismiss() },
        trailingButton = shown?.let { face ->
            val favorite = lib.isFavorite(face)
            CouiSheetButton(
                onClick = { lib.toggleFavorite(face) },
                icon = {
                    Icon(
                        modifier = Modifier.size(24.dp),
                        imageVector = if (favorite) CouiIcons.Filled.Favorite else CouiIcons.Outlined.Favorite,
                        contentDescription = stringResource(if (favorite) R.string.online_unfavorite else R.string.online_favorite),
                        tint = if (favorite) COUITheme.colorScheme.primary else COUITheme.colorScheme.labelPrimary,
                    )
                },
            )
        },
    ) {
        val it = shown ?: return@ActionSheet
        val pickName = pickFor?.let { url -> state.cards.firstOrNull { c -> c.url == url }?.let { c -> state.nameOf(c) } }
        Column(Modifier.padding(bottom = CouiPageDefaults.groupSpacing)) {
            val details = listOf(it.group, it.source).filter { label -> label.isNotBlank() }.joinToString(" · ")
            Group(footer = details) {
                OnlineImage(item = it, proxy = proxy, width = 900, modifier = Modifier.fillMaxWidth())
            }
            Group {
                CardListGroup {
                    if (pickFor != null) {
                        item {
                            BasicComponent(
                                title = stringResource(R.string.online_apply_this, pickName ?: stringResource(R.string.card_untitled)),
                                summary = if (busy) stringResource(R.string.online_downloading) else stringResource(R.string.online_apply_summary),
                                enabled = !busy,
                                onClick = {
                                    launchBusy {
                                        repo.saveOnline(it, pickFor, line)
                                        context.toast(R.string.toast_applied)
                                        onDismiss()
                                        nav.popUntil { r -> r is Route.CardEdit }
                                    }
                                },
                            )
                        }
                    }
                    item {
                        BasicComponent(
                            title = stringResource(R.string.online_crop),
                            summary = stringResource(R.string.online_crop_summary),
                            enabled = !busy,
                            onClick = {
                                launchBusy {
                                    val file = repo.catalog.download(it, line)
                                    onDismiss()
                                    nav.push(Route.Crop(Uri.fromFile(file), pickFor))
                                }
                            },
                        )
                    }
                    if (pickFor == null) {
                        item {
                            BasicComponent(
                                title = stringResource(R.string.online_save),
                                summary = if (busy) stringResource(R.string.online_downloading) else null,
                                enabled = !busy,
                                onClick = {
                                    launchBusy {
                                        repo.saveOnline(it, null, line)
                                        context.toast(R.string.toast_saved)
                                    }
                                },
                            )
                        }
                    }
                    item {
                        BasicComponent(title = stringResource(R.string.online_copy_url), onClick = { context.copyText(it.imageUrl) })
                    }
                }
            }
            if (pickFor == null) {
                val cards = state.visibleCards
                Group(title = stringResource(R.string.gallery_apply_title)) {
                    CardListGroup {
                        if (cards.isEmpty()) {
                            item { BasicComponent(title = stringResource(R.string.home_cards_empty_title)) }
                        }
                        for (c in cards) {
                            item(key = c.url) {
                                BasicComponent(
                                    title = state.nameOf(c) ?: stringResource(R.string.card_untitled),
                                    startAction = { CardFace(model = c.url, modifier = Modifier.width(64.dp)) },
                                    enabled = !busy,
                                    onClick = {
                                        launchBusy {
                                            repo.saveOnline(it, c.url, line)
                                            context.toast(R.string.toast_applied)
                                            onDismiss()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
