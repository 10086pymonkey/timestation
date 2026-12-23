package com.personal.timestation.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette

/**
 * 半屏弹窗骨架。添加/编辑任务（UI-06）、重复、提醒、计时、日期选择等面板统一用它，
 * 保证圆角、留白、底部操作区一致。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(
    title: String?,
    onDismiss: () -> Unit,
    confirmLabel: String? = null,
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    titleStart: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(topStart = Dimens.RadiusSheet, topEnd = Dimens.RadiusSheet),
        dragHandle = {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(
                    Modifier
                        .height(4.dp)
                        .fillMaxWidth(0.12f)
                        .background(Palette.Divider, RoundedCornerShape(2.dp))
                )
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = Dimens.ScreenPadding)
                .navigationBarsPadding(),
        ) {
            // 无标题、无右侧操作时不保留标题行，弹层高度随内容收缩（第三次改进 P6）。
            if (title != null || titleStart != null || (confirmLabel != null && onConfirm != null)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    titleStart?.invoke()
                    if (title != null) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Palette.Ink,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (confirmLabel != null && onConfirm != null) {
                        TextButton(onClick = onConfirm, enabled = confirmEnabled) {
                            Text(
                                text = confirmLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (confirmEnabled) MaterialTheme.colorScheme.primary else Palette.Completed,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Dimens.GapSm))
            }
            content()
            Spacer(Modifier.height(Dimens.GapLg))
        }
    }
}

internal fun Modifier.editableSheetLayout(scroll: ScrollState): Modifier =
    imePadding()
        .navigationBarsPadding()
        .padding(horizontal = Dimens.ScreenPadding)
        .verticalScroll(scroll)

/** 面板内的小标题。 */
@Composable
fun SheetSectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = Palette.Sub)
    Spacer(Modifier.height(Dimens.GapSm))
}

/** 面板底部的次操作（取消/删除）。 */
@Composable
fun SheetSecondaryAction(
    label: String,
    onClick: () -> Unit,
    color: Color = Palette.Sub,
    modifier: Modifier = Modifier,
) {
    TextButton(onClick = onClick, modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = color)
    }
}
