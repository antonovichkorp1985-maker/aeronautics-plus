package dev.leeeonidys.aeronauticsplus.space.astrophysics;

import dev.leeeonidys.aeronauticsplus.space.core.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AstrophysicsAndCosmologyTest {

    @Test
    void einsteinDeSitterMatchesExactAnalyticSolutions() {
        CosmologyModel eds = CosmologyModel.einsteinDeSitter(70.0);
        // Exact analytic age: t0 = 2 / (3 H0)
        assertEquals((2.0 / 3.0) * eds.hubbleTimeSeconds(), eds.agePresentSeconds(), eds.hubbleTimeSeconds() * 1e-4);
        // Exact analytic particle horizon: d_p(0) = 2 c / H0 = 2 R_H
        assertEquals(2.0 * eds.hubbleRadiusMeters(), eds.particleHorizonMeters(0.0), eds.hubbleRadiusMeters() * 1e-4);
        // Decelerating universe has no cosmic event horizon
        assertEquals(Double.POSITIVE_INFINITY, eds.eventHorizonMeters(0.0));
    }

    @Test
    void milneAndDeSitterMatchExactAnalyticSolutions() {
        CosmologyModel milne = CosmologyModel.milne(70.0);
        assertEquals(1.0, milne.omegaCurvature(), 1e-12);
        assertEquals(milne.hubbleTimeSeconds(), milne.agePresentSeconds(), milne.hubbleTimeSeconds() * 1e-4);

        CosmologyModel ds = CosmologyModel.deSitter(70.0);
        assertEquals(ds.h0PerSecond(), ds.hubbleParameterPerSecond(5.0), 1e-24);
        // Pure de Sitter event horizon equals Hubble radius c / H0
        assertEquals(ds.hubbleRadiusMeters(), ds.eventHorizonMeters(0.0), ds.hubbleRadiusMeters() * 1e-4);
    }

    @Test
    void planck2018LambdaCdmAndHubbleSphereBenchmarks() {
        CosmologyModel lcdm = CosmologyModel.planck2018();
        double gly = 1.0e9 * PhysicalConstants.LIGHT_YEAR_METERS;

        double hubbleRadiusGly = lcdm.hubbleRadiusMeters() / gly;
        assertTrue(hubbleRadiusGly > 14.0 && hubbleRadiusGly < 14.9, "R_H=" + hubbleRadiusGly);

        double ageGyr = lcdm.agePresentSeconds() / PhysicalConstants.GIGAYEAR_SECONDS;
        assertTrue(ageGyr > 13.5 && ageGyr < 14.1, "age=" + ageGyr);

        double particleHorizonGly = lcdm.particleHorizonMeters(0.0) / gly;
        assertTrue(particleHorizonGly > 45.0 && particleHorizonGly < 47.5, "d_p=" + particleHorizonGly);

        double eventHorizonGly = lcdm.eventHorizonMeters(0.0) / gly;
        assertTrue(eventHorizonGly > 15.5 && eventHorizonGly < 17.5, "d_e=" + eventHorizonGly);

        // Hubble sphere boundary: v_rec = c at R_H, superluminal outside
        double rh = lcdm.hubbleRadiusMeters(0.0);
        assertEquals(PhysicalConstants.C_M_PER_S, lcdm.recessionVelocityMetersPerSecond(rh, 0.0), 1e-3);
        assertFalse(lcdm.isOutsideHubbleSphere(0.5 * rh, 0.0));
        assertTrue(lcdm.isOutsideHubbleSphere(1.5 * rh, 0.0));
        assertTrue(lcdm.recessionVelocityMetersPerSecond(1.5 * rh, 0.0) > PhysicalConstants.C_M_PER_S);

        // Etherington distance duality: d_L(z) = (1 + z)^2 * d_A(z)
        double z = 2.5;
        assertEquals(
                lcdm.luminosityDistanceMeters(z),
                (1.0 + z) * (1.0 + z) * lcdm.angularDiameterDistanceMeters(z),
                1.0e12);

        // Recombination CMB temperature (~3000 K at z = 1100)
        assertEquals(3000.7755, lcdm.cmbTemperatureKelvin(1100.0), 1.0);
    }

    @Test
    void specialAndGeneralRelativityBenchmarks() {
        assertEquals(1.25, RelativityPhysics.lorentzFactor(0.6 * PhysicalConstants.C_M_PER_S), 1e-12);
        assertEquals(5.0 / 3.0, RelativityPhysics.lorentzFactor(0.8 * PhysicalConstants.C_M_PER_S), 1e-12);

        // Relativistic rocket never exceeds c
        double dv = RelativityPhysics.relativisticRocketDeltaVMetersPerSecond(
                0.9 * PhysicalConstants.C_M_PER_S, 1.0e9, 1.0);
        assertTrue(dv < PhysicalConstants.C_M_PER_S && dv > 0.99 * PhysicalConstants.C_M_PER_S);

        // 1g flip-and-burn to Alpha Centauri (4.37 ly): ~3.6 yr ship time, ~6.0 yr Earth time
        var transit = RelativityPhysics.constantAccelerationTransit(
                4.37 * PhysicalConstants.LIGHT_YEAR_METERS, PhysicalConstants.G0_M_PER_S2);
        double shipYears = transit.properShipTimeSeconds() / PhysicalConstants.JULIAN_YEAR_SECONDS;
        double earthYears = transit.coordinateTimeSeconds() / PhysicalConstants.JULIAN_YEAR_SECONDS;
        assertTrue(shipYears > 3.4 && shipYears < 3.8, "shipYears=" + shipYears);
        assertTrue(earthYears > 5.8 && earthYears < 6.2, "earthYears=" + earthYears);
        assertTrue(transit.peakSpeedMetersPerSecond() > 0.94 * PhysicalConstants.C_M_PER_S);

        // Solar Schwarzschild radius ~2953 m, photon sphere 1.5 r_s, ISCO 3 r_s, extremal Kerr r_+ = 0.5 r_s
        double rsSun = RelativityPhysics.schwarzschildRadiusMeters(PhysicalConstants.SOLAR_MASS_KG);
        assertEquals(2953.25, rsSun, 1.0);
        assertEquals(1.5 * rsSun, RelativityPhysics.photonSphereRadiusMeters(PhysicalConstants.SOLAR_MASS_KG), 1e-9);
        assertEquals(3.0 * rsSun, RelativityPhysics.schwarzschildIscoRadiusMeters(PhysicalConstants.SOLAR_MASS_KG), 1e-9);
        assertEquals(0.5 * rsSun, RelativityPhysics.kerrEventHorizonRadiusMeters(PhysicalConstants.SOLAR_MASS_KG, 1.0), 1e-9);

        // Mercury GR perihelion precession: ~43 arcsec per century
        double radPerOrbit = RelativityPhysics.perihelionPrecessionRadiansPerOrbit(
                PhysicalConstants.SOLAR_MASS_KG, 5.7909e10, 0.20563);
        double orbitsPerCentury = 100.0 * 365.25 / 87.969;
        double arcsecPerCentury = Math.toDegrees(radPerOrbit * orbitsPerCentury) * 3600.0;
        assertEquals(43.0, arcsecPerCentury, 0.3);

        // Earth-Moon fluid Roche limit ~18,400 km
        double roche = RelativityPhysics.rocheLimitMeters(6_371_000.0, 5514.0, 3344.0, true);
        assertTrue(roche > 1.8e7 && roche < 1.9e7, "roche=" + roche);
    }

    @Test
    void stellarAndPlanetaryAstrophysicsBenchmarks() {
        // Sun luminosity from R_sun and T_eff = 5772 K
        double lSun = StellarAstrophysics.luminosityWatts(PhysicalConstants.SOLAR_RADIUS_METERS, 5772.0);
        assertEquals(PhysicalConstants.SOLAR_LUMINOSITY_WATTS, lSun, 5.0e24);

        // Solar constant at 1 AU ~1361 W/m^2
        double fluxEarth = StellarAstrophysics.irradianceWattsPerM2(lSun, PhysicalConstants.AU_METERS);
        assertEquals(1361.0, fluxEarth, 15.0);

        // Wien peak for Sun ~502 nm
        double peakNm = StellarAstrophysics.wienPeakWavelengthMeters(5772.0) * 1.0e9;
        assertEquals(502.0, peakNm, 2.0);

        // Ideal mirror solar sail radiation pressure at 1 AU ~9.08 uPa
        double pRad = StellarAstrophysics.radiationPressurePascals(1361.0, 1.0);
        assertEquals(9.08e-6, pRad, 0.1e-6);

        // Earth equilibrium temp ~255 K, with Eddington greenhouse ~288 K
        double tEq = StellarAstrophysics.equilibriumTemperatureKelvin(1361.0, 0.30);
        assertEquals(254.8, tEq, 1.0);
        double tSurf = StellarAstrophysics.surfaceTemperatureWithGreenhouseKelvin(tEq, 0.85);
        assertEquals(288.0, tSurf, 2.0);

        // Habitable zone contains 1 AU
        var hz = StellarAstrophysics.habitableZoneMeters(lSun);
        assertTrue(hz.innerRadiusMeters() < PhysicalConstants.AU_METERS);
        assertTrue(hz.outerRadiusMeters() > PhysicalConstants.AU_METERS);

        // Earth Hill sphere ~1.5e9 m and Laplace SOI ~9.25e8 m
        double mEarth = 5.9722e24;
        double hill = StellarAstrophysics.hillSphereRadiusMeters(
                PhysicalConstants.AU_METERS, 0.0167, mEarth, PhysicalConstants.SOLAR_MASS_KG);
        double soi = StellarAstrophysics.sphereOfInfluenceRadiusMeters(
                PhysicalConstants.AU_METERS, mEarth, PhysicalConstants.SOLAR_MASS_KG);
        assertTrue(hill > 1.4e9 && hill < 1.55e9, "hill=" + hill);
        assertTrue(soi > 9.0e8 && soi < 9.5e8, "soi=" + soi);
    }

    @Test
    void nBodyPropagatorConservesEnergyAngularMomentumAndShows1PnPrecession() {
        double mCentral = 5.9722e24;
        double rOrbit = 7_000_000.0;
        double vCirc = StellarAstrophysics.circularVelocityMetersPerSecond(mCentral, rOrbit);
        double period = 2.0 * Math.PI * rOrbit / vCirc;

        List<NBodyPropagator.GravitatingBody> initial = List.of(
                new NBodyPropagator.GravitatingBody("earth", mCentral, 6_371_000.0, 0.0,
                        Vector3d.ZERO, Vector3d.ZERO),
                new NBodyPropagator.GravitatingBody("sat", 1_000.0, 1.0, 0.0,
                        new Vector3d(rOrbit, 0.0, 0.0), new Vector3d(0.0, 0.0, vCirc))
        );

        double e0 = NBodyPropagator.totalMechanicalEnergyJoules(initial);
        Vector3d l0 = NBodyPropagator.totalAngularMomentum(initial);

        List<NBodyPropagator.GravitatingBody> after = NBodyPropagator.propagate(initial, period, 10.0, false);
        double e1 = NBodyPropagator.totalMechanicalEnergyJoules(after);
        Vector3d l1 = NBodyPropagator.totalAngularMomentum(after);

        assertEquals(e0, e1, Math.abs(e0) * 1e-8);
        assertEquals(l0.magnitude(), l1.magnitude(), l0.magnitude() * 1e-8);

        // Verify 1PN relativistic term produces measurable difference on a tight high-gravity orbit
        List<NBodyPropagator.GravitatingBody> with1Pn = NBodyPropagator.propagate(initial, period, 10.0, true);
        double separation = after.get(1).positionMeters().subtract(with1Pn.get(1).positionMeters()).magnitude();
        assertTrue(separation > 0.0, "1PN perturbation should shift orbital phase/periapsis");
    }
}
