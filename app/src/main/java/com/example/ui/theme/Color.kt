package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Battery Guru Inspired True AMOLED Dark Palette
val OledBackground = Color(0xFF000000)
val OledSurface = Color(0xFF0C1016)
val OledSurfaceElevated = Color(0xFF141B24)
val OledSurfaceBright = Color(0xFF1B2430)
val OledBorder = Color(0xFF1F2A38)
val OledTextPrimary = Color(0xFFF1F5F9)
val OledTextSecondary = Color(0xFF8B9BB2)

// Graphite Slate Dark Palette
val GraphiteBackground = Color(0xFF0D1219)
val GraphiteSurface = Color(0xFF151D28)
val GraphiteSurfaceElevated = Color(0xFF1D2736)
val GraphiteBorder = Color(0xFF2B394D)

// Crisp Clinical Light Palette
val LightBackground = Color(0xFFF2F5F9)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceElevated = Color(0xFFEAF0F7)
val LightBorder = Color(0xFFD3DFEC)
val LightTextPrimary = Color(0xFF0F172A)
val LightTextSecondary = Color(0xFF52647D)

// Theme Preview Swatches (used in Settings theme picker)
val ThemeSwatchOled = Color(0xFF000000)
val ThemeSwatchGraphite = Color(0xFF151D28)
val ThemeSwatchLight = Color(0xFFF2F5F9)

// Battery Guru Calibrated Semantic Accents
val CyanPulse = Color(0xFF29B6F6)
val CyanPulseDark = Color(0xFF0891B2)
val EmeraldCharge = Color(0xFF00E676)
val EmeraldChargeDark = Color(0xFF00A854)
val AmberPower = Color(0xFFFFA726)
val AmberPowerDark = Color(0xFFD97706)
val CoralDrain = Color(0xFFEF5350)
val CoralDrainDark = Color(0xFFDC2626)
val SkyWifi = Color(0xFF60A5FA)
val SkyWifiDark = Color(0xFF2563EB)
val NetworkAzure = Color(0xFF38BDF8)
val NetworkAzureDark = Color(0xFF0369A1)
val VioletMobile = Color(0xFFAB47BC)
val VioletMobileDark = Color(0xFF7C3AED)
val TealUsb = Color(0xFF26A69A)
val TealUsbDark = Color(0xFF0D9488)
val ScreenOffSlate = Color(0xFF94A3B8)
val ScreenOffSlateDark = Color(0xFF475569)
val AppIndigo = Color(0xFF818CF8)
val AppIndigoDark = Color(0xFF4F46E5)
val TrueBatteryAqua = Color(0xFF22D3EE)
val TrueBatteryAquaDark = Color(0xFF0E7490)
val PowerOrange = Color(0xFFFB923C)
val PowerOrangeDark = Color(0xFFEA580C)
val CurrentSky = Color(0xFF4FC3F7)
val CurrentSkyDark = Color(0xFF0284C7)
val VoltageTeal = Color(0xFF2DD4BF)
val VoltageTealDark = Color(0xFF0F766E)
val TempDeepOrange = Color(0xFFFF7043)
val TempDeepOrangeDark = Color(0xFFD84315)
val DownloadMint = Color(0xFF34D399)
val DownloadMintDark = Color(0xFF059669)
val UploadRose = Color(0xFFF472B6)
val UploadRoseDark = Color(0xFFDB2777)
val BluetoothCobalt = Color(0xFF7C9BFF)
val BluetoothCobaltDark = Color(0xFF1D4ED8)

@Immutable
data class TelemetryColors(
    val cyan: Color = CyanPulse,
    val emerald: Color = EmeraldCharge,
    val amber: Color = AmberPower,
    val coral: Color = CoralDrain,
    val wifi: Color = SkyWifi,
    val mobile: Color = VioletMobile,
    val usb: Color = TealUsb,
    val networkTotal: Color = NetworkAzure,
    val screenOff: Color = ScreenOffSlate,
    val appForeground: Color = AppIndigo,
    val trueBattery: Color = TrueBatteryAqua,
    val power: Color = PowerOrange,
    val current: Color = CurrentSky,
    val voltage: Color = VoltageTeal,
    val temperature: Color = TempDeepOrange,
    val download: Color = DownloadMint,
    val upload: Color = UploadRose,
    val bluetooth: Color = BluetoothCobalt,
    val cardBorder: Color = OledBorder,
    val cardElevated: Color = OledSurfaceElevated,
    val cardBright: Color = OledSurfaceBright,
    val textMuted: Color = OledTextSecondary
)

val LocalTelemetryColors = staticCompositionLocalOf { TelemetryColors() }
