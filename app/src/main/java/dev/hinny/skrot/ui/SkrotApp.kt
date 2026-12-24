package dev.hinny.skrot.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.createSavedStateHandle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.hinny.skrot.AppContainer
import dev.hinny.skrot.R
import dev.hinny.skrot.data.prefs.Settings
import dev.hinny.skrot.domain.CoachTrigger
import dev.hinny.skrot.ui.body.BodyScreen
import dev.hinny.skrot.ui.common.LocalEquipmentDisplay
import dev.hinny.skrot.ui.common.LocalExerciseNameLanguage
import dev.hinny.skrot.ui.common.LocalMuscleDisplay
import dev.hinny.skrot.ui.exercises.ExerciseDetailScreen
import dev.hinny.skrot.ui.exercises.ExercisesScreen
import dev.hinny.skrot.ui.gyms.GymsScreen
import dev.hinny.skrot.ui.history.HistorySessionScreen
import dev.hinny.skrot.ui.history.SessionHistoryScreen
import dev.hinny.skrot.ui.home.HomeScreen
import dev.hinny.skrot.ui.home.HomeSettingsScreen
import dev.hinny.skrot.ui.importexport.BackupScreen
import dev.hinny.skrot.ui.library.LibraryScreen
import dev.hinny.skrot.ui.logging.SessionSummaryScreen
import dev.hinny.skrot.ui.logging.WorkoutScreen
import dev.hinny.skrot.ui.more.AboutScreen
import dev.hinny.skrot.ui.more.GuideScreen
import dev.hinny.skrot.ui.more.MoreScreen
import dev.hinny.skrot.ui.more.ProfileScreen
import dev.hinny.skrot.ui.routines.DayEditorScreen
import dev.hinny.skrot.ui.routines.ProgramEditorScreen
import dev.hinny.skrot.ui.routines.ProgramsScreen
import dev.hinny.skrot.ui.session.SessionScreen
import dev.hinny.skrot.ui.settings.SettingsScreen
import dev.hinny.skrot.ui.stats.StatsScreen

/** Creates a ViewModel wired to the app container, with a SavedStateHandle. */
@Composable
inline fun <reified VM : ViewModel> containerViewModel(
    container: AppContainer,
    key: String? = null,
    crossinline create: (AppContainer, SavedStateHandle) -> VM,
): VM = viewModel(
    key = key,
    factory = viewModelFactory {
        initializer { create(container, createSavedStateHandle()) }
    },
)

object Routes {
    const val HOME = "home"
    const val SESSION = "session"
    const val LIBRARY = "library"
    const val PROGRAMS = "programs"
    const val EXERCISES = "exercises"
    const val STATS = "stats"
    const val MORE = "more"
    const val GYMS = "gyms"
    const val BODY = "body"
    const val SETTINGS = "settings"
    const val HOME_SETTINGS = "home_settings"
    const val BACKUP = "backup"
    const val ABOUT = "about"
    const val PROFILE = "profile"
    const val GUIDE = "guide"
    const val HISTORY = "history"
    fun program(id: Long) = "program/$id"
    fun day(id: Long) = "day/$id"
    fun workout(id: Long) = "workout/$id"
    /** [coach]: what the coach says about the session, shown on the summary. */
    fun summary(id: Long, coach: List<CoachTrigger> = emptyList()) =
        if (coach.isEmpty()) "summary/$id" else "summary/$id?coach=${coach.joinToString(",")}"
    fun exercise(id: Long) = "exercise/$id"
    fun historySession(id: Long) = "history/$id"

    /** Maps any route to the bottom-bar tab it belongs under (for highlighting). */
    fun tabFor(route: String?): String? = when {
        route == null -> null
        route == HOME -> HOME
        route == SESSION || route.startsWith("workout/") || route.startsWith("summary/") -> SESSION
        route == LIBRARY || route == PROGRAMS || route == EXERCISES || route == GYMS ||
            route == HISTORY || route == BODY ||
            route.startsWith("program/") || route.startsWith("day/") ||
            route.startsWith("exercise/") || route.startsWith("history/") -> LIBRARY

        route == STATS -> STATS
        else -> MORE
    }
}

private data class Tab(val route: String, val labelRes: Int, val icon: ImageVector)

@Composable
fun SkrotApp(container: AppContainer, settings: Settings) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val openSession by container.db.sessionDao().observeOpenSession()
        .collectAsStateWithLifecycle(initialValue = null)

    val tabs = listOf(
        Tab(Routes.HOME, R.string.tab_home, Icons.Filled.Home),
        Tab(Routes.SESSION, R.string.tab_session, Icons.Filled.PlayArrow),
        Tab(Routes.LIBRARY, R.string.tab_library, Icons.Filled.MenuBook),
        Tab(Routes.STATS, R.string.tab_stats, Icons.Filled.BarChart),
        Tab(Routes.MORE, R.string.tab_more, Icons.Filled.MoreHoriz),
    )
    val selectedTab = Routes.tabFor(currentRoute)
    val hideBars = currentRoute?.startsWith("workout/") == true ||
        currentRoute?.startsWith("summary/") == true

    CompositionLocalProvider(
        LocalExerciseNameLanguage provides settings.exerciseNameLanguage,
        LocalMuscleDisplay provides settings.muscleDisplay,
        LocalEquipmentDisplay provides settings.equipmentDisplay,
    ) {
    Scaffold(
        bottomBar = {
            // targetSdk 35 means the window is edge-to-edge and the IME no longer
            // resizes it, so the bars have to step over the keyboard themselves.
            Column(Modifier.imePadding()) {
                // When the nav bar is hidden (during a workout) the timer bar is the
                // bottom-most element and must clear the system navigation bar itself.
                RestTimerBar(
                    container = container,
                    settings = settings,
                    applyNavInsets = hideBars,
                    onOpenWorkout = { id ->
                        if (currentRoute != "workout/$id") {
                            navController.navigate(Routes.workout(id)) { launchSingleTop = true }
                        }
                    },
                )
                if (!hideBars) {
                    NavigationBar {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = selectedTab == tab.route,
                                onClick = {
                                    // Always land on the tab's first page (never a sub-page).
                                    navController.navigate(tab.route) {
                                        popUpTo(Routes.HOME)
                                        launchSingleTop = true
                                    }
                                },
                                icon = {
                                    if (tab.route == Routes.SESSION && openSession != null) {
                                        BadgedBox(badge = { Badge() }) { Icon(tab.icon, null) }
                                    } else {
                                        Icon(tab.icon, null)
                                    }
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(padding),
        ) {
            composable(Routes.HOME) { HomeScreen(container, settings, navController) }
            composable(Routes.SESSION) { SessionScreen(container, settings, navController) }
            composable(Routes.LIBRARY) { LibraryScreen(navController) }
            composable(Routes.PROGRAMS) { ProgramsScreen(container, settings, navController) }
            composable(
                "program/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { ProgramEditorScreen(container, settings, navController, it.arguments!!.getLong("id")) }
            composable(
                "day/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { DayEditorScreen(container, settings, navController, it.arguments!!.getLong("id")) }
            composable(
                "workout/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { WorkoutScreen(container, settings, navController, it.arguments!!.getLong("id")) }
            composable(
                "summary/{id}?coach={coach}",
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType },
                    navArgument("coach") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) {
                val coach = it.arguments?.getString("coach").orEmpty()
                    .split(",")
                    .mapNotNull { name -> CoachTrigger.entries.find { t -> t.name == name } }
                SessionSummaryScreen(
                    container, settings, navController, it.arguments!!.getLong("id"), coach,
                )
            }
            composable(Routes.EXERCISES) { ExercisesScreen(container, navController) }
            composable(Routes.HISTORY) { SessionHistoryScreen(container, navController) }
            composable(
                "history/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { HistorySessionScreen(container, settings, navController, it.arguments!!.getLong("id")) }
            composable(
                "exercise/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { ExerciseDetailScreen(container, settings, navController, it.arguments!!.getLong("id")) }
            composable(Routes.STATS) { StatsScreen(container, settings, navController) }
            composable(Routes.MORE) { MoreScreen(navController) }
            composable(Routes.GYMS) { GymsScreen(container, settings) }
            composable(Routes.BODY) { BodyScreen(container, settings) }
            composable(Routes.PROFILE) { ProfileScreen(container, settings) }
            composable(Routes.GUIDE) { GuideScreen() }
            composable(Routes.SETTINGS) { SettingsScreen(container, settings, navController) }
            composable(Routes.HOME_SETTINGS) {
                HomeSettingsScreen(container, settings) { navController.navigate(Routes.SETTINGS) }
            }
            composable(Routes.BACKUP) { BackupScreen(container) }
            composable(Routes.ABOUT) { AboutScreen() }
        }
    }
    }
}

@Composable
private fun RestTimerBar(
    container: AppContainer,
    settings: Settings,
    applyNavInsets: Boolean,
    onOpenWorkout: (Long) -> Unit,
) {
    val timerState by container.restTimer.state.collectAsStateWithLifecycle()
    val state = timerState ?: return
    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (applyNavInsets) {
                        // Excluding the IME keeps this from stacking on top of the
                        // imePadding the bottom bar already applies.
                        Modifier.windowInsetsPadding(
                            WindowInsets.navigationBars
                                .only(WindowInsetsSides.Bottom)
                                .exclude(WindowInsets.ime)
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The clock is the way back into the workout it belongs to: seeing a
            // countdown and having no way to reach the set it is counting for
            // meant hunting through the tabs.
            Text(
                text = "%d:%02d · %s".format(
                    state.remainingSec / 60,
                    state.remainingSec % 60,
                    state.exerciseName,
                ),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .then(
                        state.sessionId
                            ?.let { id -> Modifier.clickable { onOpenWorkout(id) } }
                            ?: Modifier
                    )
                    .padding(vertical = 8.dp),
            )
            TextButton(
                onClick = { container.restTimer.adjust(-settings.timerAdjustStepSec) },
                contentPadding = TIMER_BUTTON_PADDING,
            ) { Text("-${settings.timerAdjustStepSec}s") }
            TextButton(
                onClick = { container.restTimer.adjust(settings.timerAdjustStepSec) },
                contentPadding = TIMER_BUTTON_PADDING,
            ) { Text("+${settings.timerAdjustStepSec}s") }
            IconButton(onClick = { container.restTimer.togglePause() }) {
                Icon(
                    if (state.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    contentDescription = stringResource(
                        if (state.paused) R.string.resume_timer else R.string.pause_timer
                    ),
                )
            }
            IconButton(onClick = { container.restTimer.skip() }) {
                Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.skip))
            }
        }
    }
}

/** Four controls have to share the bar with the clock, so they lose their slack. */
private val TIMER_BUTTON_PADDING = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
