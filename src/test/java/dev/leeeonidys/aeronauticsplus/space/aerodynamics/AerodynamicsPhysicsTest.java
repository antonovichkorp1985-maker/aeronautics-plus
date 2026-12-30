package dev.leeeonidys.aeronauticsplus.space.aerodynamics;

import dev.leeeonidys.aeronauticsplus.space.integration.ChemModIntegration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AerodynamicsPhysicsTest {

    @Test
    void forwardVsBackwardWingSweepStallAndAeroelasticDivergence() {
        // Both forward (-30 deg) and backward (+30 deg) sweep delay critical Mach vs straight wing (0 deg)
        var straight = WingSweepAndAeroelasticity.evaluate(0.0, 14.0, 3.0, 0.08, 16.0, 260.0, 8_000.0, 220.0, 1_800.0, 0.008);
        var sweptBack = WingSweepAndAeroelasticity.evaluate(30.0, 14.0, 3.0, 0.08, 16.0, 260.0, 8_000.0, 220.0, 1_800.0, 0.008);
        var sweptFwd = WingSweepAndAeroelasticity.evaluate(-30.0, 14.0, 3.0, 0.08, 16.0, 260.0, 8_000.0, 220.0, 1_800.0, 0.008);

        assertTrue(sweptBack.criticalMach() > straight.criticalMach());
        assertTrue(sweptFwd.criticalMach() > straight.criticalMach());

        // Forward-swept stalls root first -> retains stronger aileron roll authority at high AoA (16 deg)
        assertTrue(sweptFwd.rootStallsFirst());
        assertFalse(sweptBack.rootStallsFirst());
        assertTrue(sweptFwd.aileronAuthority() > sweptBack.aileronAuthority(),
                "Forward-swept wing must preserve tip aileron authority at high AoA");

        // Aeroelastic divergence: soft thin aluminum forward-swept wing twists nose-up & diverges at high q,
        // while stiffer composite/nickel wing resists divergence and swept-back washes out nose-down
        var softAlFwd = WingSweepAndAeroelasticity.evaluate(-32.0, 16.0, 2.5, 0.06, 5.0, 420.0, 1_000.0, 68.0, 933.0, 0.002);
        var stiffCompFwd = WingSweepAndAeroelasticity.evaluate(-32.0, 16.0, 2.5, 0.06, 5.0, 420.0, 1_000.0, 240.0, 1_900.0, 0.012);
        var backWing = WingSweepAndAeroelasticity.evaluate(32.0, 16.0, 2.5, 0.06, 5.0, 420.0, 1_000.0, 68.0, 933.0, 0.002);

        assertTrue(softAlFwd.aeroelasticTwistDegrees() > 0.0, "Forward-swept wing must twist nose-up under lift");
        assertTrue(softAlFwd.divergenceDynamicPressurePa() < stiffCompFwd.divergenceDynamicPressurePa());
        assertTrue(backWing.aeroelasticTwistDegrees() <= 0.0, "Swept-back wing must wash out nose-down");
        assertFalse(backWing.aeroelasticDivergenceOccurs());
    }

    @Test
    void whitcombAreaRuleAndSlenderSonicBoomShapingReduceDragAndOverpressure() {
        // Smooth Sears-Haack-like area distribution vs abrupt stepped bluff body of same length & peak area
        double[] smooth = {0.0, 0.4, 1.2, 2.2, 3.1, 3.6, 3.8, 3.6, 3.1, 2.2, 1.2, 0.4, 0.0};
        double[] abrupt = {0.0, 3.8, 3.8, 1.2, 3.8, 3.8, 3.8, 1.0, 3.8, 3.8, 3.8, 3.8, 0.0};

        var smoothRes = TransonicAreaRuleAndSonicBoom.evaluate(smooth, 28.0, 420.0, 15_000.0, 22.0);
        var abruptRes = TransonicAreaRuleAndSonicBoom.evaluate(abrupt, 28.0, 420.0, 15_000.0, 22.0);

        assertTrue(smoothRes.machNumber() > 1.2);
        assertTrue(smoothRes.waveDragAreaM2() < abruptRes.waveDragAreaM2(),
                "Smooth area-ruled profile must produce lower wave drag than abrupt profile");
        assertTrue(smoothRes.sonicBoomOverpressurePa() < abruptRes.sonicBoomOverpressurePa(),
                "Slender smooth area shaping must reduce peak ground sonic boom overpressure");
        assertTrue(smoothRes.sonicBoomOverpressurePa() > 0.0);
    }

    @Test
    void propellerTipWaveCrisisHypersonicWedgeFinAndAeroToRcsBlending() {
        // Propeller at low speed vs fast flight: helical tip Mach crosses 0.85 -> wave crisis collapses efficiency
        var slowProp = PropulsionCompressibilityAndHypersonics.evaluatePropellerTipCompressibility(60.0, 1.5, 1_200.0, 1_000.0, 0.85);
        var fastProp = PropulsionCompressibilityAndHypersonics.evaluatePropellerTipCompressibility(240.0, 1.5, 1_600.0, 8_000.0, 0.85);

        assertFalse(slowProp.inTipWaveCrisis());
        assertTrue(fastProp.inTipWaveCrisis(), "High-speed propeller tip must enter compressibility wave crisis");
        assertTrue(fastProp.effectivePropulsiveEfficiency() < slowProp.effectivePropulsiveEfficiency() * 0.6);

        // Hypersonic Mach 6.5 (X-15 regime): wedge vertical stabilizer retains higher yaw stability than thin flat fin
        double flatFinCnBeta = PropulsionCompressibilityAndHypersonics.verticalStabilizerYawStabilityCnBeta(6.5, 0.0, 0.08);
        double wedgeFinCnBeta = PropulsionCompressibilityAndHypersonics.verticalStabilizerYawStabilityCnBeta(6.5, 8.0, 0.08);
        assertTrue(wedgeFinCnBeta > flatFinCnBeta * 1.35, "Hypersonic wedge fin must sustain stronger yaw stability");

        // Aero-to-RCS authority blending: dense low altitude = 100% aero, 95 km upper atmosphere = ~100% RCS
        var lowAlt = PropulsionCompressibilityAndHypersonics.evaluateAeroToRcsBlend(250.0, 2_000.0, 15_000.0);
        var nearSpace = PropulsionCompressibilityAndHypersonics.evaluateAeroToRcsBlend(1_800.0, 95_000.0, 15_000.0);
        assertTrue(lowAlt.aerodynamicAuthority() > 0.95);
        assertTrue(nearSpace.rcsAuthority() > 0.95);

        // ChemMod aerothermal bridge (or exact fallback): Mach 6.5 heats skin far above aluminum melting (933 K)
        var x15Al = ChemModIntegration.evaluateAerothermalFlight(2_000.0, 25_000.0, 15.0, 2.3e-5, 933.0, 100.0e6);
        assertTrue(x15Al.machNumber() > 6.0);
        assertTrue(x15Al.stagnationTemperatureKelvin() > 1_500.0);
        assertTrue(x15Al.suffersThermalSoftening());
    }

    @Test
    void configurableControlLawAndArrestorCablePhysics() {
        double smUnstable = FlightControlAndArrestorDynamics.staticMargin(10.0, 10.4, 4.0);
        assertTrue(smUnstable < 0.0);

        // Exceeding configured AoA limiter forces nose-down recovery command
        var limited = FlightControlAndArrestorDynamics.evaluatePitchControlLaw(
                0.5, 0.1, 26.0, 4.0, smUnstable, 1.5, 2.0, 24.0, 8.0);
        assertTrue(limited.staticallyUnstableAirframe());
        assertTrue(limited.alphaLimiterActive());
        assertTrue(limited.surfaceDeflection() < 0.0, "Alpha limiter must command nose-down recovery");

        // Carrier arrestor cable: 20 t craft at 65 m/s stopped in 90 m -> ~2.4 g mean; thin weak cable snaps, thick steel holds
        var weakCable = FlightControlAndArrestorDynamics.evaluateArrestorDeceleration(20_000.0, 65.0, 90.0, 0.0002, 400.0e6);
        var strongCable = FlightControlAndArrestorDynamics.evaluateArrestorDeceleration(20_000.0, 65.0, 90.0, 0.0012, 1_600.0e6);
        assertTrue(weakCable.meanDecelerationG() > 2.0 && weakCable.meanDecelerationG() < 3.0);
        assertTrue(weakCable.cableSnaps());
        assertFalse(strongCable.cableSnaps());
    }
}
