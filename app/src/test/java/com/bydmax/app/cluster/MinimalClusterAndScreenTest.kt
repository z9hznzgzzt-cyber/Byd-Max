package com.bydmax.app.cluster

import androidx.compose.ui.graphics.Color
import com.bydmax.app.cluster.ui.ClusterSemanticColors
import com.bydmax.app.cluster.ui.MinimalDriveModeBadge
import com.bydmax.app.cluster.ui.MinimalEnergyModeBadge
import com.bydmax.app.cluster.ui.MinimalPowerDirection
import com.bydmax.app.cluster.ui.buildMinimalEnergyCardModel
import com.bydmax.app.cluster.ui.evaluateMinimalPowerBar
import com.bydmax.app.cluster.ui.resolveBatteryPercentColor
import com.bydmax.app.cluster.ui.resolveFuelPercentColor
import com.bydmax.app.cluster.ui.resolveMinimalDialDarkMode
import com.bydmax.app.cluster.ui.resolveMinimalDriveMode
import com.bydmax.app.cluster.ui.resolveMinimalEnergyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MinimalClusterAndScreenTest {

    @Test
    fun supportedSkinsPreserveMinimalDefaultAndActiveAlwaysAppearsFirst() {
        assertEquals(
            listOf(
                ClusterSkinId.MINIMAL,
                ClusterSkinId.CLASSIC_ARC,
                ClusterSkinId.DUAL,
                ClusterSkinId.CARPLAY_HYBRID,
                ClusterSkinId.CARPLAY_FULL,
            ),
            ClusterSkinId.entries,
        )
        assertEquals(ClusterSkinId.MINIMAL, ClusterAppearanceConfig().skinId)
        assertEquals(ClusterSkinId.MINIMAL, ClusterSkinId.fromId("SPORT"))
        assertEquals(ClusterSkinId.MINIMAL, ClusterSkinId.fromId("TELEMETRY"))
        assertEquals(ClusterSkinId.MINIMAL, ClusterSkinId.fromId("KART"))
        assertEquals(
            listOf(
                ClusterSkinId.MINIMAL,
                ClusterSkinId.DUAL,
                ClusterSkinId.CARPLAY_FULL,
                ClusterSkinId.CARPLAY_HYBRID,
            ),
            VISIBLE_CLUSTER_SKINS,
        )
        assertFalse(ClusterSkinId.CLASSIC_ARC in VISIBLE_CLUSTER_SKINS)
        assertEquals(
            ClusterSkinId.CARPLAY_HYBRID,
            orderClusterSkinsWithActiveFirst(ClusterSkinId.CARPLAY_HYBRID).first(),
        )
        assertEquals(
            ClusterSkinId.MINIMAL,
            orderClusterSkinsWithActiveFirst(ClusterSkinId.CLASSIC_ARC).first(),
        )
    }

    @Test
    fun batteryPercentColorTurnsRedBelow20AndFollowsThemeAtOrAbove20() {
        // < 20% -> sempre vermelho (#E53935), no escuro e no claro
        assertEquals(ClusterSemanticColors.NegativeRed, resolveBatteryPercentColor(19.9, isDark = true))
        assertEquals(ClusterSemanticColors.NegativeRed, resolveBatteryPercentColor(19.0, isDark = false))
        assertEquals(ClusterSemanticColors.NegativeRed, resolveBatteryPercentColor(0.0, isDark = true))

        // >= 20% -> branco no modo escuro e escuro (#111827) no modo claro
        assertEquals(ClusterSemanticColors.DarkTextPrimary, resolveBatteryPercentColor(20.0, isDark = true))
        assertEquals(ClusterSemanticColors.LightTextPrimary, resolveBatteryPercentColor(20.0, isDark = false))
        assertEquals(ClusterSemanticColors.DarkTextPrimary, resolveBatteryPercentColor(74.0, isDark = true))
        assertEquals(ClusterSemanticColors.LightTextPrimary, resolveBatteryPercentColor(74.0, isDark = false))
        assertEquals(ClusterSemanticColors.DarkTextPrimary, resolveBatteryPercentColor(null, isDark = true))
        assertEquals(ClusterSemanticColors.LightTextPrimary, resolveBatteryPercentColor(null, isDark = false))
    }

    @Test
    fun hybridDisplaysFuelBlockAndGasolineOnlyRangeWhileElectricHidesFuelAndShowsEvRange() {
        // Híbrido: exibe linha de combustível e autonomia APENAS da gasolina
        val hybrid = ClusterTelemetryState(
            socPercent = 74.0,
            fuelPercent = 62.0,
            electricRangeKm = 81,
            fuelRangeKm = 608,
            isBevOnly = false,
        )
        val hybridCard = buildMinimalEnergyCardModel(hybrid, isDark = true)
        assertTrue(hybridCard.isHybrid)
        assertTrue(hybridCard.showFuelRow)
        assertEquals("74%", hybridCard.batteryPercentText)
        assertEquals("62%", hybridCard.fuelPercentText)
        assertEquals(608, hybridCard.highlightedRangeKm)
        assertEquals("608 km", hybridCard.highlightedRangeText)
        assertEquals(ClusterSemanticColors.DarkTextPrimary, hybridCard.batteryPercentColor)

        // Híbrido com bateria < 20% no modo claro -> texto da bateria vermelho
        val hybridLowSocLight = hybrid.copy(socPercent = 15.0)
        val hybridLowCard = buildMinimalEnergyCardModel(hybridLowSocLight, isDark = false)
        assertEquals(ClusterSemanticColors.NegativeRed, hybridLowCard.batteryPercentColor)
        assertTrue(hybridLowCard.showFuelRow)
        assertEquals(608, hybridLowCard.highlightedRangeKm)

        // 100% Elétrico: oculta completamente bloco de combustível e exibe autonomia APENAS elétrica
        val electric = ClusterTelemetryState(
            socPercent = 82.0,
            fuelPercent = null,
            electricRangeKm = 390,
            fuelRangeKm = null,
            isBevOnly = true,
        )
        val evCard = buildMinimalEnergyCardModel(electric, isDark = true)
        assertFalse(evCard.isHybrid)
        assertFalse(evCard.showFuelRow)
        assertNull(evCard.fuelPercentText)
        assertEquals("82%", evCard.batteryPercentText)
        assertEquals(390, evCard.highlightedRangeKm)
        assertEquals("390 km", evCard.highlightedRangeText)

        // Mesmo quando isBevOnly=false mas sem dados de combustível -> trata como elétrico (oculta bloco)
        val noFuelData = ClusterTelemetryState(
            socPercent = 18.0,
            fuelPercent = null,
            electricRangeKm = 250,
            fuelRangeKm = null,
            isBevOnly = false,
        )
        val noFuelCard = buildMinimalEnergyCardModel(noFuelData, isDark = false)
        assertFalse(noFuelCard.showFuelRow)
        assertNull(noFuelCard.fuelPercentText)
        assertEquals(250, noFuelCard.highlightedRangeKm)
        assertEquals(ClusterSemanticColors.NegativeRed, noFuelCard.batteryPercentColor)
    }

    @Test
    fun powerBarUsesRedForConsumptionGreenForRegenAndNeutralAtRest() {
        // Consumo (> 0.5 kW) -> vermelho #E53935
        val consumption = evaluateMinimalPowerBar(powerKw = 45.0)
        assertEquals(MinimalPowerDirection.CONSUMPTION, consumption.direction)
        assertEquals(ClusterSemanticColors.NegativeRed, consumption.barColor)
        assertTrue(consumption.fillFraction > 0f && consumption.fillFraction <= 1f)

        // Regeneração (< -0.5 kW) -> verde #00A86B
        val regen = evaluateMinimalPowerBar(powerKw = -22.0)
        assertEquals(MinimalPowerDirection.REGEN, regen.direction)
        assertEquals(ClusterSemanticColors.PositiveGreen, regen.barColor)
        assertTrue(regen.fillFraction > 0f && regen.fillFraction <= 1f)

        // Repouso (0 kW / dentro da banda morta / nulo) -> neutro/vazio
        for (restKw in listOf(0.0, 0.3, -0.4, null)) {
            val rest = evaluateMinimalPowerBar(powerKw = restKw)
            assertEquals(MinimalPowerDirection.NEUTRAL, rest.direction)
            assertEquals(Color.Transparent, rest.barColor)
            assertEquals(0f, rest.fillFraction, 0.0001f)
        }
    }

    @Test
    fun themeModeAndTurnSignalsAndDoorFlagsResolveCorrectly() {
        assertTrue(resolveMinimalDialDarkMode(ClusterThemeMode.DARK, appIsDark = false))
        assertFalse(resolveMinimalDialDarkMode(ClusterThemeMode.LIGHT, appIsDark = true))
        assertTrue(resolveMinimalDialDarkMode(ClusterThemeMode.AUTO, appIsDark = true))
        assertFalse(resolveMinimalDialDarkMode(ClusterThemeMode.AUTO, appIsDark = false))

        assertEquals(ClusterTurnSignalState(left = false, right = false), decodeClusterTurnSignals(1.0, 2.0))
        assertEquals(ClusterTurnSignalState(left = true, right = false), decodeClusterTurnSignals(2.0, null))
        assertEquals(ClusterTurnSignalState(left = false, right = true), decodeClusterTurnSignals(4.0, null))
        assertEquals(ClusterTurnSignalState(left = true, right = true), decodeClusterTurnSignals(6.0, null))
        assertEquals(ClusterTurnSignalState(left = true, right = true), decodeClusterTurnSignals(1.0, 1.0))

        assertFalse(ClusterTelemetryState().isAnyDoorOpen)
        assertTrue(ClusterTelemetryState(openDoorLabel = "Motorista").isAnyDoorOpen)
        assertTrue(ClusterTelemetryState(anyDoorOpen = true).isAnyDoorOpen)
    }

    @Test
    fun fuelPercentBelow20TurnsRedAndDriveAndEnergyModesResolveExpectedColors() {
        // Combustível < 20% -> vermelho (#E53935); >= 20% -> branco no escuro / #111827 no claro
        assertEquals(ClusterSemanticColors.NegativeRed, resolveFuelPercentColor(19.9, isDark = true))
        assertEquals(ClusterSemanticColors.NegativeRed, resolveFuelPercentColor(15.0, isDark = false))
        assertEquals(ClusterSemanticColors.DarkTextPrimary, resolveFuelPercentColor(20.0, isDark = true))
        assertEquals(ClusterSemanticColors.LightTextPrimary, resolveFuelPercentColor(62.0, isDark = false))

        // Modo de condução: Eco (verde) / Sport (vermelho)
        val eco = resolveMinimalDriveMode("ECO")
        assertEquals(MinimalDriveModeBadge.ECO, eco)
        assertEquals(ClusterSemanticColors.PositiveGreen, eco?.color)
        val sport = resolveMinimalDriveMode("SPORT")
        assertEquals(MinimalDriveModeBadge.SPORT, sport)
        assertEquals(ClusterSemanticColors.NegativeRed, sport?.color)
        assertNull(resolveMinimalDriveMode("NORMAL"))

        // Modo de energia: EV (verde), Só EV ("EV" azul), HEV (amarelo)
        val ev = resolveMinimalEnergyMode(ClusterTelemetryState(energyModeLabel = "EV"))
        assertEquals("EV", ev.text)
        assertEquals(ClusterSemanticColors.PositiveGreen, ev.color)

        val evOnly = resolveMinimalEnergyMode(ClusterTelemetryState(energyModeLabel = "SÓ EV"))
        assertEquals("EV", evOnly.text)
        assertEquals(ClusterSemanticColors.InfoBlue, evOnly.color)

        val hev = resolveMinimalEnergyMode(ClusterTelemetryState(energyModeLabel = "HEV"))
        assertEquals("HEV", hev.text)
        assertEquals(ClusterSemanticColors.WarningAmber, hev.color)

        // Decodificação HAL ENERGY (1=EV, 2=Só EV, 3=HEV)
        assertEquals("EV", decodeClusterEnergyMode(1.0))
        assertEquals("SÓ EV", decodeClusterEnergyMode(2.0))
        assertEquals("HEV", decodeClusterEnergyMode(3.0))
        assertNull(decodeClusterEnergyMode(0.0))
    }
}
