package com.personal.timestation.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette

/** 白色圆角内容区，全应用统一容器。 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    containerColor: Color = Palette.Surface,
    contentPadding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(Dimens.CardPadding),
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Dimens.RadiusCard))
            .background(containerColor)
            .padding(contentPadding),
        content = content,
    )
}

/** 页面标题行：大标题 + 可选副标题 + 可选右侧图标。 */
@Composable
fun PageHeader(
    title: String,
    subtitle: String? = null,
    actionIcon: Painter? = null,
    actionDescription: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = Palette.Ink,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(Dimens.GapXs))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Sub)
            }
        }
        if (actionIcon != null && onAction != null) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onAction),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = actionIcon,
                    contentDescription = actionDescription,
                    tint = Palette.Ink,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/** 模块标题：左侧标题，右侧辅助信息（如"1 / 4 已完成"）。 */
@Composable
fun SectionHeader(
    title: String,
    trailing: String? = null,
    trailingColor: Color = MaterialTheme.colorScheme.primary,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = Palette.Ink,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelMedium, color = trailingColor)
        }
    }
}

/** 两段式切换（番茄计时/正计时、事件月览/一周纵览）。compact 用于月览页的缩小版（第二次改进 P8）。 */
@Composable
fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    containerColor: Color = Palette.Surface,
) {
    Row(
        modifier = modifier
            .then(if (compact) Modifier.fillMaxWidth(0.62f) else Modifier.fillMaxWidth())
            .clip(RoundedCornerShape(Dimens.RadiusButton))
            .background(containerColor)
            .padding(if (compact) 3.dp else 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(if (compact) 30.dp else 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                    )
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = if (selected) Color.White else Palette.Sub,
                )
            }
        }
    }
}

/**
 * 尺寸更小的分段控件（第三次改进 P9）：宽度随内容，整体居中，
 * 用于饼图上方的"日 / 周 / 月 / 自定义"，保证"自定义"完整显示不换行。
 * 视觉变小但保留清晰、互不重叠的点击区域。
 */
@Composable
fun CompactSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Dimens.RadiusButton))
            .background(Palette.Surface)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = if (selected) Color.White else Palette.Sub,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** 小圆角标签（学习/科研…）。 */
@Composable
fun TagChip(text: String, color: Color? = null) {
    val tint = color ?: MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(Dimens.RadiusChip))
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 1.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            color = tint.copy(alpha = 0.95f),
            maxLines = 1,
            softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 118.dp),
        )
    }
}

/**
 * 单行数值文本：在给定宽度内按字数与字号自动缩小，避免放大字号后与邻栏相撞。
 * 只用于统计数字这类"必须完整显示"的短文本。
 */
@Composable
fun FitText(
    text: String,
    maxFontSize: androidx.compose.ui.unit.TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    minFontSize: androidx.compose.ui.unit.TextUnit = 10.sp,
    fontWeight: FontWeight = FontWeight.SemiBold,
) {
    BoxWithConstraints(modifier = modifier) {
        val fontScale = LocalDensity.current.fontScale
        val em = text.sumOf { if (it.code > 0x2E80) 1.0 else 0.58 }
            .toFloat()
            .coerceAtLeast(1f)
        val fitted = (maxWidth.value / em / fontScale).coerceAtLeast(minFontSize.value)
        val size = minOf(maxFontSize.value, fitted).sp
        Text(
            text = text,
            fontSize = size,
            fontWeight = fontWeight,
            color = color,
            maxLines = 1,
            softWrap = false,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 空态：图标 + 一句说明，附可选操作文案。不显示假数据。 */
@Composable
fun EmptyState(
    title: String,
    description: String? = null,
    icon: Painter? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Palette.Divider, modifier = Modifier.size(44.dp))
            Spacer(Modifier.height(Dimens.GapMd))
        }
        Text(title, style = MaterialTheme.typography.bodyMedium, color = Palette.Sub)
        if (description != null) {
            Spacer(Modifier.height(Dimens.GapXs))
            Text(description, style = MaterialTheme.typography.bodySmall, color = Palette.Completed)
        }
    }
}

/** 圆形/圆角小按钮（标题栏右侧、专注入口）。 */
@Composable
fun CircleIconButton(
    icon: Painter,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = Palette.Surface,
    tint: Color = Palette.Ink,
    size: Int = 40,
) {
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size((size * 0.55f).dp))
    }
}

/** 图表容器：白卡 + 标题 + 右上控件位 + 内容。 */
@Composable
fun ChartContainer(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    headerTrailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    AppCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = Palette.Ink)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Palette.Sub)
                }
            }
            headerTrailing?.invoke()
        }
        Spacer(Modifier.height(Dimens.GapMd))
        content()
    }
}

/** 设置行：左侧名称（可带说明），右侧值/开关。 */
@Composable
fun SettingsRow(
    title: String,
    description: String? = null,
    valueText: String? = null,
    onClick: (() -> Unit)? = null,
    showDivider: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, color = Palette.Ink)
                if (description != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(description, style = MaterialTheme.typography.labelSmall, color = Palette.Sub)
                }
            }
            if (valueText != null) {
                Text(valueText, style = MaterialTheme.typography.bodySmall, color = Palette.Sub)
            }
            if (trailing != null) {
                Spacer(Modifier.width(Dimens.GapSm))
                trailing()
            }
        }
        if (showDivider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(1.dp)
                    .background(Palette.Divider)
            )
        }
    }
}

@Composable
fun DividerLine(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Palette.Divider))
}

@Composable
fun NavIcon(name: String, tint: Color, selected: Boolean) {
    val res = when (name) {
        "list" -> com.personal.timestation.R.drawable.nav_list
        "view" -> com.personal.timestation.R.drawable.nav_calendar
        "focus" -> com.personal.timestation.R.drawable.nav_clock
        else -> com.personal.timestation.R.drawable.nav_chart
    }
    Icon(
        painter = painterResource(res),
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(if (selected) 23.dp else 22.dp),
    )
}

