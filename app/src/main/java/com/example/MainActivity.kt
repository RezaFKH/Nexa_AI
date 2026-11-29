package com.example

import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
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

private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
private val EmphasizedEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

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
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val systemDark = isSystemInDarkTheme()
            val useDark = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }

            val layoutDirection = if (isPersian) LayoutDirection.Rtl else LayoutDirection.Ltr

            DisposableEffect(useDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (useDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (useDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
                onDispose {}
            }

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
                    val safeBack: () -> Unit = {
                        if (navController.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) {
                            navController.popBackStack()
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = Routes.CHAT,
                        enterTransition = {
                            slideIntoContainer(
                                AnimatedContentTransitionScope.SlideDirection.Start,
                                animationSpec = tween(420, easing = EmphasizedDecelerate)
                            ) + fadeIn(
                                animationSpec = tween(280, easing = LinearOutSlowInEasing)
                            ) + scaleIn(
                                initialScale = 0.965f,
                                animationSpec = tween(420, easing = EmphasizedDecelerate)
                            )
                        },
                        exitTransition = {
                            slideOutOfContainer(
                                AnimatedContentTransitionScope.SlideDirection.Start,
                                animationSpec = tween(420, easing = EmphasizedDecelerate),
                                targetOffset = { it / 5 }
                            ) + fadeOut(
                                targetAlpha = 0.88f,
                                animationSpec = tween(320, easing = EmphasizedDecelerate)
                            ) + scaleOut(
                                targetScale = 0.965f,
                                animationSpec = tween(420, easing = EmphasizedDecelerate)
                            )
                        },
                        popEnterTransition = {
                            slideIntoContainer(
                                AnimatedContentTransitionScope.SlideDirection.End,
                                animationSpec = tween(420, easing = EmphasizedDecelerate),
                                initialOffset = { it / 5 }
                            ) + fadeIn(
                                initialAlpha = 0.88f,
                                animationSpec = tween(340, easing = EmphasizedDecelerate)
                            ) + scaleIn(
                                initialScale = 0.965f,
                                animationSpec = tween(420, easing = EmphasizedDecelerate)
                            )
                        },
                        popExitTransition = {
                            slideOutOfContainer(
                                AnimatedContentTransitionScope.SlideDirection.End,
                                animationSpec = tween(420, easing = EmphasizedDecelerate)
                            ) + fadeOut(
                                animationSpec = tween(340, delayMillis = 40, easing = EmphasizedDecelerate)
                            ) + scaleOut(
                                targetScale = 0.96f,
                                animationSpec = tween(420, easing = EmphasizedDecelerate)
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
                                onBack = safeBack
                            )
                        }
                        composable(Routes.SKILLS) {
                            val skillsViewModel: SkillsViewModel = viewModel(
                                factory = SkillsViewModel.factory(container.chatRepository)
                            )
                            SkillsScreen(
                                viewModel = skillsViewModel,
                                onBack = safeBack
                            )
                        }
                        composable(Routes.SETTINGS) {
                            val settingsViewModel: SettingsViewModel = viewModel(
                                factory = SettingsViewModel.factory(container.chatRepository)
                            )
                            SettingsScreen(
                                viewModel = settingsViewModel,
                                onBack = safeBack
                            )
                        }
                    }
                }
            }
        }
    }
}
