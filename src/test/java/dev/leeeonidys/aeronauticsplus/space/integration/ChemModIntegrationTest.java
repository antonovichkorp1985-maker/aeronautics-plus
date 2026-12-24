package dev.leeeonidys.aeronauticsplus.space.integration;

import dev.leeeonidys.aeronauticsplus.compat.ChemAtmosphereHooks;
import dev.leeeonidys.aeronauticsplus.compat.ChemFieldHooks;
import dev.leeeonidys.aeronauticsplus.compat.ChemModTanks;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChemModIntegrationTest {

    @Test
    void massProviderWorksWithOrWithoutChemMod() {
        var provider = ChemModIntegration.massProvider();
        assertNotNull(provider);
        // Unknown-to-ChemMod AP parts always fall back to VesselPartCatalog.
        assertEquals(45.0, provider.massKg("wing_root"), 1e-9);
        assertEquals(30.0, provider.massKg("rocket_wing"), 1e-9);
    }

    @Test
    void ambientGasProviderWorksForEarthAndMoon() {
        var provider = ChemModIntegration.ambientGasProvider();
        assertNotNull(provider);
        double earthSurface = provider.densityKgPerM3("earth", 0.0);
        assertEquals(1.225, earthSurface, 0.01);
        double tenKm = provider.densityKgPerM3("earth", 10_000.0);
        assertTrue(tenKm < earthSurface && tenKm > 0.1);
        double moonSurface = provider.densityKgPerM3("moon", 0.0);
        assertEquals(0.0, moonSurface, 1e-9);
    }

    @Test
    void hypersonicHeatingComputesSuttonGravesAndBlackout() {
        // Subsonic: low heating, no blackout
        var slow = ChemModIntegration.evaluateHypersonicHeating(200.0, 1.225, 0.5, 0.85, 2.2e9);
        assertTrue(slow.convectiveHeatFluxWPerM2() > 0.0);
        assertFalse(slow.radioBlackoutOccurs());

        // Mach ~20 reentry at ~50 km (rho ~ 1e-3 kg/m3, v = 7000 m/s): megawatt flux + plasma blackout
        var reentry = ChemModIntegration.evaluateHypersonicHeating(7000.0, 1.0e-3, 0.5, 0.85, 2.2e9);
        assertTrue(reentry.convectiveHeatFluxWPerM2() > 1.0e6);
        assertTrue(reentry.radiativeEquilibriumTempKelvin() > 1500.0);
        assertTrue(reentry.radioBlackoutOccurs());
        assertEquals(ChemModIntegration.isAerothermalEnginePresent(), reentry.backedByChemMod());
    }

    @Test
    void solarIrradianceComputesNoonMidnightAndClouds() {
        var noonClear = ChemModIntegration.evaluateSolarIrradiance(0.0, 0.0, 0.0, 0.0, true);
        var noonCloudy = ChemModIntegration.evaluateSolarIrradiance(0.0, 0.9, 0.0, 0.0, true);
        var midnight = ChemModIntegration.evaluateSolarIrradiance(0.5, 0.0, 0.0, 0.0, true);
        var indoors = ChemModIntegration.evaluateSolarIrradiance(0.0, 0.0, 0.0, 0.0, false);

        assertTrue(noonClear.irradianceWattsPerM2() > 800.0 && noonClear.irradianceWattsPerM2() < 1361.0);
        assertTrue(noonCloudy.irradianceWattsPerM2() < noonClear.irradianceWattsPerM2() * 0.5);
        assertEquals(0.0, midnight.irradianceWattsPerM2(), 1e-9);
        assertEquals(0.0, indoors.irradianceWattsPerM2(), 1e-9);
        assertEquals(ChemModIntegration.isSolarIrradianceEnginePresent(), noonClear.backedByChemMod());
    }

    @Test
    void standaloneFallbacksWhenChemModAbsent() {
        Assumptions.assumeFalse(ChemModIntegration.isChemModPresent(), "Running with ChemMod on classpath");
        assertFalse(ChemAtmosphereHooks.columnPresent());
        assertFalse(ChemFieldHooks.isAvailable());
        assertFalse(ChemModTanks.isChemModTankApiPresent());
        assertEquals(101_325.0, ChemAtmosphereHooks.pressurePascals(0.0), 1.0);
    }

    @Test
    void realChemMod26BridgesWorkEndToEnd() throws Exception {
        Assumptions.assumeTrue(ChemModIntegration.isChemModPresent(), "ChemMod JAR not on test classpath");

        // 1. MaterialDensityRegistry bridge (Kotlin @JvmInline value class MaterialId)
        var mass = ChemModIntegration.massProvider();
        assertEquals(7850.0, mass.massKg("steel"), 1e-6);
        assertEquals(2700.0, mass.massKg("aluminium"), 1e-6);
        assertEquals(2700.0, mass.massKg("aluminum"), 1e-6);
        assertEquals(4510.0, mass.massKg("titanium"), 1e-6);
        assertEquals(8960.0, mass.massKg("chemmod:copper"), 1e-6);

        // 2. ChemAtmosphere & ChemFieldApi presence
        assertTrue(ChemAtmosphereHooks.columnPresent());
        assertTrue(ChemFieldHooks.isAvailable());
        assertTrue(ChemModTanks.isChemModTankApiPresent());
        assertEquals(101_325.0, ChemAtmosphereHooks.pressurePascals(0.0), 1.0);
        assertEquals(1.225, ChemAtmosphereHooks.densityKgPerM3(0.0), 0.01);
        assertEquals(288.15, ChemAtmosphereHooks.temperatureKelvin(0.0), 0.1);

        // 3. SupersonicAerothermodynamicsEngine & SolarIrradianceEngine backed by real ChemMod
        var heat = ChemModIntegration.evaluateHypersonicHeating(7000.0, 1.0e-3, 0.5, 0.85, 2.2e9);
        assertTrue(heat.backedByChemMod());
        assertTrue(heat.radioBlackoutOccurs());

        var solar = ChemModIntegration.evaluateSolarIrradiance(0.0, 0.0, 0.0, 0.0, true);
        assertTrue(solar.backedByChemMod());
        assertTrue(solar.irradianceWattsPerM2() > 900.0);

        // 4. ClosedVessel tank snapshot via reflection on real ChemMod ClosedVessel + Molecule
        Class<?> vesselClass = Class.forName("io.github.antonovichkorp.chemmod.core.gas.ClosedVessel");
        Object vessel = vesselClass.getConstructor(double.class, double.class).newInstance(0.05, 500_000.0);
        Class<?> molClass = Class.forName("io.github.antonovichkorp.chemmod.core.Molecule");
        Object molCompanion = molClass.getField("Companion").get(null);
        Object o2 = molCompanion.getClass().getMethod("fromSMILESlike", String.class).invoke(molCompanion, "O=O");
        vesselClass.getMethod("addMoles", molClass, double.class).invoke(vessel, o2, 2.0);

        ChemModTanks.TankSnapshot snap = ChemModTanks.readClosedVesselSnapshot(vessel);
        assertEquals(0.05, snap.volumeCubicMeters(), 1e-9);
        assertEquals(2.0, snap.totalMoles(), 1e-9);
        assertEquals(2.0, snap.molesOfFormula("O2"), 1e-9);
        // 2 mol O2 * 31.998 g/mol / 1000 = ~0.064 kg
        assertEquals(0.064, snap.gasMassKg(), 0.001);
        assertTrue(snap.pressurePascals() > 90_000.0);
        assertFalse(snap.overPressure());
    }
}
