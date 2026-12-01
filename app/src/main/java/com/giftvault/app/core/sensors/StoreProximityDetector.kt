package com.giftvault.app.core.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.giftvault.app.domain.model.GiftCard
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class StoreMatchResult(
    val detectedSignalName: String,
    val signalType: String, // "Wi-Fi SSID" or "BLE Beacon"
    val merchantName: String,
    val matchingVouchers: List<GiftCard>,
    val totalVoucherBalance: Double
)

@Singleton
class StoreProximityDetector @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val builtInMerchantDictionary: List<Pair<List<String>, String>> = listOf(
        listOf("reliance", "jiomart", "smartbazaar", "smart_bazaar", "trends") to "Reliance Digital",
        listOf("starbucks", "tatastarbucks") to "Starbucks",
        listOf("decathlon") to "Decathlon",
        listOf("apollo", "apollopharmacy") to "Apollo Pharmacy",
        listOf("lakme", "lakmesalon") to "Lakme Salon",
        listOf("kalyan", "kalyanjewellers") to "Kalyan Jewellers",
        listOf("croma", "tatacroma") to "Croma",
        listOf("shoppers", "shoppersstop") to "Shoppers Stop",
        listOf("westside") to "Westside",
        listOf("pvr", "inox", "bookmyshow") to "PVR / BookMyShow",
        listOf("lifestyle", "maxfashion") to "Lifestyle",
        listOf("myntra") to "Myntra",
        listOf("bigbasket", "bbdaily") to "BigBasket",
        listOf("nykaa") to "Nykaa",
        listOf("bata") to "Bata",
        listOf("titan", "tanishq") to "Tanishq / Titan",
        listOf("barbeque", "dominos", "kfc", "mcdonalds", "zomato", "swiggy") to "Dining"
    )

    fun hasZeroGpsPermissions(): Boolean {
        val wifiPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_WIFI_STATE) == PackageManager.PERMISSION_GRANTED
        }
        val blePerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else true
        return wifiPerm || blePerm
    }

    /**
     * Scans nearby Wi-Fi SSIDs (using zero-GPS API 33+ NEARBY_WIFI_DEVICES or connected SSID fallback)
     * and optionally BLE beacon device names against offline dictionary + [customSsidRules].
     */
    @SuppressLint("MissingPermission")
    suspend fun scanNearbyStoreMatches(
        activeCards: List<GiftCard>,
        customSsidRules: Set<String> = emptySet()
    ): StoreMatchResult? = withContext(Dispatchers.IO) {
        if (activeCards.isEmpty()) return@withContext null

        val observedSignals = mutableListOf<Pair<String, String>>() // signalName to signalType

        // 1. Offline Wi-Fi SSID check (Zero-GPS)
        try {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifiManager != null && wifiManager.isWifiEnabled) {
                val canReadNearbyWifi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
                } else false

                if (canReadNearbyWifi) {
                    @Suppress("DEPRECATION")
                    wifiManager.scanResults?.forEach { sr ->
                        val ssid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            sr.wifiSsid?.toString()?.trim('"') ?: ""
                        } else {
                            @Suppress("DEPRECATION") sr.SSID
                        }
                        if (ssid.isNotBlank() && ssid != "<unknown ssid>") {
                            observedSignals.add(ssid to "Wi-Fi SSID")
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val connSsid = wifiManager.connectionInfo?.ssid?.trim('"') ?: ""
                    if (connSsid.isNotBlank() && connSsid != "<unknown ssid>") {
                        observedSignals.add(connSsid to "Connected Wi-Fi")
                    }
                }
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {}

        // 2. Match custom user rules + built-in merchant dictionary
        val customPairs = customSsidRules.mapNotNull { entry ->
            val parts = entry.split("|")
            if (parts.size == 2) parts[0].lowercase() to parts[1] else null
        }

        for ((signal, signalType) in observedSignals) {
            val normalized = signal.lowercase().replace(" ", "").replace("-", "").replace("_", "")

            // Check custom SSID rules first
            customPairs.forEach { (keyword, merchant) ->
                if (signal.lowercase().contains(keyword) || normalized.contains(keyword.replace(" ", ""))) {
                    val cards = activeCards.filter {
                        it.merchantName.contains(merchant, ignoreCase = true) || merchant.contains(it.merchantName, ignoreCase = true)
                    }
                    if (cards.isNotEmpty()) {
                        return@withContext StoreMatchResult(
                            detectedSignalName = signal,
                            signalType = signalType,
                            merchantName = merchant,
                            matchingVouchers = cards,
                            totalVoucherBalance = cards.sumOf { it.balance }
                        )
                    }
                }
            }

            // Check built-in offline store dictionary
            for ((keywords, canonicalMerchant) in builtInMerchantDictionary) {
                if (keywords.any { kw -> normalized.contains(kw) || signal.lowercase().contains(kw) }) {
                    val cards = activeCards.filter { card ->
                        val mLow = card.merchantName.lowercase()
                        mLow.contains(canonicalMerchant.lowercase()) ||
                            keywords.any { kw -> mLow.contains(kw) }
                    }
                    if (cards.isNotEmpty()) {
                        return@withContext StoreMatchResult(
                            detectedSignalName = signal,
                            signalType = signalType,
                            merchantName = cards.first().merchantName,
                            matchingVouchers = cards,
                            totalVoucherBalance = cards.sumOf { it.balance }
                        )
                    }
                }
            }
        }

        // 3. Optional quick BLE passive beacon sniff (zero-GPS on API 31+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val scanner = btManager?.adapter?.bluetoothLeScanner
                if (scanner != null) {
                    var matchedBle: StoreMatchResult? = null
                    val callback = object : ScanCallback() {
                        override fun onScanResult(callbackType: Int, result: ScanResult?) {
                            val name = result?.device?.name ?: result?.scanRecord?.deviceName ?: return
                            if (matchedBle != null) return
                            val norm = name.lowercase().replace(" ", "")
                            for ((keywords, _) in builtInMerchantDictionary) {
                                if (keywords.any { norm.contains(it) }) {
                                    val cards = activeCards.filter { c -> keywords.any { c.merchantName.lowercase().contains(it) } }
                                    if (cards.isNotEmpty()) {
                                        matchedBle = StoreMatchResult(
                                            detectedSignalName = name,
                                            signalType = "BLE Beacon",
                                            merchantName = cards.first().merchantName,
                                            matchingVouchers = cards,
                                            totalVoucherBalance = cards.sumOf { it.balance }
                                        )
                                        break
                                    }
                                }
                            }
                        }
                    }
                    scanner.startScan(callback)
                    kotlinx.coroutines.delay(900)
                    scanner.stopScan(callback)
                    if (matchedBle != null) return@withContext matchedBle
                }
            } catch (_: Exception) {}
        }

        null
    }
}
