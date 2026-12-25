package com.wu.nfccardskin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.layout.Scaffold as CouiScaffold
import com.itos.coui.navigation.CouiNavigationBarDefaults
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.navigation.NavigationBar
import com.wu.nfccardskin.R
import com.wu.nfccardskin.core.Repository
import com.wu.nfccardskin.core.ServiceState
import com.wu.nfccardskin.core.UiState
import kotlinx.coroutines.launch

const val TAB_HOME = 0
const val TAB_CARDS = 1
const val TAB_GALLERY = 2
const val TAB_SETTINGS = 3

private enum class MainTab(val label: Int, val icon: ImageVector, val selectedIcon: ImageVector) {
    Home(R.string.tab_home, TabHome, TabHomeFilled),
    Cards(R.string.tab_cards, TabCards, TabCardsFilled),
    Gallery(R.string.tab_gallery, TabGallery, TabGalleryFilled),
    Settings(R.string.tab_settings, TabSettings, TabSettingsFilled),
}

/** The four tabs and a COUI-Kit floating navigation bar on compact windows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainShell(
    tab: Int,
    onTabChange: (Int) -> Unit,
    state: UiState,
    service: ServiceState,
    repo: Repository,
    nav: Navigator,
    modifier: Modifier = Modifier,
) {
    val tabs = MainTab.entries
    var bottomBarSize by remember(state.settings.bottomBarSize) { mutableIntStateOf(state.settings.bottomBarSize) }
    val pagerState = rememberPagerState(initialPage = tab.coerceIn(0, tabs.lastIndex)) { tabs.size }
    val scope = rememberCoroutineScope()
    val select: (Int) -> Unit = { index ->
        onTabChange(index)
        scope.launch { pagerState.animateScrollToPage(index, animationSpec = tween(300)) }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { onTabChange(it) }
    }
    BackHandler(enabled = pagerState.currentPage != 0) { select(0) }

    val pages: @Composable (Modifier) -> Unit = { pageModifier ->
        HorizontalPager(
            state = pagerState,
            modifier = pageModifier,
            verticalAlignment = Alignment.Top,
            beyondViewportPageCount = 1,
        ) { page ->
            when (tabs[page]) {
                MainTab.Home -> HomePage(state = state, service = service, repo = repo, nav = nav, onOpenTab = select)
                MainTab.Cards -> CardsPage(state = state, repo = repo, nav = nav)
                MainTab.Gallery -> GalleryPage(
                    pickFor = null,
                    state = state,
                    repo = repo,
                    nav = nav,
                    active = pagerState.currentPage == TAB_GALLERY,
                )
                MainTab.Settings -> SettingsPage(
                    state = state,
                    repo = repo,
                    nav = nav,
                    bottomBarSize = bottomBarSize,
                    onBottomBarSizeChange = { bottomBarSize = it },
                    onBottomBarSizeChangeFinished = { repo.setBottomBarSize(bottomBarSize) },
                )
            }
        }
    }

    val wide = isWideWindow()
    if (wide) {
        Row(modifier.fillMaxSize()) {
            MainNavigationRail(pagerState, tabs, select)
            pages(Modifier.weight(1f))
        }
    } else {
        val dark = COUITheme.isDark
        val blurEnabled = LocalCouiBlurEnabled.current
        val density = LocalDensity.current
        val items = tabs.map {
            CouiNavigationItem(
                title = stringResource(it.label),
                icon = it.icon,
                selectedIcon = it.selectedIcon,
            )
        }
        CouiScaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = COUITheme.colorScheme.backgroundWithCard,
            bottomBar = {
                val scale = bottomBarSize / 100f
                val barDensity = Density(density.density * 1.08f * scale, density.fontScale)
                CompositionLocalProvider(LocalDensity provides barDensity) {
                    NavigationBar(
                        modifier = Modifier.layout { measurable, constraints ->
                            val defaultWidth = constraints.maxWidth - with(density) { 60.dp.roundToPx() }
                            val maxWidth = constraints.maxWidth - with(density) { 32.dp.roundToPx() }
                            val menuWidth = (defaultWidth * scale).toInt().coerceAtMost(maxWidth).coerceAtLeast(0)
                            // The kit reserves 68dp for actions and 16dp of outer padding on each side.
                            val barWidth = menuWidth + 2 * (68.dp.roundToPx() + 16.dp.roundToPx())
                            val bar = measurable.measure(constraints.copy(minWidth = 0, maxWidth = barWidth))
                            layout(constraints.maxWidth, bar.height) {
                                bar.placeRelative((constraints.maxWidth - bar.width) / 2, 0)
                            }
                        },
                        items = items,
                        selectedIndex = pagerState.targetPage,
                        visible = WindowInsets.imeAnimationTarget.getBottom(density) == 0,
                        onSelection = select,
                        dark = dark,
                        material = CouiNavigationBarDefaults.material(dark).copy(
                            blurRadius = if (blurEnabled) 25f else 0f,
                        ),
                    )
                }
            },
        ) { innerPadding ->
            CompositionLocalProvider(LocalHostBottomPadding provides innerPadding.calculateBottomPadding()) {
                Box(Modifier.fillMaxSize()) {
                    pages(Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun MainNavigationRail(
    pagerState: PagerState,
    tabs: List<MainTab>,
    onSelect: (Int) -> Unit,
) {
    val railInsets = WindowInsets.systemBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
    val dark = COUITheme.isDark
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .background(COUITheme.colorScheme.backgroundWithCard)
            .windowInsetsPadding(railInsets)
            .width(88.dp)
            .padding(horizontal = 8.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        tabs.forEachIndexed { index, tab ->
            val selected = pagerState.targetPage == index
            val contentColor = if (selected) COUITheme.colorScheme.primary else COUITheme.colorScheme.labelSecondary
            val interaction = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) COUITheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                    .couiButtonFeedback(dark, interaction, enabled = true, list = false)
                    .semantics { this.selected = selected }
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (selected) tab.selectedIcon else tab.icon,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = contentColor,
                )
                Text(
                    text = stringResource(tab.label),
                    style = COUITheme.textStyles.bodyXS,
                    color = contentColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
