# 💳 GiftVault Pro (GC Wallet) — Ultimate Offline Android Gift Card & Voucher Wallet

[![GitHub release (latest by date)](https://img.shields.io/github/v/release/asthikbandari51/GC-Wallet?style=for-the-badge&color=8B5CF6&logo=android)](https://github.com/asthikbandari51/GC-Wallet/releases)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84?style=for-the-badge&logo=android)](https://developer.android.com)
[![Language](https://img.shields.io/badge/Kotlin-2.0.0-7F52FF?style=for-the-badge&logo=kotlin)](https://kotlinlang.org)
[![UI Framework](https://img.shields.io/badge/UI-Jetpack%20Compose%20%2B%20Liquid%20Glass-4285F4?style=for-the-badge&logo=jetpackcompose)](https://developer.android.com/jetpack/compose)
[![Privacy](https://img.shields.io/badge/Security-100%25%20Offline%20%7C%20Zero%20Cloud-059669?style=for-the-badge&logo=shield)](https://github.com/asthikbandari51/GC-Wallet)
[![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)](LICENSE)

> **GiftVault Pro** (GC Wallet) is a high-performance, **100% offline-first Android gift card wallet, bank card manager, and voucher tracker** crafted with Jetpack Compose and an **iOS Liquid Glass design system**. It provides complete offline autonomy, zero cloud leakage, multi-voucher checkout stacking, live barcode symbology switching, IsoDep NFC contactless card tap reading, automatic PNB Imperial RuPay benefit tracking, and hardware-independent password-encrypted portable backups.

---

## ⚡ Direct Download

Download the latest ready-to-install Android APK directly from GitHub Releases:

👉 **[Download Latest GiftVault APK (v9.4.0)](https://github.com/asthikbandari51/GC-Wallet/releases/latest)**

---

## 🌟 Key Features (v9.4.0 Precision Scanner, EMV NFC & Liquid Motion Edition)

### 📸 1. CameraX Card Scanners & AR X-Ray Precision
- **Live CameraX Bank Card & Gift Card OCR**: Built-in on-device CameraX + ML Kit live card reader detects horizontal, embossed, and vertical-stacked 4-digit debit/credit card numbers (with Luhn validation), `MM/YY` expiry, bank issuer, network (`RuPay` / `Visa` / `Mastercard` / `Amex` / `Diners`), and cardholder name—plus 1-tap Gallery fallback without fragile external camera app intents.
- **Refined AR Card X-Ray Viewfinder**: Exact `FILL_CENTER` preview aspect-ratio coordinate projection + OCR digit-healing (`O->0`, `I/l->1`, `B->8`) accurately pins Liquid Glass perk & spend badges directly over physical cards.

### 📲 2. Full EMV Contactless NFC Card Reader (`IsoDep`)
- **Complete PPSE -> GPO -> AFL -> BER-TLV Flow**: Queries `2PAY.SYS.DDF01` (PPSE) for dynamic AID discovery, builds compliant PDOL `9F38` (`GET PROCESSING OPTIONS` `80 A8`), traverses `AFL (94)` & SFI records, and decodes tags `5A`, `57`, `5F24`, and `5F20` offline with main-looper safe UI updates across RuPay, Visa, Mastercard, Amex, and Diners cards.

### 💳 3. Interactive 3D Bank Card Flip, Billing Cycle & Privacy-First Sharing
- **3D Card Back + Billing Due Countdown**: Tap any bank card to flip it with spring-damped 3D rotation—revealing CVV, Statement Day / Due Day reminders (`DUE 3D`), and 1-tap `+₹500` / `+₹2,000` spend logging.
- **Privacy-First Bank Card Share Sheet**: Share safe masked card details (`•••• •••• •••• 1234`, CVV excluded by default), high-resolution styled PNG card passes, or biometric-gated full credentials only when explicitly enabled.

### 🔍 4. iOS / ColorOS Fluid Motion, Spotlight Search & Streamlined Settings
- **Spatial Spring Transitions & Sliding Frosted Dock**: Smooth horizontal parallax push transitions, cross-fading tabs, and a spring-gliding capsule active indicator in the bottom navigation dock.
- **Home Spotlight Quick Search**: Instant frosted search sheet across Gift Vouchers, Bank Cards, and Sovereign Utilities.
- **Redesigned Air-Gapped Transfer Studio**: Sliding segmented switcher across Animated QR Fountain TX (with auto max-brightness boost), Corner-Reticle QR RX, Acoustic Sonar Chirp RX, and 3-of-5 Shamir Key Shards.
- **Decluttered 5-Group Settings**: Organized cleanly into *Account & Cards*, *Appearance & Experience*, *Privacy & Security* (with collapsible Advanced Shield drawer), *Backups, Transfers & Alerts*, and *About*.

### 📡 5. Air-Gapped & Steganographic Transfers
- **Custom Gallery Photo Steganography + Share-Sheet Extract**: Hide your AES-256-GCM encrypted wallet inside any photo in your Android Gallery (PNG LSB encoding); sharing a stego PNG back to GiftVault Pro auto-detects the `GVST` header and launches the password restore modal.
- **Animated QR "Fountain Code" Streaming**: Luby Transform (LT) rateless erasure-coded QR stream transfers your entire encrypted wallet across two phones with zero Wi-Fi, Bluetooth, USB, or NFC—recovering cleanly from dropped frames or screen glare via Belief Propagation decoding.
- **Ultrasonic / Acoustic "Chirp" Voucher Beaming**: Shares a single voucher code & PIN offline via a 2–3 second Frequency-Shift Keying (FSK) audio chirp (`AudioTrack` -> `AudioRecord` Goertzel demodulation) with both Near-Ultrasonic (~18 kHz) and Audible bands.
- **Shamir's Secret Sharing ("3-of-5 Paper Shards")**: Pure `GF(256)` `(3,5)` threshold cryptography splits your 256-bit Master Backup Key into 5 printable QR shards (plus printable A4 PNG sheet exporter). Any 3 shards unlock your wallet offline while 1–2 shards leak mathematically zero information.

### 🔭 2. Live AR & Physical-World Sensor Magic
- **"AR Card X-Ray" Viewfinder**: Real-time CameraX + on-device ML Kit Text Recognition anchors floating Liquid Glass HUD badges directly over physical bank cards on a table—displaying remaining RuPay lounge visits, perks secured, and spend progress rings.
- **Passive Wi-Fi SSID / BLE Beacon Store Trigger (Zero-GPS)**: Matches nearby retail SSIDs and BLE beacons (`neverForLocation`) against an offline merchant dictionary + custom rules to pop up a subtle store voucher pill when you walk in.
- **OLED "Laser-Beat" Mode**: Experimental checkout barcode mode on `BarcodeDialog` & `CashierPresentationDialog` using 24 Hz micro-oscillation to break static OLED reflection for stubborn 1D red-laser POS barcode scanners.

### 🛡️ 3. Paranoid Anti-Theft & Hardware Triggers
- **"Snatch-and-Run" Accelerometer Dead-Man Switch**: Monitors `Sensor.TYPE_LINEAR_ACCELERATION` for sudden jerk + sprint signatures—instantly locking the vault, purging decrypted RAM caches, and clearing the clipboard.
- **USB / ADB Forensics Lockout**: Detects `ADB_ENABLED` or active USB data hosts and masks all card numbers, CVVs, PINs, and barcodes until disconnected (paired with a 1-tap **Counter Shield** toggle on Home).
- **Time-Bombed "Burner" Share Cards**: Dual delivery via GiftVault-to-GiftVault self-destructing `GVBURN1:` QR/token AND standalone offline `.html` passes that permanently blur/shred after 1 view or 15 minutes.

### ✨ 6. Living Liquid Glass & Material Haptics
- **Custom Waveform "Card Material" Haptics**: Distinct tactile profiles (`METAL_THUD` for metal/RuPay cards, `PAPER_SNAP` for gift vouchers, `GLASS_CLINK` for Liquid Glass sheets).
- **Card "Patina & Frost" Visual Aging**: Vouchers within 48 hours of expiry develop refractive ice-crystal edges; active/primary cards accumulate a gyroscope-reactive iridescent sheen.

---

### 💎 1. iOS Liquid Glass Design System & Gyroscope Reflections
- **120 FPS Fluid Rendering**: Bespoke Jetpack Compose glass surfaces with frosted translucent specular highlights, tactile spring physics (`SpringTactile`), and adaptive border gradients.
- **Gyroscope-Driven Specular Reflections**: Hardware sensor (`TYPE_ROTATION_VECTOR`) adjusts specular border highlights in real time as you tilt your device, throttled at 30 FPS to conserve battery.
- **Direct Sunlight High-Contrast Mode**: Max-contrast deep borders and obsidian fills for effortless outdoor readability in direct sunlight.
- **Hardware-Accelerated Window Blur**: Implements `FLAG_BLUR_BEHIND` and custom radius blur on Android 12+ (API 31+) for authentic iOS modal and popup depth.

### 🛡️ 2. 100% Offline Architecture & Zero Cloud Leakage
- **Air-Gapped Private Storage**: All database records and preferences reside strictly within the Android Linux sandbox directory (`/data/data/com.giftvault.app/`).
- **No Third-Party SDKs or Analytics**: Zero tracking, zero telemetry, zero analytics, zero external API dependencies for wallet operation.
- **Dynamic Sandbox Shield (`FLAG_SECURE`)**: Automatically blocks Android task-switcher previews and prevents screenshots and screen recording when Privacy Mode or App Lock is active.
- **Duress / Decoy Vault Mode**: Secondary unlock PIN opening an isolated, decoy profile holding low-value or demo cards to protect your assets under duress. Progressive lockout timers safeguard against brute-force attacks.

### 💳 3. Multi-Voucher "Checkout Stacker" & Split Calculator
- **Automated Voucher Optimizer**: Enter your order total (e.g., ₹2,450), and GiftVault calculates the mathematically optimal combination of expiring or low-balance vouchers for that brand.
- **Split Payment Deck**: Displays the selected vouchers in a rapid swipeable deck, calculates the exact remainder to be paid via bank card, and supports 1-tap balance deductions.
- **On-the-Fly Barcode Symbology Switcher**: Switch live between **Code-128**, **QR Code**, **PDF-417**, and **Aztec** symbologies directly on checkout sheets to match whatever cashier scanner is present.
- **4-Character Chunk Tap-to-Copy**: Long voucher strings formatted into clean 4-character blocks (`ABCD - 1234 - EFGH`) with 1-tap copy per block or full string.

### 🏆 4. PNB Imperial RuPay Select Benefit Concierge
- **Automatic Benefit Mapping**: Automatically identifies and tracks all 6 quarterly benefits across your PNB Imperial 1, Imperial 2, and Imperial 3 cards:
  - 💇 **Lakme Salon / Spa**: ₹1,500 quarterly benefit
  - 🛍️ **Myntra / Reliance Shopping**: ₹500 quarterly benefit
  - 🏃 **Decathlon Sports**: ₹500 quarterly benefit
  - 🛒 **BigBasket Groceries**: ₹250 quarterly benefit
  - 🎬 **BookMyShow / OTT**: ₹200 quarterly benefit
  - 💊 **Apollo Pharmacy**: ₹250 quarterly benefit
- **Dual Visual Presentation**: Real-time summary widget on the **Home** dashboard plus a dedicated **RuPay Perks** action button on the **Vault** tab with an iOS Liquid Glass modal sheet supporting 1-tap voucher view and portal linking.

### 📲 5. Deep Android Hardware & System Integrations
- **Offline Contactless NFC Tap Reader (`IsoDep`)**: Tap your physical RuPay, Visa, or Mastercard to the back of your phone to read public EMV card metadata (network, card number, expiry date) offline.
- **Android System Share-Sheet Receiver**: Highlight a voucher in Gmail, SMS, or WhatsApp and tap **Share to GiftVault** to pre-fill voucher fields without switching apps.
- **Dynamic Launcher Shortcuts & App Pinning**: Long-press app icon to access top expiring vouchers or pin your favorite daily card directly to your launcher home screen.
- **Backup Staleness Safeguard**: Tracks mutations since your last `.giftvault` export and displays an unobtrusive warning badge when your backup needs updating.

### 🏦 6. Bank Cards & Spend Milestone Progress Rings
- **Circular Milestone Rings**: Animated sweep gradient progress rings illustrating progress toward quarterly spend milestones or annual fee waivers.
- **Hierarchical Two-Tier Filtering**: Filter cleanly by Card Type (`All`, `Credit`, `Debit`), with an interactive animated sub-tier for Card Networks (`All Networks`, `RuPay`, `Visa`, `Mastercard`, `Amex`).
- **Custom Finishes & Badges**: Obsidian Metallic, Sapphire Frost, Emerald Glass, Amethyst Specular, and Rose Gold textures with custom badge chips (`Salary`, `Corporate`, `Add-on`).

### 💰 7. Discount & Lifetime Savings Yield Tracker
- Optional "Amount Paid" field on vouchers surfaces lifetime savings metrics combining purchase discounts and claimed RuPay perks.

### 🔐 8. Hardware-Independent Portable Backups
- **Universal Portability**: Password-derived encrypted backups (`PBKDF2WithHmacSHA256` with 65,536 iterations + `AES-256-GCM`) restore seamlessly across devices and major Android OS updates (including Android 14, 15, 16, 17+).

### 🌐 6. Official Brand Balance Check Portals
- Integrated 1-tap launch into official online verification portals with zero manual searching:
  - **Myntra**: Official Gift Card Balance & Add Portal
  - **Reliance Digital**: Gyftr Digital Voucher Balance Checker
  - **Apollo Pharmacy**: ValueDesign Verification Portal
  - **Lakme Salon**: Woohoo Balance Inquiry
  - **Decathlon**: Decathlon Wallet & Gift Card Balance
  - **Kalyan Jewellers**: Official Public Voucher Check

### 📋 7. Smart Clipboard Voucher Detection
- **Passive Background Parser**: Automatically detects copied gift voucher codes, PINs, and monetary amounts from SMS, WhatsApp, or email notifications and prompts a 1-tap ingestion banner.

### 🖼️ 8. Steganographic Photo Vault Hide
- **Plausible Deniability**: Conceal your entire encrypted wallet payload inside an ordinary scenic image in your device's photo gallery (`Pictures/GiftVault`) using 3-bit ARGB LSB pixel encoding (imperceptible with PSNR > 51dB).

---

## 🏗️ Technical Architecture

GiftVault Pro follows modern Android architecture guidelines with strict separation of concerns and Clean Architecture:

```
app/src/main/java/com/giftvault/app/
├── core/
│   ├── backup/          # Portable PBKDF2 + AES-GCM BackupManager & RestoreManager
│   ├── database/        # Room Database v7, DAOs, and Entities
│   ├── security/        # CryptoManager, BiometricAuthManager, SteganographyManager
│   ├── ingestion/       # Smart clipboard ingestion & voucher parsing engine
│   ├── rupay/           # RuPay perk tracker & concierge helper
│   └── theme/           # ThemeManager (Dark, Light, AMOLED, Privacy mode)
├── data/
│   ├── repository/      # CardRepository, BankCardRepository implementations
│   └── mappers/         # Domain <-> Entity bidirectional mappers
├── domain/
│   ├── model/           # GiftCard, BankCard, CardCategory, CardNetwork, CardTier
│   └── usecase/         # Clean business logic use cases
└── ui/
    ├── activity/        # ActivityScreen & audit log
    ├── addcard/         # AddCardStepperScreen with barcode scanner
    ├── backup/          # BackupScreen & BackupViewModel (Liquid Glass)
    ├── bankcards/       # ManageBankCardsScreen & ManageBankCardsViewModel
    ├── carddetails/     # CardDetailsScreen with cashier mode & share
    ├── components/glass/# Custom Liquid Glass design system composables
    ├── home/            # HomeScreen, HomeViewModel & Wallet Insights
    ├── navigation/      # GiftVaultNavGraph & Liquid Glass BottomNavBar
    ├── settings/        # SettingsScreen with Brand Balance Portals & Recycle Bin
    └── vault/           # VaultScreen & LiquidGlassCardMenuPopup
```

### Tech Stack
- **Language**: Kotlin 2.0.0
- **UI Toolkit**: Jetpack Compose (100% declarative UI)
- **Architecture**: MVVM + Clean Architecture + StateFlow
- **Local Database**: Android Room v7 (SQLite) with AES-256 field-level encryption
- **Dependency Injection**: Dagger Hilt
- **Serialization**: Kotlinx Serialization (JSON)
- **Cryptography**: `javax.crypto` (PBKDF2WithHmacSHA256, AES/GCM/NoPadding, AndroidKeyStore)
- **Image & Barcode Processing**: Coil, Google ZXing (Barcode & QR generator/scanner)
- **Target OS**: Android 8.0 (API level 26) through Android 15 / 16 / 17 (API level 35+)

---

## 🚀 Building from Source

### Prerequisites
- Android Studio Ladybug (2024.2.1+) or newer
- JDK 17 or JDK 21
- Android SDK 35 (`targetSdk = 35`, `minSdk = 26`)

### Instructions
1. Clone the repository:
   ```bash
   git clone https://github.com/asthikbandari51/GC-Wallet.git
   cd GC-Wallet
   ```
2. Build the debug APK using the Gradle wrapper:
   ```bash
   ./gradlew assembleDebug
   ```
3. The compiled APK will be generated at:
   ```
   app/build/outputs/apk/debug/app-debug.apk
   ```
4. Install directly to your connected device:
   ```bash
   ./gradlew installDebug
   ```

---

## 🔒 Security & Privacy Guarantee

- **Zero Cloud Footprint**: GiftVault Pro contains no server backend. No login required, no cloud accounts, and no remote synchronization.
- **Android Sandbox Isolation**: Protected by Android Linux Discretionary Access Control (DAC) and SELinux policies.
- **Exported Component Hardening**: All internal services, receivers, and file providers maintain `android:exported="false"`. `android:allowBackup="false"` is enforced to prevent ADB plain dumps.

---

## 👤 Author & Credits

- **Developer**: [Asthik Bandari](https://github.com/asthikbandari51)
- **Project**: GiftVault Pro (GC Wallet)

---

## 📄 License

This project is open-source and licensed under the [MIT License](LICENSE).
