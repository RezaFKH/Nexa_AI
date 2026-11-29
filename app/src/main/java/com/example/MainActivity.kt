package com.example

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.screen.ChatScreen
import com.example.ui.screen.ProvidersScreen
import com.example.ui.screen.SettingsScreen
import com.example.ui.screen.SkillsScreen
import com.example.ui.theme.AetherChatTheme
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.ChatViewModel
import com.example.ui.viewmodel.ProvidersViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.ui.viewmodel.SkillsViewModel
import com.example.util.LocaleHelper

object Routes {
    const val CHAT = "chat"
    const val PROVIDERS = "providers"
    const val SKILLS = "skills"
    const val SETTINGS = "settings"
}

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        LocaleHelper.createOverrideConfiguration(newBase)?.let { overrideConfig ->
            applyOverrideConfiguration(overrideConfig)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialLanguage = LocaleHelper.getEffectiveLanguage(this)
        val isPersian = LocaleHelper.isPersian(initialLanguage, resources.configuration)
        val container = (application as AetherChatApp).container

        setContent {
            val themeMode by container.preferencesStore.themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.DARK)

            val layoutDirection = if (isPersian) LayoutDirection.Rtl else LayoutDirection.Ltr

            SideEffect {
                window.decorView.layoutDirection =
                    if (isPersian) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            }

            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                AetherChatTheme(themeMode = themeMode, isPersian = isPersian) {
                    val navController = rememberNavController()
                    val chatViewModel: ChatViewModel = viewModel(
                        factory = ChatViewModel.factory(container.chatRepository)
                    )

                    NavHost(
                        navController = navController,
                        startDestination = Routes.CHAT,
                        enterTransition = {
                            slideIntoContainer(
                                AnimatedContentTransitionScope.SlideDirection.Start,
                                animationSpec = tween(260)
                            )
                        },
                        exitTransition = {
                            slideOutOfContainer(
                                AnimatedContentTransitionScope.SlideDirection.Start,
                                animationSpec = tween(260)
                            )
                        },
                        popEnterTransition = {
                            slideIntoContainer(
                                AnimatedContentTransitionScope.SlideDirection.End,
                                animationSpec = tween(260)
                            )
                        },
                        popExitTransition = {
                            slideOutOfContainer(
                                AnimatedContentTransitionScope.SlideDirection.End,
                                animationSpec = tween(260)
                            )
                        }
                    ) {
                        composable(Routes.CHAT) {
                            ChatScreen(
                                viewModel = chatViewModel,
                                onOpenProviders = { navController.navigate(Routes.PROVIDERS) },
                                onOpenSkills = { navController.navigate(Routes.SKILLS) },
                                onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                            )
                        }
                        composable(Routes.PROVIDERS) {
                            val providersViewModel: ProvidersViewModel = viewModel(
                                factory = ProvidersViewModel.factory(container.chatRepository)
                            )
                            ProvidersScreen(
                                viewModel = providersViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(Routes.SKILLS) {
                            val skillsViewModel: SkillsViewModel = viewModel(
                                factory = SkillsViewModel.factory(container.chatRepository)
                            )
                            SkillsScreen(
                                viewModel = skillsViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(Routes.SETTINGS) {
                            val settingsViewModel: SettingsViewModel = viewModel(
                                factory = SettingsViewModel.factory(container.chatRepository)
                            )
                            SettingsScreen(
                                viewModel = settingsViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
