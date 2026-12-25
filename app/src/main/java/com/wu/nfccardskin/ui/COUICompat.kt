package com.wu.nfccardskin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import com.itos.coui.button.Button as CouiButton
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icon.Icon as CouiIcon
import com.itos.coui.icons.CouiIcons
import com.itos.coui.input.CouiHapticFeedback
import com.itos.coui.input.performCouiHapticFeedback
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Item
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu as CouiMenu
import com.itos.coui.menu.couiMenuAnchor
import com.itos.coui.menu.rememberCouiMenuAnchor
import com.itos.coui.switch.Switch as CouiSwitch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiTheme as KitTheme
import com.itos.coui.topappbar.TopAppBarButton

private val ErrorColor = Color(0xFFEB3B2F)

enum class ColorSchemeMode { System, Light, Dark }

class ThemeController(val mode: ColorSchemeMode)

@Composable
fun COUITheme(controller: ThemeController, content: @Composable () -> Unit) {
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val dark = when (controller.mode) {
        ColorSchemeMode.Light -> false
        ColorSchemeMode.Dark -> true
        ColorSchemeMode.System -> systemDark
    }
    com.itos.coui.theme.CouiTheme(darkTheme = dark, content = content)
}

object COUITheme {
    val isDark: Boolean @Composable get() = KitTheme.isDark
    val colorScheme: CompatColorScheme @Composable get() = CompatColorScheme(KitTheme.colorScheme)
    val textStyles: CompatTextStyles @Composable get() = CompatTextStyles
}

@Immutable
data class CompatColorScheme(
    private val colors: com.itos.coui.theme.CouiColorScheme,
) {
    val backgroundWithCard: Color get() = colors.background
    val fillThin: Color get() = colors.outlineVariant.copy(alpha = .28f)
    val labelPrimary: Color get() = colors.onSurface
    val labelSecondary: Color get() = colors.onSurfaceVariant
    val labelTertiary: Color get() = colors.onSurfaceVariant.copy(alpha = .72f)
    val primary: Color get() = colors.accent
    val error: Color get() = ErrorColor
}

object CompatTextStyles {
    val bodyXS = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
    val bodyS = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
    val bodyM = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
    val headlineXS = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
    val headlineM = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
    val headlineL = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = CompatTextStyles.bodyM,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    BasicText(text, modifier, style.copy(color = if (color == Color.Unspecified) KitTheme.contentColor else color, textAlign = textAlign ?: TextAlign.Start), maxLines = maxLines, overflow = overflow)
}

@Composable
fun Icon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = KitTheme.contentColor,
) = CouiIcon(modifier, imageVector, contentDescription, tint)

@Composable
fun IconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    if (LocalCouiBlurEnabled.current) {
        TopAppBarButton(onClick = onClick) { content() }
    } else {
        Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

private val HelpOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "HelpOutline",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = true,
    ).apply {
        addPath(
            pathData = addPathNodes("M11,18h2v-2h-2v2zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zm0,18c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8zm0,-14c-2.21,0 -4,1.79 -4,4h2c0,-1.1 0.9,-2 2,-2s2,0.9 2,2c0,2 -3,1.75 -3,5h2c0,-2.25 3,-2.5 3,-5 0,-2.21 -1.79,-4 -4,-4z"),
            fill = SolidColor(Color.Black),
        )
    }.build()
}

object COUIIcons {
    val Back: ImageVector @Composable get() = CouiIcons.Filled.Back
    val Help: ImageVector get() = HelpOutlineIcon
    val Next: ImageVector @Composable get() = CouiIcons.Filled.Next
}

@Composable
fun Card(
    modifier: Modifier = Modifier,
    insideMargin: PaddingValues = PaddingValues(0.dp),
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = CouiPageDefaults.shape
    val clickModifier = when {
        onClick != null && onLongPress != null -> Modifier.combinedClickable(
            role = Role.Button,
            onClick = onClick,
            onLongClick = onLongPress,
        )
        onClick != null -> Modifier.clickable(role = Role.Button, onClick = onClick)
        onLongPress != null -> Modifier.combinedClickable(role = Role.Button, onLongClick = onLongPress, onClick = {})
        else -> Modifier
    }
    Column(
        modifier = modifier.clip(shape).background(CouiPageDefaults.themeColors().card).then(clickModifier).padding(insideMargin),
        content = content,
    )
}

interface CardListGroupScope {
    fun item(key: Any? = null, showDivider: Boolean = true, content: @Composable () -> Unit)
}

private data class CardRow(val key: Any?, val showDivider: Boolean, val content: @Composable () -> Unit)

private class CardListGroupScopeImpl : CardListGroupScope {
    val rows = mutableListOf<CardRow>()
    override fun item(key: Any?, showDivider: Boolean, content: @Composable () -> Unit) {
        rows += CardRow(key, showDivider, content)
    }
}

@Composable
fun CardListGroup(content: CardListGroupScope.() -> Unit) {
    val rows = CardListGroupScopeImpl().apply(content).rows
    Column {
        rows.forEachIndexed { index, row ->
            key(row.key ?: index) { row.content() }
            if (row.showDivider && index < rows.lastIndex) {
                Divider(startIndent = 16.dp, endIndent = 16.dp)
            }
        }
    }
}

@Immutable
data class CompatComponentColor(val value: Color)

object BasicComponentDefaults {
    @Composable fun titleColor(color: Color = COUITheme.colorScheme.labelPrimary) = CompatComponentColor(color)
    @Composable fun summaryColor(color: Color = COUITheme.colorScheme.labelSecondary) = CompatComponentColor(color)
}

@Composable
fun BasicComponent(
    title: String? = null,
    titleColor: CompatComponentColor = BasicComponentDefaults.titleColor(),
    summary: String? = null,
    summaryColor: CompatComponentColor = BasicComponentDefaults.summaryColor(),
    startAction: (@Composable () -> Unit)? = null,
    endActions: (@Composable RowScope.() -> Unit)? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val disabled = CouiPageDefaults.themeColors().disabled
    val rowModifier = if (selected) modifier.semantics { this.selected = true } else modifier
    Item(
        modifier = rowModifier,
        icon = startAction,
        enabled = enabled,
        onClick = onClick,
        title = {
            if (title != null) {
                CouiText(text = title, kind = CouiTextKind.ItemTitle, color = if (enabled) titleColor.value else disabled)
            }
        },
        summary = summary?.let { label ->
            { CouiText(text = label, kind = CouiTextKind.ItemSummary, color = if (enabled) summaryColor.value else disabled) }
        },
        trailing = { if (endActions != null) Row(content = endActions) },
    )
}

@Composable
fun ArrowPreference(
    title: String,
    summary: String? = null,
    modifier: Modifier = Modifier,
    endActions: (@Composable RowScope.() -> Unit)? = null,
    onClick: () -> Unit,
) {
    BasicComponent(title = title, summary = summary, onClick = onClick, modifier = modifier, endActions = {
        endActions?.invoke(this)
        CouiIcon(
            modifier = Modifier.padding(start = 4.dp).size(width = 12.dp, height = 24.dp),
            imageVector = CouiIcons.Filled.Next,
            contentDescription = null,
            tint = COUITheme.colorScheme.labelTertiary,
        )
    })
}

@Composable
fun SwitchPreference(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    BasicComponent(
        title = title,
        summary = summary,
        enabled = enabled,
        modifier = modifier
            .couiButtonFeedback(COUITheme.isDark, interaction, enabled, list = true)
            .toggleable(checked, interaction, null, enabled, Role.Switch) {
                view.performCouiHapticFeedback(CouiHapticFeedback.Switch, true)
                onCheckedChange(it)
            },
        endActions = {
            CouiSwitch(
                modifier = Modifier.padding(start = 16.dp),
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                interactionSource = interaction,
                onDragCheckedChange = onCheckedChange,
            )
        },
    )
}

@Composable
fun OverlayDropdownPreference(
    items: List<String>,
    selectedIndex: Int,
    title: String,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val menuAnchor = rememberCouiMenuAnchor()
    Box {
        BasicComponent(
            title = title,
            summary = items.getOrNull(selectedIndex),
            modifier = modifier.couiMenuAnchor(menuAnchor),
            onClick = { menuAnchor.open { expanded = true } },
            endActions = { CouiIcon(Modifier.size(16.dp), CouiIcons.Filled.Popup, null, COUITheme.colorScheme.labelTertiary) },
        )
        CouiMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            items = items.mapIndexed { index, item ->
                CouiMenuItem(value = index, text = item, selected = index == selectedIndex)
            },
            onItemClick = { selected ->
                expanded = false
                onSelectedIndexChange(selected.value)
            },
            anchor = menuAnchor,
        )
    }
}

@Composable
fun PreferenceCategory(
    title: String,
    modifier: Modifier = Modifier,
    insideMargin: PaddingValues = PaddingValues(horizontal = 32.dp),
) {
    CouiText(
        text = title,
        modifier = modifier.fillMaxWidth().padding(insideMargin).padding(top = 12.dp, bottom = 8.dp),
        kind = CouiTextKind.GroupTitle,
        textAlign = TextAlign.Start,
        color = COUITheme.colorScheme.labelSecondary,
    )
}

@Composable
fun TextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: Color = COUITheme.colorScheme.primary,
) {
    CouiButton(modifier = modifier, onClick = onClick, enabled = enabled, colors = com.itos.coui.button.CouiButtonDefaults.primaryColors(colors)) {
        Text(text, style = CompatTextStyles.bodyM)
    }
}

object ButtonDefaults {
    @Composable fun textButtonColorsPrimary(): Color = COUITheme.colorScheme.primary
}

@Composable
fun TextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    label: String,
    isError: Boolean = false,
    showClearButton: Boolean = false,
) {
    val colors = com.itos.coui.textfield.CouiTextFieldDefaults.colors(COUITheme.isDark).copy(
        cursor = if (isError) ErrorColor else COUITheme.colorScheme.primary,
    )
    com.itos.coui.textfield.TextField(
        state = state, modifier = modifier, placeholder = label, colors = colors, maxLines = 1, autoFocus = true,
        trailing = if (showClearButton && state.text.isNotEmpty()) ({
            Box(Modifier.size(36.dp).clickable { state.edit { replace(0, length, "") } }, Alignment.Center) {
                Text("×", style = CompatTextStyles.headlineXS)
            }
        }) else null,
    )
}

typealias CompatPullState = PullToRefreshState
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun rememberPullToRefreshState() = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()

@Composable
fun PullToRefresh(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    pullToRefreshState: CompatPullState = rememberPullToRefreshState(),
    contentPadding: PaddingValues = PaddingValues(),
    topAppBarScrollBehavior: Any? = null,
    refreshTexts: List<String> = emptyList(),
    content: @Composable () -> Unit,
) {
    val containerColor = CouiPageDefaults.themeColors().card
    val indicatorColor = COUITheme.colorScheme.primary
    @OptIn(ExperimentalMaterial3Api::class)
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        state = pullToRefreshState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullToRefreshState,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = contentPadding.calculateTopPadding()),
                containerColor = containerColor,
                color = indicatorColor,
            )
        },
        content = { content() },
    )
}
