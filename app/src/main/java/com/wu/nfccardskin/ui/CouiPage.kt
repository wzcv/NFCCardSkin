package com.wu.nfccardskin.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.itos.coui.backdrop.ProvideCouiBackdrop
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.layout.Scaffold as CouiScaffold
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.search.CouiSearchBarState
import com.itos.coui.theme.LocalCouiTextStyle
import com.itos.coui.topappbar.CollapsingTopAppBar
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.CouiTopAppBarScrollBehavior
import com.itos.coui.topappbar.LargeTopAppBar
import com.itos.coui.topappbar.TopAppBar
import com.wu.nfccardskin.R

/** Space reserved for an app-level navigation bar drawn over a page. */
val LocalHostBottomPadding = staticCompositionLocalOf { 0.dp }

enum class CouiTopBarStyle { Large, Small, SettingsHome }

@Stable
class CouiPageContentScope(
    val contentPadding: PaddingValues,
    val scrollBehavior: CouiTopAppBarScrollBehavior,
)

fun Modifier.couiPageScroll(scope: CouiPageContentScope): Modifier =
    nestedScroll(scope.scrollBehavior.nestedScrollConnection).fillMaxHeight()

@Composable
fun isWideWindow(): Boolean {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) {
        val width = size.width.toDp()
        val height = size.height.toDp()
        width >= 840.dp || (width >= 600.dp && height < width)
    }
}

@Composable
fun CouiPageScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    topBarStyle: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    topBarBottomContent: @Composable () -> Unit = {},
    scrollState: ScrollableState? = null,
    searchState: CouiSearchBarState? = null,
    searchBar: @Composable (shadowProgress: Float) -> Unit = {},
    content: @Composable (CouiPageContentScope) -> Unit,
) {
    val scrollBehavior = if (scrollState == null) {
        CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    } else {
        CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(scrollState)
    }
    val background = COUITheme.colorScheme.backgroundWithCard
    CouiScaffold(
        modifier = modifier,
        containerColor = background,
        topBar = {
            CouiPageTopBar(
                title = title,
                scrollBehavior = scrollBehavior,
                subtitle = subtitle,
                onBack = onBack,
                style = topBarStyle,
                wide = wide,
                actions = actions,
                searchState = searchState,
                searchBar = searchBar,
                bottomContent = topBarBottomContent,
            )
        },
    ) { scaffoldPadding ->
        val navBottom = maxOf(
            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            LocalHostBottomPadding.current,
        )
        val density = LocalDensity.current
        val pagePadding = remember(scaffoldPadding, navBottom, scrollBehavior, density) {
            scrollBehavior.state.contentPadding(
                PageContentPadding(scaffoldPadding, navBottom),
                density,
            )
        }
        content(CouiPageContentScope(pagePadding, scrollBehavior))
    }
}

@Stable
private class PageContentPadding(
    private val scaffoldPadding: PaddingValues,
    private val navBottom: Dp,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
        scaffoldPadding.calculateLeftPadding(layoutDirection)

    override fun calculateTopPadding(): Dp = scaffoldPadding.calculateTopPadding() + 12.dp

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
        scaffoldPadding.calculateRightPadding(layoutDirection)

    override fun calculateBottomPadding(): Dp =
        maxOf(scaffoldPadding.calculateBottomPadding(), navBottom)
}

@Composable
fun CouiPage(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    topBarStyle: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    topBarBottomContent: @Composable () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    refreshTexts: List<String> = emptyList(),
    overlays: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    CouiPageScaffold(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        onBack = onBack,
        topBarStyle = topBarStyle,
        wide = wide,
        actions = actions,
        topBarBottomContent = topBarBottomContent,
        scrollState = listState,
    ) { page ->
        Box(Modifier.fillMaxSize()) {
            val list: @Composable () -> Unit = {
                LazyColumn(
                    state = listState,
                    overscrollEffect = rememberCouiOverscrollEffect(),
                    modifier = Modifier.couiPageScroll(page),
                    contentPadding = page.contentPadding,
                ) {
                    content()
                    item(key = "coui_page_tail") { Spacer(Modifier.height(32.dp)) }
                }
            }
            if (onRefresh != null) {
                PullToRefresh(
                    isRefreshing = refreshing,
                    onRefresh = onRefresh,
                    contentPadding = page.contentPadding,
                    topAppBarScrollBehavior = page.scrollBehavior,
                    refreshTexts = refreshTexts,
                    content = list,
                )
            } else {
                list()
            }
            overlays()
        }
    }
}

@Composable
fun CouiPageTopBar(
    title: String,
    scrollBehavior: CouiTopAppBarScrollBehavior,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    style: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    searchState: CouiSearchBarState? = null,
    searchBar: @Composable (shadowProgress: Float) -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
) {
    val isCompact = style == CouiTopBarStyle.Small || (wide && style == CouiTopBarStyle.Large)
    val blurEnabled = LocalCouiBlurEnabled.current
    val background = COUITheme.colorScheme.backgroundWithCard
    val navigation: @Composable () -> Unit = {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(COUIIcons.Back, contentDescription = stringResource(R.string.common_back), modifier = Modifier.size(24.dp))
            }
        }
    }
    val topBarContent: @Composable () -> Unit = {
        when {
            searchState != null -> {
                val header = scrollBehavior.state
                CollapsingTopAppBar(
                    title = title,
                    state = header,
                    searchState = searchState,
                    useCouiBlur = blurEnabled,
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (onBack != null && !searchState.active) {
                            Box(Modifier.padding(start = 12.dp)) { navigation() }
                        }
                        Box(Modifier.weight(1f)) { searchBar(header.collapsedFraction) }
                    }
                }
            }
            isCompact -> {
                TopAppBar(
                    title = { Text(title, style = LocalCouiTextStyle.current, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = navigation,
                    actions = actions,
                    dark = COUITheme.isDark,
                    useCouiBlur = blurEnabled,
                )
            }
            else -> {
                val home = style == CouiTopBarStyle.SettingsHome
                LargeTopAppBar(
                    title = {
                        Column {
                            Text(
                                title,
                                style = LocalCouiTextStyle.current,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (subtitle.isNotEmpty()) {
                                Text(subtitle, style = COUITheme.textStyles.bodyS, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    },
                    navigationIcon = navigation,
                    actions = actions,
                    scrollBehavior = scrollBehavior,
                    dark = COUITheme.isDark,
                    expandedHeight = if (home) 132.dp else CouiTopAppBarDefaults.expandedHeight,
                    collapsedHeight = CouiTopAppBarDefaults.collapsedHeight,
                    useCouiBlur = blurEnabled,
                )
            }
        }
    }
    Column(modifier) {
        if (blurEnabled) {
            topBarContent()
        } else {
            // Sample a solid sibling when the user disables background blur.
            val backdrop = rememberCouiBackdrop()
            Box {
                Box(Modifier.matchParentSize().couiBackdrop(backdrop).background(background))
                ProvideCouiBackdrop(backdrop, content = topBarContent)
            }
        }
        bottomContent()
    }
}
