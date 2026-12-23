package com.personal.timestation.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.timestation.R
import com.personal.timestation.model.TaskCard
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette
import com.personal.timestation.ui.theme.taskTint

/**
 * 任务卡片（UI-01）。主行：完成钮、序号、标题、计时入口；
 * 次行：小标签、重复图标、截止倒计时，三者都没有时整行不出现。
 * 计时规则文字与重复规则文字不再显示，计时入口照旧可用。
 * 计时启动按钮只在查看今天且任务未完成时显示；过去/未来日期回收右侧占位（第二次改进 P1）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskCardView(
    card: TaskCard,
    displayIndex: Int?,
    accent: Color,
    onToggleComplete: () -> Unit,
    onOpen: () -> Unit,
    onStartTimer: () -> Unit,
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    numberWidth: Dp = 14.dp,
    /** 从通知点进来时短暂描边，指明是哪一条任务。 */
    highlighted: Boolean = false,
    todayEpochDay: Long = java.time.LocalDate.now().toEpochDay(),
) {
    val background = if (card.completed) Palette.Background else taskTint(accent)
    val titleColor = if (card.completed) Palette.Completed else Palette.Ink
    val shape = RoundedCornerShape(Dimens.RadiusCard)
    val daysToDue = card.daysToDue(todayEpochDay)?.takeIf { it >= 0 }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (elevated) {
                    Modifier.shadow(elevation = 12.dp, shape = shape)
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(background)
            .then(
                if (highlighted) {
                    Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompletionCircle(
            completed = card.completed,
            onClick = onToggleComplete,
        )
        Spacer(Modifier.width(8.dp))
        if (displayIndex != null) {
            Text(
                text = displayIndex.toString(),
                fontSize = 12.sp,
                color = Palette.Sub,
                modifier = Modifier.width(numberWidth),
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.width(6.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = card.title,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                color = titleColor,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!card.description.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = card.description,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = if (card.completed) Palette.Completed else Palette.Sub,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val showMeta = !card.completed &&
                (card.tagName != null || card.hasReminder || daysToDue != null || card.hasRepeat)
            if (showMeta) {
                Spacer(Modifier.height(5.dp))
                // 标记顺序固定：标签 → 提醒 → 剩余天数 → 重复。
                // 用 FlowRow 让整枚标记一起换行（闹钟与时间不会被拆开），缺项不留空位与孤立分隔线。
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (card.tagName != null) {
                        TagChip(card.tagName, accent)
                    }
                    if (card.hasReminder) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_clock_small),
                                contentDescription = null,
                                tint = Palette.Sub,
                                modifier = Modifier.size(12.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = card.reminderText,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                color = Palette.Sub,
                            )
                        }
                    }
                    if (daysToDue != null) {
                        Text(
                            text = "剩${daysToDue}天",
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = Palette.Sub,
                        )
                    }
                    if (card.hasRepeat) {
                        Icon(
                            painter = painterResource(R.drawable.ic_repeat),
                            contentDescription = null,
                            tint = Palette.Sub,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }

        // 仅今日未完成计时任务显示启动按钮；查看过去或未来日期时隐藏并回收占位。
        val showStart = card.hasTimer && !card.completed && card.scheduledEpochDay == todayEpochDay
        if (showStart) {
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onStartTimer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_play),
                    contentDescription = "开始专注",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun CompletionCircle(completed: Boolean, onClick: () -> Unit) {
    if (completed) {
        Box(
            modifier = Modifier
                .size(21.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = "取消完成",
                tint = Color.White,
                modifier = Modifier.size(13.dp),
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(21.dp)
                .clip(CircleShape)
                .border(1.6.dp, Palette.Sub.copy(alpha = 0.55f), CircleShape)
                .clickable(onClick = onClick)
        )
    }
}

/** 重复标志文案：只表达规则类型，具体生成由 M3 的重复引擎负责。 */
internal fun repeatLabel(type: String?): String = when (type) {
    "DAILY" -> "每天"
    "WEEKLY_DAYS" -> "每周"
    "MONTHLY_DAYS" -> "每月"
    "INTERVAL_DAYS" -> "间隔重复"
    "DAILY_SKIP_HOLIDAYS" -> "跳过节假日"
    else -> "重复"
}
