package com.personal.timestation.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.NavType
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.personal.timestation.data.local.TimerMode
import com.personal.timestation.di.AppContainer
import com.personal.timestation.model.TaskCard
import com.personal.timestation.timer.FocusTaskOption
import com.personal.timestation.timer.FocusTimerState
import com.personal.timestation.ui.calendar.CalendarRoute
import com.personal.timestation.ui.components.MainTabPage
import com.personal.timestation.ui.focus.FocusRoute
import com.personal.timestation.ui.home.HomeRoute
import com.personal.timestation.ui.navigation.NavTab
import com.personal.timestation.ui.review.ReviewRoute
import com.personal.timestation.ui.stats.DetailRoute
import com.personal.timestation.ui.stats.RecordsRoute
import com.personal.timestation.ui.stats.RecordsViewModel
import com.personal.timestation.ui.settings.SettingsScreen
import com.personal.timestation.ui.theme.Palette
import com.personal.timestation.ui.theme.ThemePreset
import kotlinx.coroutines.launch

const val SETTINGS_ROUTE = "settings"
const val RECORDS_ROUTE = "records"
const val TASK_DETAIL_ROUTE = "task/{taskId}"
const val TAG_DETAIL_ROUTE = "tag/{tagId}"

@Composable
fun AppRoot(
    container: AppContainer,
    preset: ThemePreset,
    openEpochDay: Long? = null,
    openOccurrenceId: String? = null,
    openTab: String? = null,
    onOpenHandled: () -> Unit = {},
    onSelectTheme: (ThemePreset) -> Unit,
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val recordsFactory = remember(container) {
        RecordsViewModel.Factory(container.focusRepository, container.statsRepository, container.settingsRepository)
    }

    var selectedTab by rememberSaveable { mutableStateOf(NavTab.HOME) }
    val currentEntry by navController.currentBackStackEntryAsState()

    fun selectTab(tab: NavTab) {
        if (navController.currentDestination?.route != NavTab.HOME.route) {
            navController.popBackStack(NavTab.HOME.route, inclusive = false)
        }
        selectedTab = tab
    }

    LaunchedEffect(openTab, openEpochDay) {
        if (openTab != null) {
            NavTab.entries.firstOrNull { it.route == openTab }?.let { selectTab(it) }
            onOpenHandled()
        } else if (openEpochDay != null) {
            selectTab(NavTab.HOME)
        }
    }

    /** 任务卡片的计时入口：按任务上保存的计时配置直接开始，并切到专注页。
     *  只允许启动安排在今天的任务，避免通过其他入口绕过日期限制（第二次改进 P1）。 */
    val startFocusFromTask: (TaskCard) -> Unit = { card ->
        scope.launch {
            val controller = container.timerController
            if (card.scheduledEpochDay != null && card.scheduledEpochDay != java.time.LocalDate.now().toEpochDay()) {
                // 非今日任务不启动计时，仅切换到专注页。
            } else if (!controller.state.value.isInProgress) {
                val attached = controller.attachTask(
                    FocusTaskOption(
                        taskId = card.taskId,
                        title = card.title,
                        colorArgb = card.colorArgb,
                        tagId = card.tagId,
                        timerMode = card.timerMode,
                        timerTargetMinutes = card.timerTargetMinutes,
                    )
                )
                if (attached) {
                    if (card.timerMode == TimerMode.STOPWATCH) {
                        controller.setMode(TimerMode.STOPWATCH)
                    } else {
                        controller.setMode(TimerMode.COUNTDOWN)
                        controller.setPomodoroMinutes(card.timerTargetMinutes ?: FocusTimerState.DEFAULT_POMODORO_MINUTES)
                    }
                    controller.start()
                }
            }
            selectTab(NavTab.FOCUS)
        }
    }

    Scaffold(
        containerColor = Palette.Background,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Palette.Background)
        ) {
            NavHost(navController = navController, startDestination = NavTab.HOME.route) {
                composable(
                    NavTab.HOME.route,
                    exitTransition = {
                        when (targetState.destination.route) {
                            SETTINGS_ROUTE, RECORDS_ROUTE -> ExitTransition.None
                            else -> null
                        }
                    },
                    popEnterTransition = {
                        when (initialState.destination.route) {
                            SETTINGS_ROUTE, RECORDS_ROUTE -> EnterTransition.None
                            else -> null
                        }
                    },
                ) {
                    BackHandler(
                        enabled = selectedTab != NavTab.HOME &&
                            currentEntry?.destination?.route == NavTab.HOME.route,
                    ) { selectedTab = NavTab.HOME }
                    MainTabPage(current = selectedTab, onSelect = { selectedTab = it }) {
                        when (selectedTab) {
                            NavTab.HOME -> HomeRoute(
                                repository = container.taskRepository,
                                checkInRepository = container.checkInRepository,
                                listOrderRepository = container.listOrderRepository,
                                sync = { container.syncAll() },
                                onStartFocus = startFocusFromTask,
                                openEpochDay = openEpochDay,
                                openOccurrenceId = openOccurrenceId,
                                onOpenHandled = onOpenHandled,
                                onOpenSettings = { navController.navigate(SETTINGS_ROUTE) { launchSingleTop = true } },
                            )
                            NavTab.VIEW -> CalendarRoute(
                                repository = container.taskRepository,
                                holidayRepository = container.holidayRepository,
                                focusRepository = container.focusRepository,
                                checkInRepository = container.checkInRepository,
                            )
                            NavTab.FOCUS -> FocusRoute(container = container)
                            NavTab.REVIEW -> {
                                val recordsModel: RecordsViewModel = viewModel(factory = recordsFactory)
                                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { recordsModel.prepareForOpen() }
                                ReviewRoute(
                                    focusRepository = container.focusRepository,
                                    statsRepository = container.statsRepository,
                                    settingsRepository = container.settingsRepository,
                                    onOpenRecords = { navController.navigate(RECORDS_ROUTE) { launchSingleTop = true } },
                                )
                            }
                        }
                    }
                }
                composable(
                    RECORDS_ROUTE,
                    enterTransition = {
                        if (initialState.destination.route == NavTab.HOME.route) EnterTransition.None else null
                    },
                    popExitTransition = {
                        if (targetState.destination.route == NavTab.HOME.route) ExitTransition.None else null
                    },
                ) { entry ->
                    val reviewOwner = remember(entry) { navController.getBackStackEntry(NavTab.HOME.route) }
                    RecordsRoute(
                        onBack = { navController.popBackStack() },
                        onOpenTask = { taskId ->
                            navController.navigate("task/$taskId") { launchSingleTop = true }
                        },
                        onOpenTag = { tagId ->
                            navController.navigate("tag/${tagId ?: "none"}") { launchSingleTop = true }
                        },
                        factory = recordsFactory,
                        viewModel = viewModel(viewModelStoreOwner = reviewOwner, factory = recordsFactory),
                    )
                }
                composable(
                    TASK_DETAIL_ROUTE,
                    arguments = listOf(navArgument("taskId") { type = NavType.StringType }),
                ) { entry ->
                    DetailRoute(
                        taskId = entry.arguments?.getString("taskId"),
                        tagId = null,
                        onBack = { navController.popBackStack() },
                        focusRepository = container.focusRepository,
                        statsRepository = container.statsRepository,
                    )
                }
                composable(
                    TAG_DETAIL_ROUTE,
                    arguments = listOf(navArgument("tagId") { type = NavType.StringType }),
                ) { entry ->
                    val tagId = entry.arguments?.getString("tagId")
                    DetailRoute(
                        taskId = null,
                        tagId = tagId?.takeUnless { it == "none" },
                        onBack = { navController.popBackStack() },
                        focusRepository = container.focusRepository,
                        statsRepository = container.statsRepository,
                    )
                }
                composable(
                    SETTINGS_ROUTE,
                    enterTransition = { EnterTransition.None },
                    popExitTransition = { ExitTransition.None },
                ) {
                    SettingsScreen(
                        current = preset,
                        onSelectTheme = onSelectTheme,
                        onBack = { navController.popBackStack() },
                        container = container,
                    )
                }
            }
        }
    }
}
