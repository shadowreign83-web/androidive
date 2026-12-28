package com.androidive.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.androidive.R
import com.androidive.feature.diagnostics.DiagnosticsScreen
import com.androidive.feature.history.HistoryScreen
import com.androidive.feature.home.HomeScreen
import com.androidive.feature.home.LiveSessionScreen
import com.androidive.feature.settings.SettingsScreen
import dagger.hilt.android.AndroidEntryPoint

object Routes {
    const val HOME = "home"
    const val LIVE = "live"
    const val HISTORY = "history"
    const val DIAGNOSTICS = "diagnostics"
    const val SETTINGS = "settings"
}

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AndroidiveTheme {
                val navController = rememberNavController()
                val backStack by navController.currentBackStackEntryAsState()
                val currentRoute = backStack?.destination?.route ?: Routes.HOME

                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = currentRoute == Routes.HOME,
                                onClick = { navController.navigate(Routes.HOME) { launchSingleTop = true } },
                                icon = { Icon(Icons.Outlined.Home, contentDescription = null) },
                                label = { Text(stringResource(R.string.app_name)) }
                            )
                            NavigationBarItem(
                                selected = currentRoute == Routes.LIVE,
                                onClick = { navController.navigate(Routes.LIVE) { launchSingleTop = true } },
                                icon = { Icon(Icons.Outlined.Videocam, contentDescription = null) },
                                label = { Text(stringResource(R.string.live)) }
                            )
                            NavigationBarItem(
                                selected = currentRoute == Routes.HISTORY,
                                onClick = { navController.navigate(Routes.HISTORY) { launchSingleTop = true } },
                                icon = { Icon(Icons.Outlined.History, contentDescription = null) },
                                label = { Text(stringResource(R.string.history)) }
                            )
                            NavigationBarItem(
                                selected = currentRoute == Routes.DIAGNOSTICS,
                                onClick = { navController.navigate(Routes.DIAGNOSTICS) { launchSingleTop = true } },
                                icon = { Icon(Icons.Outlined.Speed, contentDescription = null) },
                                label = { Text(stringResource(R.string.diagnostics)) }
                            )
                            NavigationBarItem(
                                selected = currentRoute == Routes.SETTINGS,
                                onClick = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                                icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                                label = { Text(stringResource(R.string.settings)) }
                            )
                        }
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = Routes.HOME,
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable(Routes.HOME) {
                            HomeScreen(
                                onStartLive = { navController.navigate(Routes.LIVE) },
                                onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                            )
                        }
                        composable(Routes.LIVE) {
                            LiveSessionScreen(onBack = { navController.popBackStack() })
                        }
                        composable(Routes.HISTORY) {
                            HistoryScreen()
                        }
                        composable(Routes.DIAGNOSTICS) {
                            DiagnosticsScreen()
                        }
                        composable(Routes.SETTINGS) {
                            SettingsScreen()
                        }
                    }
                }
            }
        }
    }
}
