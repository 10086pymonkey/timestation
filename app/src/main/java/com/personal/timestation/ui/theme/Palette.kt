package com.personal.timestation.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 视觉参数来自 PRD 4.3 与《主题色设计说明》。
 * 这些只是设计参数，不改变业务规则。
 */
object Palette {
    val Background = Color(0xFFF7F9F8)
    val Surface = Color(0xFFFFFFFF)
    val Ink = Color(0xFF182C2A)
    val Sub = Color(0xFF63736F)
    val Divider = Color(0xFFE8EDEB)

    /** 完成态：首页置灰，月历显示绿色。 */
    val Completed = Color(0xFF8FA09B)
    val CompletedGreen = Color(0xFF2F8F6E)

    /** 逾期红：仅用于表达逾期，不用于普通未完成。 */
    val Overdue = Color(0xFFD94841)

    val Purple = Color(0xFFA78BFA)
    val Sky = Color(0xFF93C5FD)
    val Apricot = Color(0xFFFDBA74)
    val Mint = Color(0xFF86EFAC)
    val Blush = Color(0xFFF9A8D4)
    val Aqua = Color(0xFF5EEAD4)
    val Butter = Color(0xFFFDE68A)

    /** 第二次改进 P6 新增的三种柔和任务色：蓝紫、珊瑚、灰蓝，与原七色视觉校准。 */
    val Periwinkle = Color(0xFF9DA8F5)
    val Coral = Color(0xFFF5A48C)
    val SlateBlue = Color(0xFF93A8BC)

    /** 未手动选色时的自动分配顺序，按相邻差异尽量大排列；保持原七色不变。 */
    val AutoTaskColors = listOf(Purple, Sky, Apricot, Mint, Blush, Aqua, Butter)

    /** 手动选色列表（颜色面板）：原七色 + 三种新色，合计十种一行展示。 */
    val ManualTaskColors = AutoTaskColors + listOf(Periwinkle, Coral, SlateBlue)
}

/**
 * 六种预设主题。primary 用于主按钮、导航与页签选中态、日期选中态、专注进度、统计图与热力色阶。
 * 任务自身颜色与逾期红/完成绿不随主题变化。
 */
enum class ThemePreset(val id: String, val label: String, val primary: Color) {
    JADE("jade", "青绿", Color(0xFF11786C)),
    OCEAN("ocean", "海蓝", Color(0xFF2563EB)),
    INDIGO("indigo", "靛蓝", Color(0xFF4F46E5)),
    VIOLET("violet", "紫罗兰", Color(0xFF7C3AED)),
    AMBER("amber", "暖橙", Color(0xFFC2410C)),
    ROSE("rose", "玫红", Color(0xFFBE185D)),
    ;

    companion object {
        val Default = JADE

        fun fromId(id: String?): ThemePreset =
            entries.firstOrNull { it.id == id } ?: Default
    }
}
