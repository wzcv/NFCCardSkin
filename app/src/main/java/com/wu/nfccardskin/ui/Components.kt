package com.wu.nfccardskin.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wu.nfccardskin.R
import com.wu.nfccardskin.core.Constants
import com.wu.nfccardskin.core.SkinTarget
import com.wu.nfccardskin.core.UiState
import com.itos.coui.dialog.CouiDialogAction as KitDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.dialog.Dialog as KitDialog
import com.itos.coui.menu.rememberCouiWindowBackdrop
import com.itos.coui.sheet.BottomSheet as KitBottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.sheet.CouiSheetDefaults
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import java.io.File

/** A card face at the wallet's ratio: [model] is a URL / file URI string, or null for a placeholder. */
@Composable
fun CardFace(
    model: Any?,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
) {
    // Coil requires a numeric resource ID. Resolve it against the installed wallet version.
    val image = if (model == Constants.DEFAULT_BANK_FACE) {
        val context = LocalContext.current
        remember(context) {
            runCatching {
                val wallet = Constants.WALLET_PACKAGE
                val resources = context.packageManager.getResourcesForApplication(wallet)
                val id = resources.getIdentifier(Constants.BANK_PLACEHOLDER, "drawable", wallet)
                if (id != 0) "android.resource://$wallet/$id" else null
            }.getOrNull()
        }
    } else model
    Box(
        modifier = modifier
            .aspectRatio(Constants.CARD_RATIO)
            .clip(RoundedCornerShape(12.dp))
            .background(COUITheme.colorScheme.fillThin),
        contentAlignment = Alignment.Center,
    ) {
        if (image == null) {
            val label = if (model == Constants.DEFAULT_BANK_FACE) stringResource(R.string.card_original) else placeholder
            if (label != null) {
                Text(
                    text = label,
                    modifier = Modifier.padding(8.dp),
                    style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelTertiary,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            AsyncImage(
                model = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/** What to show for a mapping value. */
fun SkinTarget?.previewModel(state: UiState): Any? = when (this) {
    is SkinTarget.Image -> {
        val wanted = this.name
        state.images.firstOrNull { it.name == wanted }?.let { Uri.fromFile(File(it.path)).toString() }
    }
    is SkinTarget.Url -> url
    null -> null
}

fun Context.toast(resId: Int) {
    Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()
}

fun Context.toast(text: String) {
    Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}

fun Context.copyText(text: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("card url", text))
    toast(R.string.toast_copied)
}

private data class DialogBackdrop(
    val backdrop: com.itos.coui.backdrop.CouiBackdrop?,
    val material: com.itos.coui.dialog.CouiDialogMaterial?,
)

@Composable
private fun rememberDialogBackdrop(): DialogBackdrop {
    val backdrop = rememberCouiWindowBackdrop()
        .takeIf { LocalCouiBlurEnabled.current && CouiDialogDefaults.isMaterialSupported() }
    val material = backdrop?.let { CouiDialogDefaults.material(COUITheme.isDark) }
    return DialogBackdrop(backdrop, material)
}

/** Two-button confirmation; destructive actions use COUI-Kit's destructive neutral action styling. */
@Composable
fun ConfirmDialog(
    show: Boolean,
    title: String,
    summary: String?,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    dismissText: String? = null,
) {
    val blur = rememberDialogBackdrop()
    val cancel = KitDialogAction(dismissText ?: stringResource(R.string.common_cancel), onDismiss)
    if (destructive) {
        KitDialog(
            modifier = modifier,
            visible = show,
            onDismissRequest = onDismiss,
            title = title,
            message = summary,
            confirmAction = cancel,
            neutralAction = KitDialogAction(confirmText, onConfirm),
            backdrop = blur.backdrop,
            material = blur.material,
        )
    } else {
        KitDialog(
            modifier = modifier,
            visible = show,
            onDismissRequest = onDismiss,
            title = title,
            message = summary,
            confirmAction = KitDialogAction(confirmText, onConfirm, style = CouiDialogActionStyle.Primary),
            dismissAction = cancel,
            backdrop = blur.backdrop,
            material = blur.material,
        )
    }
}

/** One-button information dialog (usage guide, FAQ). */
@Composable
fun InfoDialog(
    show: Boolean,
    title: String,
    summary: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val blur = rememberDialogBackdrop()
    KitDialog(
        modifier = modifier,
        visible = show,
        onDismissRequest = onDismiss,
        title = title,
        message = summary,
        confirmAction = KitDialogAction(
            stringResource(R.string.common_confirm),
            onDismiss,
            style = CouiDialogActionStyle.Primary,
        ),
        backdrop = blur.backdrop,
        material = blur.material,
    )
}

/**
 * Single-line input dialog. [validate] returns an error message or null; an accepted value is
 * passed trimmed to [onConfirm].
 */
@Composable
fun InputDialog(
    show: Boolean,
    title: String,
    initial: String,
    label: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    validate: (String) -> String? = { null },
) {
    val field = rememberTextFieldState(initial)
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(show) {
        if (show) {
            field.setTextAndPlaceCursorAtEnd(initial)
            error = null
        }
    }
    val blur = rememberDialogBackdrop()
    KitDialog(
        modifier = modifier,
        visible = show,
        onDismissRequest = onDismiss,
        title = title,
        confirmAction = KitDialogAction(
            stringResource(R.string.common_confirm),
            onClick = {
                val value = field.text.toString().trim()
                val validationError = validate(value)
                if (validationError == null) onConfirm(value) else error = validationError
            },
            style = CouiDialogActionStyle.Primary,
        ),
        dismissAction = KitDialogAction(stringResource(R.string.common_cancel), onDismiss),
        backdrop = blur.backdrop,
        material = blur.material,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(
                state = field,
                modifier = Modifier.fillMaxWidth(),
                label = label,
                isError = error != null,
                showClearButton = true,
            )
            error?.let {
                Text(text = it, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.error)
            }
        }
    }
}

private const val INITIAL_SHEET_FRACTION = 0.50f
private const val MIN_SHEET_FRACTION = 0.32f
private const val MAX_SHEET_FRACTION = 0.92f

/** The sheet owns vertical scrolling so its toolbar stays visible above long content. */
@Composable
fun ActionSheet(
    show: Boolean,
    title: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    trailingButton: CouiSheetButton? = null,
    content: @Composable () -> Unit,
) {
    val visible = remember { mutableStateOf(show) }
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    var heightFraction by remember { mutableFloatStateOf(INITIAL_SHEET_FRACTION) }
    val dismiss by rememberUpdatedState(onDismiss)
    SideEffect {
        if (show && !visible.value) heightFraction = INITIAL_SHEET_FRACTION
        visible.value = show
    }
    val resize = Modifier
        .semantics {
            if (heightFraction < MAX_SHEET_FRACTION) {
                expand {
                    heightFraction = MAX_SHEET_FRACTION
                    true
                }
            }
            if (heightFraction > MIN_SHEET_FRACTION) {
                collapse {
                    heightFraction = MIN_SHEET_FRACTION
                    true
                }
            }
        }
        .pointerInput(show, screenHeight) {
            if (!show) return@pointerInput
            val header = CouiSheetDefaults.handleHeight + CouiSheetDefaults.toolbarTopSpacing + CouiSheetDefaults.toolbarHeight
            val heightPx = screenHeight.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (down.position.y > header.toPx()) return@awaitEachGesture
                var requested = heightFraction
                fun resizeBy(delta: Float) {
                    requested = (requested - delta / heightPx).coerceAtMost(MAX_SHEET_FRACTION)
                    heightFraction = requested.coerceAtLeast(MIN_SHEET_FRACTION)
                }
                val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                    change.consume()
                    resizeBy(overSlop)
                } ?: return@awaitEachGesture
                val released = verticalDrag(drag.id) { change ->
                    resizeBy(change.positionChange().y)
                    change.consume()
                }
                if (released && requested < MIN_SHEET_FRACTION - 56.dp.toPx() / heightPx) dismiss()
            }
        }
    val backdrop = rememberCouiWindowBackdrop()
        .takeIf { LocalCouiBlurEnabled.current && CouiDialogDefaults.isMaterialSupported() }
    val material = backdrop?.let { CouiSheetDefaults.material(COUITheme.isDark) }
    KitBottomSheet(
        modifier = modifier.then(resize),
        visible = visible,
        onDismissRequest = onDismiss,
        sheetHeight = screenHeight * heightFraction,
        draggable = false,
        showDragHandle = true,
        leadingButton = CouiSheetButton(label = stringResource(R.string.common_close), onClick = onDismiss),
        titleContent = title?.let { { CouiText(text = it, kind = CouiTextKind.SheetTitle) } },
        trailingButton = trailingButton,
        backdrop = backdrop,
        material = material,
        content = { content() },
    )
}
