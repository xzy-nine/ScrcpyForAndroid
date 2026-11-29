package io.github.miuzarte.scrcpyforandroid.widgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.miuzarte.scrcpyforandroid.constants.UiSpacing
import io.github.miuzarte.scrcpyforandroid.haptics.rememberAppHaptics
import io.github.miuzarte.scrcpyforandroid.scaffolds.MiuixSpinnerItem
import io.github.miuzarte.scrcpyforandroid.scaffolds.MiuixSpinnerOption
import notifyrelay.data.config.VirtualButtonAction
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val VirtualButtonAction.icon: ImageVector
    get() =
        when (this) {
            VirtualButtonAction.MORE -> Icons.Rounded.MoreVert
            VirtualButtonAction.HOME -> Icons.Rounded.Home
            VirtualButtonAction.BACK -> Icons.AutoMirrored.Filled.ArrowBack
            VirtualButtonAction.APP_SWITCH -> Icons.Rounded.Apps
            VirtualButtonAction.MENU -> Icons.Rounded.Menu
            VirtualButtonAction.NOTIFICATION -> Icons.Rounded.Notifications
            VirtualButtonAction.VOLUME_UP -> Icons.AutoMirrored.Rounded.VolumeUp
            VirtualButtonAction.VOLUME_DOWN -> Icons.AutoMirrored.Rounded.VolumeDown
            VirtualButtonAction.VOLUME_MUTE -> Icons.AutoMirrored.Rounded.VolumeOff
            VirtualButtonAction.POWER -> Icons.Rounded.PowerSettingsNew
            VirtualButtonAction.SCREENSHOT -> Icons.Rounded.Screenshot
            VirtualButtonAction.IME -> Icons.Rounded.Keyboard
            VirtualButtonAction.PIP -> Icons.Rounded.PictureInPictureAlt
        }

/**
 * 虚拟按钮的图标映射。
 *
 * 按钮标识与 keycode 由 :data 的 [VirtualButtonAction] 定义，图标属于界面层。
 */
class VirtualButtonBar(
    private val outsideActions: List<VirtualButtonAction>,
    private val moreActions: List<VirtualButtonAction>,
) {
    @Composable
    fun Preview(
        enabled: Boolean,
        showText: Boolean,
        onAction: (VirtualButtonAction) -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val haptics = rememberAppHaptics()
        val activeContainerColor = MiuixTheme.colorScheme.primary
        val disabledContainerColor = MiuixTheme.colorScheme.primary.copy(alpha = 0.35f)
        val activeContentColor = MiuixTheme.colorScheme.onPrimary
        val disabledContentColor = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.45f)

        var showMorePopup by remember { mutableStateOf(false) }
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(UiSpacing.Medium),
        ) {
            outsideActions.forEach { action ->
                Box(modifier = Modifier.weight(1f)) {
                    Button(
                        onClick = {
                            haptics.contextClick()
                            if (action == VirtualButtonAction.MORE) {
                                showMorePopup = true
                            } else {
                                onAction(action)
                            }
                        },
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            color = activeContainerColor,
                            disabledColor = disabledContainerColor,
                        ),
                        insideMargin = PaddingValues(0.dp),
                    ) {
                        val contentColor = if (enabled) activeContentColor else disabledContentColor
                        Icon(
                            action.icon,
                            contentDescription = action.title,
                            modifier = Modifier.size(18.dp),
                            tint = contentColor,
                        )
                        if (showText) {
                            Spacer(Modifier.width(UiSpacing.Small))
                            Text(action.title, color = contentColor)
                        }
                    }
                    if (action == VirtualButtonAction.MORE) {
                        MorePopup(
                            show = showMorePopup,
                            moreActions = moreActions,
                            onDismiss = { showMorePopup = false },
                            onAction = {
                                onAction(it)
                                showMorePopup = false
                            },
                            renderInRootScaffold = false,
                        )
                    }
                }
            }
        }
    }

    @Composable
    fun Fullscreen(
        onAction: (VirtualButtonAction) -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val haptics = rememberAppHaptics()
        var showMorePopup by remember { mutableStateOf(false) }

        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            outsideActions.forEach { action ->
                Box(modifier = Modifier.weight(1f)) {
                    Button(
                        onClick = {
                            haptics.contextClick()
                            if (action == VirtualButtonAction.MORE) {
                                showMorePopup = true
                            } else {
                                onAction(action)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 0.dp,
                        minHeight = 16.dp,
                        insideMargin = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(
                            color = Color.Black.copy(alpha = 0.1f),
                        ),
                    ) {
                        Icon(action.icon, contentDescription = action.title, tint = Color.White)
                    }

                    if (action == VirtualButtonAction.MORE) {
                        MorePopup(
                            show = showMorePopup,
                            moreActions = moreActions,
                            onDismiss = { showMorePopup = false },
                            onAction = {
                                onAction(it)
                                showMorePopup = false
                            },
                            renderInRootScaffold = true,
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun MorePopup(
        show: Boolean,
        moreActions: List<VirtualButtonAction>,
        onDismiss: () -> Unit,
        onAction: (VirtualButtonAction) -> Unit,
        renderInRootScaffold: Boolean,
    ) {
        val haptics = rememberAppHaptics()
        val spinnerItems = remember(moreActions) {
            moreActions.map { action ->
                MiuixSpinnerOption(
                    icon = {
                        Icon(
                            action.icon,
                            contentDescription = action.title,
                            modifier = Modifier
                                .padding(end = UiSpacing.CardContent),
                        )
                    },
                    title = action.title,
                )
            }
        }

        OverlayListPopup(
            show = show,
            popupPositionProvider = ListPopupDefaults.ContextMenuPositionProvider,
            alignment = PopupPositionProvider.Align.TopEnd,
            onDismissRequest = onDismiss,
            renderInRootScaffold = renderInRootScaffold,
            enableWindowDim = false,
        ) {
            ListPopupColumn {
                spinnerItems.forEachIndexed { index, option ->
                    MiuixSpinnerItem(
                        option = option,
                        entryCount = spinnerItems.size,
                        isSelected = false,
                        index = index,
                        onSelectedIndexChange = { selectedIdx ->
                            haptics.confirm()
                            onAction(moreActions[selectedIdx])
                        },
                    )
                }
            }
        }
    }
}