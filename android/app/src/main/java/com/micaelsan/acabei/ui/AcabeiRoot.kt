package com.micaelsan.acabei.ui

import android.widget.Toast
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.micaelsan.acabei.data.AcabeiRepository
import com.micaelsan.acabei.service.AcabeiService
import com.micaelsan.acabei.ui.components.BrandMark
import com.micaelsan.acabei.ui.detail.EventDetailScreen
import com.micaelsan.acabei.ui.home.HomeScreen
import com.micaelsan.acabei.ui.onboarding.OnboardingScreen
import com.micaelsan.acabei.ui.scan.ScannerScreen
import com.micaelsan.acabei.ui.chat.ConversationScreen
import com.micaelsan.acabei.ui.settings.SettingsScreen
import com.micaelsan.acabei.ui.theme.AcabeiTheme
import kotlinx.coroutines.flow.Flow

@Composable
fun AcabeiRoot(
    repository: AcabeiRepository,
    deepLinks: Flow<AcabeiDeepLink>,
) {
    val settings by repository.settings.collectAsStateWithLifecycle(initialValue = null)

    AcabeiTheme(dynamicColor = settings?.dynamicColor == true) {
        if (settings == null) {
            LoadingScreen()
            return@AcabeiTheme
        }

        val context = LocalContext.current
        val navController = rememberNavController()
        val startDestination = remember {
            if (settings?.isConfigured == true) Routes.HOME else Routes.ONBOARDING
        }

        fun goHomeAfterPairing() {
            val popped = navController.popBackStack(Routes.HOME, false)
            if (!popped) {
                navController.navigate(Routes.HOME) {
                    popUpTo(navController.graph.startDestinationId) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }

        // atualização independe de pareamento: confere ao abrir o app,
        // mesmo na tela de onboarding e com o hub desligado
        LaunchedEffect(Unit) {
            runCatching { repository.checkForUpdate() }
        }

        LaunchedEffect(settings?.isConfigured) {
            if (settings?.isConfigured == true) {
                AcabeiService.start(context)
                repository.ensureConnected()
                runCatching { repository.refresh() }
            }
        }

        LaunchedEffect(settings?.isConfigured) {
            val configured = settings?.isConfigured == true
            if (configured && navController.currentDestination?.route == Routes.ONBOARDING) {
                navController.navigate(Routes.HOME) {
                    popUpTo(Routes.ONBOARDING) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }

        LaunchedEffect(Unit) {
            deepLinks.collect { link ->
                when (link) {
                    is AcabeiDeepLink.Event -> {
                        navController.navigate(Routes.event(link.id)) {
                            launchSingleTop = true
                        }
                    }
                    is AcabeiDeepLink.Paired -> {
                        Toast.makeText(context, "Pareado com ${link.host}", Toast.LENGTH_SHORT).show()
                        if (navController.currentDestination?.route == Routes.ONBOARDING) {
                            navController.navigate(Routes.HOME) {
                                popUpTo(Routes.ONBOARDING) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }
                    is AcabeiDeepLink.Chat -> {
                        if (navController.currentDestination?.route != Routes.CHAT) {
                            navController.navigate(Routes.CHAT) { launchSingleTop = true }
                        }
                    }
                }
            }
        }

        NavHost(
            navController = navController,
            startDestination = startDestination,
            enterTransition = {
                fadeIn(tween(220)) + slideInHorizontally(tween(280)) { it / 12 }
            },
            exitTransition = { fadeOut(tween(160)) },
            popEnterTransition = { fadeIn(tween(200)) },
            popExitTransition = {
                fadeOut(tween(160)) + slideOutHorizontally(tween(240)) { it / 12 }
            },
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    repository = repository,
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenEvent = { id -> navController.navigate(Routes.event(id)) },
                    onOpenChat = { navController.navigate(Routes.CHAT) },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    repository = repository,
                    onScan = { navController.navigate(Routes.SCAN) },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(Routes.ONBOARDING) {
                OnboardingScreen(
                    repository = repository,
                    onScan = { navController.navigate(Routes.SCAN) },
                )
            }
            composable(Routes.SCAN) {
                ScannerScreen(
                    repository = repository,
                    onClose = { navController.popBackStack() },
                    onPaired = { goHomeAfterPairing() },
                )
            }
            composable(Routes.CHAT) {
                ConversationScreen(
                    repository = repository,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = Routes.EVENT,
                arguments = listOf(navArgument("eventId") { type = NavType.StringType }),
            ) { entry ->
                EventDetailScreen(
                    repository = repository,
                    eventId = entry.arguments?.getString("eventId").orEmpty(),
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

@Composable
private fun LoadingScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(24.dp),
        ) {
            BrandMark(size = 76.dp)
            Text(
                text = "Acabei",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}
