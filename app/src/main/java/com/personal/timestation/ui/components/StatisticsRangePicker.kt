package com.personal.timestation.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.personal.timestation.R
import com.personal.timestation.core.stats.StatisticsPreset
import com.personal.timestation.core.stats.StatisticsRange
import com.personal.timestation.ui.taskeditor.DatePanel
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette
import java.time.LocalDate

internal val StatisticsIconTouchSize = 48.dp

/** 两个统计入口共用菜单和日期面板，提交给各自的 ViewModel。 */
@Composable
fun StatisticsRangePicker(
    range: StatisticsRange,
    onRangeChange: (StatisticsRange) -> Unit,
    filled: Boolean = false,
) {
    var showMenu by remember { mutableStateOf(false) }
    var showDates by rememberSaveable { mutableStateOf(false) }

    Box {
        StatisticsIconButton(
            icon = R.drawable.nav_calendar,
            description = "统计范围",
            filled = filled,
            active = showMenu,
            onClick = { showMenu = true },
        )
        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            modifier = Modifier.widthIn(min = 112.dp),
            shape = RoundedCornerShape(10.dp),
            containerColor = Palette.Surface,
            border = BorderStroke(1.dp, Palette.Divider),
        ) {
            StatisticsPreset.entries.forEachIndexed { index, preset ->
                RangeMenuItem(preset.menuLabel, divider = index > 0) {
                    showMenu = false
                    onRangeChange(StatisticsRange.Recent(preset))
                }
            }
            RangeMenuItem("自定义", divider = true) {
                showMenu = false
                showDates = true
            }
        }
    }

    if (showDates) {
        val today = LocalDate.now()
        val initial = range.resolve(today) ?: (today.minusDays(6)..today)
        StatisticsDatesSheet(
            initialStart = initial.start,
            initialEnd = initial.endInclusive,
            onSelect = { start, end ->
                showDates = false
                onRangeChange(StatisticsRange.Custom(start, end))
            },
            onReset = {
                showDates = false
                onRangeChange(StatisticsRange.Default)
            },
            onDismiss = { showDates = false },
        )
    }
}

@Composable
private fun RangeMenuItem(label: String, divider: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (divider) {
            HorizontalDivider(Modifier.align(Alignment.TopCenter).padding(horizontal = 10.dp), color = Palette.Divider)
        }
        Text(
            label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            textAlign = TextAlign.Center,
            color = Palette.Ink,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
internal fun StatisticsIconButton(
    icon: Int,
    description: String,
    filled: Boolean = true,
    active: Boolean = false,
    checked: Boolean? = null,
    onClick: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val highlighted = active || checked == true
    val indication = if (filled) QuickPressIndication else LocalIndication.current
    val action = if (checked == null) {
        Modifier.clickable(interactionSource = null, indication = indication, role = Role.Button, onClick = onClick)
    } else {
        Modifier.toggleable(
            value = checked,
            interactionSource = null,
            indication = indication,
            role = Role.Switch,
            onValueChange = { onClick() },
        )
    }
    Box(
        Modifier.size(StatisticsIconTouchSize).then(action),
        contentAlignment = Alignment.Center,
    ) {
        val hasTile = filled || highlighted
        val tileAlpha = when {
            checked == true -> 0.32f
            active -> 0.18f
            else -> 0.08f
        }
        Box(
            modifier = if (hasTile) {
                Modifier.width(if (filled) 38.dp else 32.dp).height(32.dp)
                    .background(
                        primary.copy(alpha = tileAlpha),
                        RoundedCornerShape(Dimens.RadiusChip),
                    )
            } else Modifier,
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon),
                contentDescription = description,
                tint = if (hasTile) primary else Palette.Ink,
                modifier = Modifier.size(if (hasTile) 17.dp else 21.dp),
            )
        }
    }
}

@Composable
internal fun StatisticsDatesSheet(
    initialStart: LocalDate,
    initialEnd: LocalDate,
    onSelect: (LocalDate, LocalDate) -> Unit,
    onDismiss: () -> Unit,
    onReset: (() -> Unit)? = null,
) {
    var draftStart by rememberSaveable { mutableStateOf<Long?>(null) }
    val start = draftStart
    AppSheet(title = null, onDismiss = onDismiss) {
        Spacer(Modifier.height(Dimens.GapSm))
        Text(
            if (start == null) "起始日期" else "结束日期",
            style = MaterialTheme.typography.titleMedium,
            color = Palette.Ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Dimens.GapSm))
        key(start == null) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                DatePanel(
                    initial = if (start == null) initialStart else initialEnd,
                    allowClear = false,
                    onPick = { date ->
                        if (start == null) draftStart = date.toEpochDay()
                        else onSelect(LocalDate.ofEpochDay(start), date)
                    },
                    onClear = {},
                    compactForStatistics = true,
                )
            }
        }
        if (onReset != null) {
            TextButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) {
                Text("恢复默认", color = Color.Black, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
