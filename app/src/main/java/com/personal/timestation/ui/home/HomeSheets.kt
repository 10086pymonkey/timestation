package com.personal.timestation.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.personal.timestation.ui.taskeditor.HourMinuteWheel
import com.personal.timestation.data.repository.EditScope
import com.personal.timestation.model.TaskCard
import com.personal.timestation.ui.components.EmptyState
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette
import androidx.compose.ui.text.style.TextOverflow
import com.personal.timestation.ui.components.CompactConfirmDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodoInboxSheet(
    todos: List<TaskCard>,
    onDismiss: () -> Unit,
    onDeleteTask: (TaskCard) -> Unit,
    onOpenTask: (TaskCard) -> Unit,
) {
    var deleteTarget by remember { mutableStateOf<TaskCard?>(null) }
    ModalBottomSheet(
        modifier = Modifier.testTag("todo-inbox"),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(topStart = Dimens.RadiusSheet, topEnd = Dimens.RadiusSheet),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Dimens.ScreenPadding)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("待办箱", style = MaterialTheme.typography.titleMedium, color = Palette.Ink)
                Spacer(Modifier.width(8.dp))
                Text(todos.size.toString(), style = MaterialTheme.typography.labelMedium, color = Palette.Sub)
            }
            Spacer(Modifier.height(Dimens.GapMd))
            if (todos.isEmpty()) {
                EmptyState(title = "待办箱是空的", description = "添加任务时选「待办」即可暂不安排日期")
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(todos, key = { it.occurrenceId }) { card ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(Palette.Background).padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                card.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Palette.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            InboxAction("删除", Palette.Overdue) { deleteTarget = card }
                            InboxAction("编辑", MaterialTheme.colorScheme.primary) { onOpenTask(card) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (deleteTarget != null) {
            CompactConfirmDialog(
                title = "删除待办",
                onConfirm = {
                    val target = deleteTarget
                    deleteTarget = null
                    if (target != null) onDeleteTask(target)
                },
                onDismiss = { deleteTarget = null },
            )
        }
    }
}

@Composable
private fun InboxAction(label: String, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
    }
}

/**
 * 补勾时间：非计时任务在过去日期勾选完成时，选择原来的大致完成时间（PRD 7.2）。
 * 不选择就按当前时刻记录；归属日始终是原安排日。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackfillTimeSheet(
    onDismiss: () -> Unit,
    onConfirm: (Int?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val now = java.time.LocalTime.now()
    var hour by remember { mutableIntStateOf(now.hour) }
    var minute by remember { mutableIntStateOf(now.minute) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(topStart = Dimens.RadiusSheet, topEnd = Dimens.RadiusSheet),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Text("完成时间", style = MaterialTheme.typography.titleMedium, color = Palette.Ink)
            HourMinuteWheel(hour, minute, { hour = it }, { minute = it })

            Spacer(Modifier.height(Dimens.GapMd))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "跳过（按当前时间）",
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.Sub,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onConfirm(null) }
                        .padding(vertical = 8.dp),
                )
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Dimens.RadiusButton))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable { onConfirm(hour * 60 + minute) }
                        .padding(horizontal = 22.dp, vertical = 10.dp)
                ) {
                    Text("确认完成", style = MaterialTheme.typography.labelLarge, color = Color.White)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * 重复任务的作用范围选择（PRD 6.3）。
 * 保存时问"改这一次还是以后都改"，删除时问"删这一次还是以后都删"。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScopePickSheet(
    title: String,
    firstLabel: String,
    secondLabel: String,
    firstHint: String,
    secondHint: String,
    onPick: (EditScope) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(topStart = Dimens.RadiusSheet, topEnd = Dimens.RadiusSheet),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Ink)
            Spacer(Modifier.height(Dimens.GapSm))
            Text(
                "选择影响范围。已经完成的记录不会被改写。",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Sub,
            )
            Spacer(Modifier.height(Dimens.GapLg))
            ScopeRow(firstLabel, firstHint) { onPick(EditScope.THIS_ONLY) }
            Spacer(Modifier.height(Dimens.GapSm))
            ScopeRow(secondLabel, secondHint) { onPick(EditScope.THIS_AND_FUTURE) }
            Spacer(Modifier.height(Dimens.GapLg))
        }
    }
}

@Composable
private fun ScopeRow(label: String, hint: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Dimens.RadiusCard))
            .background(Palette.Background)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.Ink)
        Spacer(Modifier.height(2.dp))
        Text(hint, style = MaterialTheme.typography.labelSmall, color = Palette.Sub)
    }
}
