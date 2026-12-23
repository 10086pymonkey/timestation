package com.personal.timestation.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import com.personal.timestation.ui.navigation.NavTab

/** 一级页签共享一个导航栏。切换页签时保留各自的可保存界面状态。 */
@Composable
internal fun MainTabPage(
    current: NavTab,
    onSelect: (NavTab) -> Unit,
    content: @Composable () -> Unit,
) {
    val stateHolder = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            stateHolder.SaveableStateProvider(current.route, content)
        }
        AppBottomBar(current = current, onSelect = onSelect)
    }
}
