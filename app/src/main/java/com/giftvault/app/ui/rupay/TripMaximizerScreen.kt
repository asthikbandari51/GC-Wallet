package com.giftvault.app.ui.rupay

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.giftvault.app.core.rupay.RupayBenefitCategory
import com.giftvault.app.core.rupay.TripMaximizationResult
import com.giftvault.app.core.rupay.TripPerkSolver
import com.giftvault.app.ui.components.glass.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TripMaximizerViewModel @Inject constructor(
    private val solver: TripPerkSolver
) : ViewModel() {

    private val _result = MutableStateFlow<TripMaximizationResult?>(null)
    val result = _result.asStateFlow()

    fun runSolver(
        cities: List<String>,
        categories: List<RupayBenefitCategory>,
        includeSpa: Boolean,
        includeGolf: Boolean
    ) {
        viewModelScope.launch {
            _result.value = solver.solveItinerary(
                cities = cities,
                plannedCategories = categories,
                includeAirportSpa = includeSpa,
                includeGolf = includeGolf
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripMaximizerScreen(
    onNavigateBack: () -> Unit,
    onNavigateToCardDetails: (String) -> Unit,
    viewModel: TripMaximizerViewModel = hiltViewModel(),
    tokens: LiquidGlassTokens = currentGlassTokens()
) {
    val result by viewModel.result.collectAsState()

    val presetCities = listOf("Hyderabad", "Bengaluru", "Goa", "Mumbai", "Delhi", "Chennai", "Kochi")
    var selectedCities by remember { mutableStateOf(listOf("Hyderabad", "Bengaluru", "Goa")) }
    var customCityInput by remember { mutableStateOf("") }
    var selectedCategories by remember { mutableStateOf(setOf(RupayBenefitCategory.SHOPPING, RupayBenefitCategory.SPA_SALON)) }
    var includeSpa by remember { mutableStateOf(true) }
    var includeGolf by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.runSolver(selectedCities, selectedCategories.toList(), includeSpa, includeGolf)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text("Trip & Perk Maximizer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = tokens.textPrimary)
                },
                navigationIcon = {
                    LiquidGlassIconButton(
                        onClick = onNavigateBack,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        size = 38.dp,
                        iconSize = 20.dp,
                        tokens = tokens,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item {
                LiquidGlassCard(shape = RoundedCornerShape(22.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Itinerary Route (Airports)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(presetCities) { city ->
                                val active = selectedCities.contains(city)
                                LiquidGlassChip(
                                    selected = active,
                                    onClick = {
                                        selectedCities = if (active) selectedCities - city else selectedCities + city
                                    },
                                    label = city,
                                    tokens = tokens
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = customCityInput,
                                onValueChange = { customCityInput = it },
                                label = { Text("Add Custom City") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            LiquidGlassButton(
                                onClick = {
                                    val c = customCityInput.trim()
                                    if (c.isNotBlank() && !selectedCities.contains(c)) {
                                        selectedCities = selectedCities + c
                                        customCityInput = ""
                                    }
                                },
                                text = "Add",
                                style = GlassButtonStyle.SECONDARY,
                                height = 48.dp,
                                tokens = tokens
                            )
                        }

                        Text("Planned Shopping & Wellness", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(RupayBenefitCategory.entries.toTypedArray()) { cat ->
                                val active = selectedCategories.contains(cat)
                                LiquidGlassChip(
                                    selected = active,
                                    onClick = {
                                        selectedCategories = if (active) selectedCategories - cat else selectedCategories + cat
                                    },
                                    label = cat.shortName,
                                    tokens = tokens
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Include Airport Spa (RuPay Select)", fontSize = 13.sp, color = tokens.textPrimary)
                            Switch(checked = includeSpa, onCheckedChange = { includeSpa = it })
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Include Complimentary Golf", fontSize = 13.sp, color = tokens.textPrimary)
                            Switch(checked = includeGolf, onCheckedChange = { includeGolf = it })
                        }

                        LiquidGlassButton(
                            onClick = { viewModel.runSolver(selectedCities, selectedCategories.toList(), includeSpa, includeGolf) },
                            text = "Compute Optimal Card & Voucher Sequence",
                            icon = Icons.Rounded.AutoAwesome,
                            style = GlassButtonStyle.PRIMARY,
                            modifier = Modifier.fillMaxWidth(),
                            tokens = tokens
                        )
                    }
                }
            }

            result?.let { res ->
                item {
                    LiquidGlassSurface(
                        shape = RoundedCornerShape(22.dp),
                        borderBrush = tokens.activeBorderGradient,
                        borderWidth = 1.4.dp,
                        tokens = tokens,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text("OPTIMAL STRATEGY FOR ${res.routeSummary.uppercase()}", fontSize = 11.sp, fontWeight = FontWeight.Black, color = tokens.primaryAccent)
                            Spacer(Modifier.height(4.dp))
                            Text("₹${String.format("%,.0f", res.totalExtractedValue)} Value Unlocked", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, color = Color(0xFF10B981))
                        }
                    }
                }

                items(res.legPlans) { leg ->
                    LiquidGlassCard(shape = RoundedCornerShape(18.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (leg.assignedCard != null) Icons.Rounded.FlightTakeoff else Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = if (leg.assignedCard != null) tokens.primaryAccent else Color(0xFFF59E0B)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(leg.city, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                                Text(leg.perkLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = tokens.primaryAccent)
                                Text(leg.notes, fontSize = 11.sp, color = tokens.textSecondary)
                            }
                            if (leg.estimatedRupeeValue > 0) {
                                Text("₹${leg.estimatedRupeeValue.toInt()}", fontWeight = FontWeight.Black, color = Color(0xFF10B981))
                            }
                        }
                    }
                }

                items(res.shoppingPlans) { shop ->
                    LiquidGlassCard(shape = RoundedCornerShape(18.dp), tokens = tokens, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(shop.categoryLabel, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                                Text("₹${shop.totalVoucherValue.toInt()} in Vouchers", fontWeight = FontWeight.Bold, color = Color(0xFF10B981))
                            }
                            if (shop.recommendedVouchers.isEmpty()) {
                                Text(
                                    text = shop.backupBankCard?.let { "No active vouchers — pay via ${it.cardNickname} (••${it.lastFourDigits}) toward milestone." }
                                        ?: "No matching vouchers found.",
                                    fontSize = 12.sp,
                                    color = tokens.textSecondary
                                )
                            } else {
                                shop.recommendedVouchers.forEach { voucher ->
                                    LiquidGlassButton(
                                        onClick = { onNavigateToCardDetails(voucher.id) },
                                        text = "Use ${voucher.merchantName} (₹${voucher.balance.toInt()})${voucher.expiryDate?.let { " • Exp $it" } ?: ""}",
                                        style = GlassButtonStyle.SUBTLE,
                                        height = 38.dp,
                                        fontSize = 11.sp,
                                        modifier = Modifier.fillMaxWidth(),
                                        tokens = tokens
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
