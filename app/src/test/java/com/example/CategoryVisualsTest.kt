package com.example

import com.example.overlay.InfoWindowField
import com.example.overlay.LiveNetworkInfoField
import com.example.overlay.TimerRowField
import com.example.ui.theme.AmberPowerDark
import com.example.ui.theme.AppIndigoDark
import com.example.ui.theme.BluetoothCobaltDark
import com.example.ui.theme.CategoryId
import com.example.ui.theme.CategoryRegistry
import com.example.ui.theme.CoralDrainDark
import com.example.ui.theme.CurrentSkyDark
import com.example.ui.theme.CyanPulseDark
import com.example.ui.theme.DownloadMintDark
import com.example.ui.theme.EmeraldChargeDark
import com.example.ui.theme.LegendContext
import com.example.ui.theme.LightBorder
import com.example.ui.theme.LightSurfaceElevated
import com.example.ui.theme.LightTextSecondary
import com.example.ui.theme.NetworkAzureDark
import com.example.ui.theme.PowerOrangeDark
import com.example.ui.theme.ScreenOffSlateDark
import com.example.ui.theme.SkyWifiDark
import com.example.ui.theme.TealUsbDark
import com.example.ui.theme.TelemetryColors
import com.example.ui.theme.TempDeepOrangeDark
import com.example.ui.theme.TrueBatteryAquaDark
import com.example.ui.theme.UploadRoseDark
import com.example.ui.theme.VioletMobileDark
import com.example.ui.theme.VoltageTealDark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryVisualsTest {

    private fun lightTelemetryColors() = TelemetryColors(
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
        cardBright = LightBorder,
        textMuted = LightTextSecondary
    )

    @Test
    fun allCategoryIdsAreRegisteredWithUniqueCompactSymbols() {
        val visuals = CategoryRegistry.allVisuals
        assertEquals(CategoryId.entries.size, visuals.size)
        assertEquals(CategoryId.entries.toSet(), visuals.map { it.id }.toSet())

        val seenSymbols = mutableSetOf<String>()
        visuals.forEach { visual ->
            assertEquals(visual, CategoryRegistry.get(visual.id))
            assertTrue("Blank symbol for ${visual.id}", visual.symbol.isNotBlank())
            assertTrue("Symbol too long for ${visual.id}: ${visual.symbol}", visual.symbol.length <= 4)
            assertTrue("Duplicate symbol ${visual.symbol}", seenSymbols.add(visual.symbol))
            assertTrue("Blank displayName for ${visual.id}", visual.displayName.isNotBlank())
            assertTrue("Blank description for ${visual.id}", visual.description.isNotBlank())
        }
    }

    @Test
    fun everyLegendContextResolvesCompleteNonEmptySpecification() {
        LegendContext.entries.forEach { context ->
            val spec = CategoryRegistry.legendSpecFor(context)
            assertEquals(context, spec.context)
            assertTrue("Blank screenTitle for $context", spec.screenTitle.isNotBlank())
            assertTrue("Blank summary for $context", spec.summary.isNotBlank())
            assertTrue("Empty categories for $context", spec.categories.isNotEmpty())
            assertEquals(
                "Duplicate categories in legend spec for $context",
                spec.categories.size,
                spec.categories.toSet().size
            )
            spec.categories.forEach { catId ->
                assertEquals(catId, CategoryRegistry.get(catId).id)
            }
        }
    }

    @Test
    fun semanticColorsRemainDistinctAcrossDarkAndLightThemes() {
        val palettes = listOf(TelemetryColors(), lightTelemetryColors())
        palettes.forEach { tc ->
            assertNotEquals(
                CategoryRegistry.get(CategoryId.BATTERY_CHARGING).color(tc),
                CategoryRegistry.get(CategoryId.DISCHARGING).color(tc)
            )
            assertNotEquals(
                CategoryRegistry.get(CategoryId.BATTERY_CHARGING).color(tc),
                CategoryRegistry.get(CategoryId.BATTERY_USED).color(tc)
            )
            assertNotEquals(
                CategoryRegistry.get(CategoryId.SCREEN_ON).color(tc),
                CategoryRegistry.get(CategoryId.SCREEN_OFF).color(tc)
            )
            assertNotEquals(
                CategoryRegistry.get(CategoryId.WIFI).color(tc),
                CategoryRegistry.get(CategoryId.MOBILE).color(tc)
            )
            assertNotEquals(
                CategoryRegistry.get(CategoryId.WIFI).color(tc),
                CategoryRegistry.get(CategoryId.NETWORK_TOTAL).color(tc)
            )
            assertNotEquals(
                CategoryRegistry.get(CategoryId.DOWNLOAD).color(tc),
                CategoryRegistry.get(CategoryId.UPLOAD).color(tc)
            )
            assertNotEquals(
                CategoryRegistry.get(CategoryId.POWER).color(tc),
                CategoryRegistry.get(CategoryId.VOLTAGE).color(tc)
            )
            assertNotEquals(
                CategoryRegistry.get(CategoryId.TEMPERATURE).color(tc),
                CategoryRegistry.get(CategoryId.CURRENT).color(tc)
            )
            assertNotEquals(
                CategoryRegistry.get(CategoryId.USB).color(tc),
                CategoryRegistry.get(CategoryId.BLUETOOTH).color(tc)
            )
            assertNotEquals(
                CategoryRegistry.get(CategoryId.BATTERY_USED).color(tc),
                CategoryRegistry.get(CategoryId.TRUE_BATTERY).color(tc)
            )
        }
    }

    @Test
    fun overlayCatalogUsesStandardizedCompactCategorySymbols() {
        val canonicalSymbols = CategoryRegistry.allVisuals.map { it.symbol }.toSet()

        TimerRowField.entries
            .filter { it != TimerRowField.DO_NOT_DISPLAY }
            .forEach { field ->
                assertTrue(
                    "TimerRowField ${field.key} has non-canonical symbol '${field.icon}'",
                    field.icon in canonicalSymbols
                )
            }

        InfoWindowField.entries.forEach { field ->
            assertTrue(
                "InfoWindowField ${field.key} has non-canonical symbol '${field.symbol}'",
                field.symbol in canonicalSymbols
            )
        }

        LiveNetworkInfoField.entries.forEach { field ->
            assertTrue(
                "LiveNetworkInfoField ${field.key} has non-canonical symbol '${field.icon}'",
                field.icon in canonicalSymbols
            )
        }
    }
}
