package com.example

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.background.GenerationNotifier
import com.example.ui.screen.ChatScreen
import com.example.ui.screen.SettingsScreen
import com.example.ui.screen.SkillsScreen
import com.example.ui.theme.AetherChatTheme
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.ChatViewModel
import com.example.ui.viewmodel.ProvidersViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.ui.viewmodel.SkillsViewModel
import com.example.util.LocaleHelper
import kotlinx.coroutines.flow.MutableStateFlow

object Routes {
    const val CHAT = "chat"
    const val SKILLS = "skills"
    const val SETTINGS = "settings"
}

// Gentle, cushioned curves with zero harsh initial snap so forward and back transitions glide softly
private val SoftGlideEasing = CubicBezierEasing(0.28f, 0.0f, 0.20f, 1.0f)
private val SoftFadeEasing = CubicBezierEasing(0.32f, 0.0f, 0.28f, 1.0f)

class MainActivity : ComponentActivity() {
    private val pendingNotificationConversationId = MutableStateFlow<String?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        LocaleHelper.createOverrideConfiguration(newBase)?.let { overrideConfig ->
            applyOverrideConfiguration(overrideConfig)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureNotificationIntent(intent)
    }

    private fun captureNotificationIntent(intent: Intent?) {
        val convId = intent?.getStringExtra(GenerationNotifier.EXTRA_CONVERSATION_ID)
        if (!convId.isNullOrBlank()) {
            pendingNotificationConversationId.value = convId
            intent.removeExtra(GenerationNotifier.EXTRA_CONVERSATION_ID)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        captureNotificationIntent(intent)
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
                        factory = ChatViewModel.factory(
                            container.chatRepository,
                            container.generationCoordinator
                        )
                    )
                    val notifConvId by pendingNotificationConversationId.collectAsStateWithLifecycle()
                    LaunchedEffect(notifConvId) {
                        val id = notifConvId ?: return@LaunchedEffect
                        chatViewModel.openConversationFromNotification(id)
                        navController.popBackStack(Routes.CHAT, inclusive = false)
                        pendingNotificationConversationId.value = null
                    }
                    val safeBack: () -> Unit = {
                        if (navController.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) {
                            navController.popBackStack()
                        }
                    }

                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = Routes.CHAT,
                            enterTransition = {
                                slideIntoContainer(
                                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                                    animationSpec = tween(500, easing = SoftGlideEasing),
                                    initialOffset = { it / 3 }
                                ) + fadeIn(
                                    initialAlpha = 0f,
                                    animationSpec = tween(440, easing = SoftFadeEasing)
                                ) + scaleIn(
                                    initialScale = 0.96f,
                                    animationSpec = tween(500, easing = SoftGlideEasing)
                                )
                            },
                            exitTransition = {
                                slideOutOfContainer(
                                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                                    animationSpec = tween(500, easing = SoftGlideEasing),
                                    targetOffset = { it / 6 }
                                ) + fadeOut(
                                    targetAlpha = 0.25f,
                                    animationSpec = tween(440, easing = SoftFadeEasing)
                                ) + scaleOut(
                                    targetScale = 0.965f,
                                    animationSpec = tween(500, easing = SoftGlideEasing)
                                )
                            },
                            popEnterTransition = {
                                slideIntoContainer(
                                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                                    animationSpec = tween(520, easing = SoftGlideEasing),
                                    initialOffset = { it / 6 }
                                ) + fadeIn(
                                    initialAlpha = 0.25f,
                                    animationSpec = tween(480, easing = SoftFadeEasing)
                                ) + scaleIn(
                                    initialScale = 0.965f,
                                    animationSpec = tween(520, easing = SoftGlideEasing)
                                )
                            },
                            popExitTransition = {
                                slideOutOfContainer(
                                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                                    animationSpec = tween(520, easing = SoftGlideEasing),
                                    targetOffset = { it / 3 }
                                ) + fadeOut(
                                    targetAlpha = 0f,
                                    animationSpec = tween(460, easing = SoftFadeEasing)
                                ) + scaleOut(
                                    targetScale = 0.955f,
                                    animationSpec = tween(520, easing = SoftGlideEasing)
                                )
                            }
                        ) {
                            composable(Routes.CHAT) {
                                ChatScreen(
                                    viewModel = chatViewModel,
                                    onOpenSkills = {
                                        navController.navigate(Routes.SKILLS) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onOpenSettings = { openAddProvider ->
                                        navController.navigate("${Routes.SETTINGS}?openAddProvider=$openAddProvider") {
                                            launchSingleTop = true
                                        }
                                    }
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
                            composable(
                                route = "${Routes.SETTINGS}?openAddProvider={openAddProvider}",
                                arguments = listOf(
                                    navArgument("openAddProvider") {
                                        type = NavType.BoolType
                                        defaultValue = false
                                    }
                                )
                            ) { backStackEntry ->
                                val openAddProvider = backStackEntry.arguments?.getBoolean("openAddProvider") ?: false
                                val settingsViewModel: SettingsViewModel = viewModel(
                                    factory = SettingsViewModel.factory(
                                        container.chatRepository,
                                        container.appUpdateManager
                                    )
                                )
                                val providersViewModel: ProvidersViewModel = viewModel(
                                    factory = ProvidersViewModel.factory(container.chatRepository)
                                )
                                SettingsScreen(
                                    viewModel = settingsViewModel,
                                    providersViewModel = providersViewModel,
                                    openAddProviderOnLaunch = openAddProvider,
                                    onBack = safeBack
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
