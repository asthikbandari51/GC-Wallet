package com.giftvault.app.ui.navigation

import android.net.Uri
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.giftvault.app.ui.activity.ActivityScreen
import com.giftvault.app.ui.addcard.AddCardStepperScreen
import com.giftvault.app.ui.ar.ArCardXRayScreen
import com.giftvault.app.ui.backup.BackupScreen
import com.giftvault.app.ui.bankcards.ManageBankCardsScreen
import com.giftvault.app.ui.carddetails.CardDetailsScreen
import com.giftvault.app.ui.claims.TruzteeClaimsScreen
import com.giftvault.app.ui.home.HomeScreen
import com.giftvault.app.ui.receipts.ReceiptsScreen
import com.giftvault.app.ui.reminders.RemindersScreen
import com.giftvault.app.ui.rupay.RuPayRedeemScreen
import com.giftvault.app.ui.rupay.TripMaximizerScreen
import com.giftvault.app.ui.settings.SettingsScreen
import com.giftvault.app.ui.transfer.AirGapTransferScreen
import com.giftvault.app.ui.vault.VaultScreen

enum class Screen(val route: String) {
    HOME("home"),
    VAULT("vault"),
    ADD_CARD("add_card?cardId={cardId}"),
    CARD_DETAILS("card_details/{cardId}"),
    MANAGE_BANK_CARDS("manage_bank_cards"),
    RUPAY_REDEEM("rupay_redeem"),
    TRUZTEE_CLAIMS("truztee_claims"),
    REMINDERS("reminders"),
    RECEIPTS("receipts"),
    ACTIVITY("activity"),
    BACKUP("backup?stegoUri={stegoUri}"),
    AR_XRAY("ar_xray"),
    AIR_GAP_TRANSFER("air_gap_transfer?tab={tab}"),
    TRIP_MAXIMIZER("trip_maximizer"),
    SETTINGS("settings");

    companion object {
        fun cardDetailsRoute(cardId: String): String = "card_details/$cardId"
        fun addCardRoute(cardId: String? = null): String =
            if (cardId != null) "add_card?cardId=$cardId" else "add_card"
        fun backupRoute(stegoUri: String? = null): String =
            if (stegoUri != null) "backup?stegoUri=${Uri.encode(stegoUri)}" else "backup"
        fun airGapRoute(tab: Int = 0): String = "air_gap_transfer?tab=$tab"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GiftVaultNavGraph(navController: NavHostController, modifier: Modifier = Modifier) {
    NavHost(
        navController = navController,
        startDestination = Screen.HOME.route,
        modifier = modifier,
        enterTransition = { androidx.compose.animation.EnterTransition.None },
        exitTransition = { androidx.compose.animation.ExitTransition.None },
        popEnterTransition = { androidx.compose.animation.EnterTransition.None },
        popExitTransition = { androidx.compose.animation.ExitTransition.None }
    ) {
        composable(Screen.HOME.route) {
            HomeScreen(
                onNavigateToAddCard = {
                    navController.navigate(Screen.addCardRoute())
                },
                onNavigateToCardDetails = { cardId ->
                    navController.navigate(Screen.cardDetailsRoute(cardId))
                },
                onNavigateToVault = {
                    navController.navigate(Screen.VAULT.route) {
                        popUpTo(Screen.HOME.route) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                onNavigateToManageCards = {
                    navController.navigate(Screen.MANAGE_BANK_CARDS.route)
                },
                onNavigateToRuPayRedeem = {
                    navController.navigate(Screen.RUPAY_REDEEM.route)
                },
                onNavigateToTripMaximizer = {
                    navController.navigate(Screen.TRIP_MAXIMIZER.route)
                },
                onNavigateToAirGap = {
                    navController.navigate(Screen.airGapRoute(0))
                }
            )
        }
        composable(Screen.VAULT.route) {
            VaultScreen(
                onNavigateToCardDetails = { cardId ->
                    navController.navigate(Screen.cardDetailsRoute(cardId))
                },
                onNavigateToAddCard = {
                    navController.navigate(Screen.addCardRoute())
                },
                onNavigateToAirGap = { tab ->
                    navController.navigate(Screen.airGapRoute(tab))
                }
            )
        }
        composable(
            route = Screen.ADD_CARD.route,
            arguments = listOf(
                navArgument("cardId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) {
            AddCardStepperScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable(
            route = Screen.CARD_DETAILS.route,
            arguments = listOf(navArgument("cardId") { type = NavType.StringType })
        ) {
            CardDetailsScreen(
                onNavigateBack = { navController.popBackStack() },
                onNavigateToEditCard = { cardId ->
                    navController.navigate(Screen.addCardRoute(cardId))
                }
            )
        }
        composable(Screen.MANAGE_BANK_CARDS.route) {
            ManageBankCardsScreen(
                onNavigateBack = { navController.popBackStack() },
                onNavigateToArXRay = { navController.navigate(Screen.AR_XRAY.route) }
            )
        }
        composable(Screen.RUPAY_REDEEM.route) {
            RuPayRedeemScreen(
                onNavigateBack = { navController.popBackStack() },
                onOpenAddCard = { cardId -> navController.navigate(Screen.addCardRoute(cardId)) }
            )
        }
        composable(Screen.TRUZTEE_CLAIMS.route) {
            TruzteeClaimsScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable(Screen.REMINDERS.route) {
            RemindersScreen(
                onNavigateToCardDetails = { cardId ->
                    navController.navigate(Screen.cardDetailsRoute(cardId))
                },
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable(Screen.RECEIPTS.route) {
            ReceiptsScreen(
                onNavigateToCardDetails = { cardId ->
                    navController.navigate(Screen.cardDetailsRoute(cardId))
                },
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable(Screen.ACTIVITY.route) {
            ActivityScreen(
                onNavigateToCardDetails = { cardId ->
                    navController.navigate(Screen.cardDetailsRoute(cardId))
                },
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable(
            route = Screen.BACKUP.route,
            arguments = listOf(
                navArgument("stegoUri") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val stegoUriStr = backStackEntry.arguments?.getString("stegoUri")
            BackupScreen(
                onNavigateBack = { navController.popBackStack() },
                onNavigateToAirGap = { tab -> navController.navigate(Screen.airGapRoute(tab)) },
                initialStegoUri = stegoUriStr?.let { Uri.parse(it) }
            )
        }
        composable(Screen.AR_XRAY.route) {
            ArCardXRayScreen(
                onNavigateBack = { navController.popBackStack() },
                onNavigateToManageCards = {
                    navController.popBackStack()
                    navController.navigate(Screen.MANAGE_BANK_CARDS.route)
                }
            )
        }
        composable(
            route = Screen.AIR_GAP_TRANSFER.route,
            arguments = listOf(
                navArgument("tab") {
                    type = NavType.IntType
                    defaultValue = 0
                }
            )
        ) { backStackEntry ->
            val tabIdx = backStackEntry.arguments?.getInt("tab") ?: 0
            AirGapTransferScreen(
                onNavigateBack = { navController.popBackStack() },
                initialTabIndex = tabIdx
            )
        }
        composable(Screen.TRIP_MAXIMIZER.route) {
            TripMaximizerScreen(
                onNavigateBack = { navController.popBackStack() },
                onNavigateToCardDetails = { cardId ->
                    navController.navigate(Screen.cardDetailsRoute(cardId))
                }
            )
        }
        composable(Screen.SETTINGS.route) {
            SettingsScreen(
                onNavigateToBackup = { navController.navigate(Screen.backupRoute()) },
                onNavigateToReminders = { navController.navigate(Screen.REMINDERS.route) },
                onNavigateToManageCards = { navController.navigate(Screen.MANAGE_BANK_CARDS.route) },
                onNavigateToRuPayRedeem = { navController.navigate(Screen.RUPAY_REDEEM.route) },
                onNavigateToClaims = { navController.navigate(Screen.TRUZTEE_CLAIMS.route) },
                onNavigateToArXRay = { navController.navigate(Screen.AR_XRAY.route) },
                onNavigateToAirGap = { navController.navigate(Screen.airGapRoute(0)) },
                onNavigateToTripMaximizer = { navController.navigate(Screen.TRIP_MAXIMIZER.route) },
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
