package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val OledDarkColorScheme = darkColorScheme(
    primary = CyanPulse,
    onPrimary = Color(0xFF001E2B),
    primaryContainer = Color(0xFF0B2D3F),
    onPrimaryContainer = Color(0xFFC2EEFF),
    secondary = EmeraldCharge,
    onSecondary = Color(0xFF002411),
    secondaryContainer = Color(0xFF09331E),
    onSecondaryContainer = Color(0xFFB5FFD8),
    tertiary = VioletMobile,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF2D193A),
    onTertiaryContainer = Color(0xFFF3D5FA),
    background = OledBackground,
    onBackground = OledTextPrimary,
    surface = OledSurface,
    onSurface = OledTextPrimary,
    surfaceVariant = OledSurfaceElevated,
    onSurfaceVariant = OledTextSecondary,
    outline = OledBorder,
    outlineVariant = Color(0xFF17202B),
    error = CoralDrain,
    onError = Color(0xFF310002)
)

private val GraphiteDarkColorScheme = OledDarkColorScheme.copy(
    background = GraphiteBackground,
    surface = GraphiteSurface,
    surfaceVariant = GraphiteSurfaceElevated,
    outline = GraphiteBorder
)

private val CrispLightColorScheme = lightColorScheme(
    primary = CyanPulseDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8F2FF),
    onPrimaryContainer = Color(0xFF003049),
    secondary = EmeraldChargeDark,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6FCE6),
    onSecondaryContainer = Color(0xFF00331A),
    tertiary = Color(0xFF7C3AED),
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceElevated,
    onSurfaceVariant = LightTextSecondary,
    outline = LightBorder,
    outlineVariant = Color(0xFFE2EAF3),
    error = Color(0xFFDC2626),
    onError = Color.White
)

private val SupremeShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun SupremeOnTheme(
    themeMode: String = "OLED_DARK",
    content: @Composable () -> Unit
) {
    val isLight = themeMode == "LIGHT"
    val colorScheme = when (themeMode) {
        "LIGHT" -> CrispLightColorScheme
        "DARK" -> GraphiteDarkColorScheme
        else -> OledDarkColorScheme
    }
    val telemetryColors = when (themeMode) {
        "LIGHT" -> TelemetryColors(
            cyan = CyanPulseDark,
            emerald = EmeraldChargeDark,
            amber = AmberPowerDark,
            coral = CoralDrainDark,
            wifi = SkyWifiDark,
            mobile = VioletMobileDark,
            usb = TealUsbDark,
            networkTotal = NetworkAzureDark,
            screenOff = ScreenOffSlateDark,
            appForeground = AppIndigoDark,
            trueBattery = TrueBatteryAquaDark,
            power = PowerOrangeDark,
            current = CurrentSkyDark,
            voltage = VoltageTealDark,
            temperature = TempDeepOrangeDark,
            download = DownloadMintDark,
            upload = UploadRoseDark,
            bluetooth = BluetoothCobaltDark,
            cardBorder = LightBorder,
            cardElevated = LightSurfaceElevated,
            cardBright = Color(0xFFDDE7F2),
            textMuted = LightTextSecondary
        )
        "DARK" -> TelemetryColors(
            cardBorder = GraphiteBorder,
            cardElevated = GraphiteSurfaceElevated,
            cardBright = Color(0xFF253245),
            textMuted = OledTextSecondary
        )
        else -> TelemetryColors()
    }

    CompositionLocalProvider(LocalTelemetryColors provides telemetryColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = SupremeShapes,
            content = content
        )
    }
}

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) = SupremeOnTheme(themeMode = "OLED_DARK", content = content)
