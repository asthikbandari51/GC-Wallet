package com.giftvault.app.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.giftvault.app.ui.components.glass.LiquidGlassSurface
import com.giftvault.app.ui.components.glass.LiquidGlassTokens
import com.giftvault.app.ui.components.glass.currentGlassTokens

data class BottomNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

@Composable
fun GiftVaultBottomNavBar(
    navController: NavHostController,
    tokens: LiquidGlassTokens = currentGlassTokens()
) {
    val items = listOf(
        BottomNavItem(Screen.HOME.route, "Home", Icons.Rounded.Home),
        BottomNavItem(Screen.VAULT.route, "Vault", Icons.Rounded.AccountBalanceWallet),
        BottomNavItem(Screen.MANAGE_BANK_CARDS.route, "Cards", Icons.Rounded.CreditCard),
        BottomNavItem(Screen.SETTINGS.route, "Settings", Icons.Rounded.Settings)
    )

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val showBottomBar = items.any { it.route == currentDestination?.route }

    if (showBottomBar) {
        val selectedIndex = items.indexOfFirst { item ->
            currentDestination?.hierarchy?.any { it.route == item.route } == true
        }.coerceAtLeast(0)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp)
        ) {
            LiquidGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
                shape = RoundedCornerShape(30.dp),
                elevation = 10.dp,
                surfaceBrush = Brush.verticalGradient(
                    colors = listOf(
                        if (tokens.isDark) Color(0xF2181E40) else Color(0xFAF8FAFC),
                        if (tokens.isDark) Color(0xF210142D) else Color(0xF2F1F5F9)
                    )
                ),
                borderBrush = tokens.borderGradient,
                borderWidth = 1.1.dp,
                tokens = tokens
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 6.dp, vertical = 5.dp)
                ) {
                    val itemWidth = maxWidth / items.size
                    val pillOffset by animateDpAsState(
                        targetValue = itemWidth * selectedIndex,
                        animationSpec = spring(
                            dampingRatio = 0.78f,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "dock_sliding_pill"
                    )

                    // Fluid iOS / ColorOS Sliding Frosted Active Capsule
                    Box(
                        modifier = Modifier
                            .offset(x = pillOffset)
                            .width(itemWidth)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(24.dp))
                            .background(
                                if (tokens.isDark) Color(0x368B80F9) else Color(0x24584BF6)
                            )
                            .border(
                                width = 1.dp,
                                brush = tokens.activeBorderGradient,
                                shape = RoundedCornerShape(24.dp)
                            )
                    )

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items.forEachIndexed { idx, item ->
                            val isSelected = idx == selectedIndex
                            val scale by animateFloatAsState(
                                targetValue = if (isSelected) 1.07f else 0.96f,
                                animationSpec = LiquidGlassTokens.SpringTactile,
                                label = "nav_item_scale"
                            )
                            val tint by animateColorAsState(
                                targetValue = if (isSelected) tokens.primaryAccent else tokens.textTertiary,
                                animationSpec = tween(200),
                                label = "nav_item_tint"
                            )

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .scale(scale)
                                    .clip(RoundedCornerShape(24.dp))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        if (!isSelected) {
                                            navController.navigate(item.route) {
                                                popUpTo(navController.graph.findStartDestination().id) {
                                                    saveState = true
                                                }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = item.icon,
                                        contentDescription = item.label,
                                        tint = tint,
                                        modifier = Modifier.size(21.dp)
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = item.label,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = tint,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
