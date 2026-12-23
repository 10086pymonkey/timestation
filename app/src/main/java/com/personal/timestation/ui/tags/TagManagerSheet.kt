package com.personal.timestation.ui.tags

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.timestation.data.local.TagEntity
import com.personal.timestation.ui.components.EmptyState
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette

/**
 * 标签管理。删除标签时，使用它的任务变为"无标签"，历史记录保留（2026-11-02 确认）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagManagerSheet(
    tags: List<TagEntity>,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<TagEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<TagEntity?>(null) }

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
            Text("标签管理", style = MaterialTheme.typography.titleMedium, color = Palette.Ink)
            Spacer(Modifier.height(Dimens.GapMd))

            if (tags.isEmpty()) {
                EmptyState(title = "还没有标签", description = "在下面输入名称新建")
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(tags, key = { it.id }) { tag ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Palette.Background)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                tag.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Palette.Ink,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "重命名",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        renaming = tag
                                        renameText = tag.name
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "删除",
                                style = MaterialTheme.typography.labelSmall,
                                color = Palette.Overdue,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { deleting = tag }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(Dimens.GapMd))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    value = newName,
                    onValueChange = { newName = it.take(12) },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 14.sp, color = Palette.Ink),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Palette.Background)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    decorationBox = { inner ->
                        Box {
                            if (newName.isEmpty()) {
                                Text("新建标签", fontSize = 14.sp, color = Palette.Completed)
                            }
                            inner()
                        }
                    },
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (newName.isNotBlank()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                        )
                        .clickable(enabled = newName.isNotBlank()) {
                            onCreate(newName.trim())
                            newName = ""
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text("添加", style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    renaming?.let { tag ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("重命名标签") },
            text = {
                BasicTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(12) },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 15.sp, color = Palette.Ink),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Palette.Background)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (renameText.isNotBlank()) onRename(tag.id, renameText.trim())
                        renaming = null
                    }
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("取消") } },
        )
    }

    deleting?.let { tag ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除标签") },
            text = { Text("删除「${tag.name}」后，使用它的任务会变成无标签，历史专注与完成记录都保留。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(tag.id)
                        deleting = null
                    }
                ) { Text("删除", color = Palette.Overdue) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
        )
    }
}
