package com.personal.timestation.ui.navigation

/** 一级导航，顺序固定：清单、视图、专注、复盘（PRD 第 3 节，2026-11-04 改名）。 */
enum class NavTab(val route: String, val label: String, val iconKey: String) {
    HOME("home", "清单", "list"),
    VIEW("view", "视图", "view"),
    FOCUS("focus", "专注", "focus"),
    REVIEW("review", "复盘", "review"),
}
