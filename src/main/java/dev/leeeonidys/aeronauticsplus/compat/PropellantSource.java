package dev.leeeonidys.aeronauticsplus.compat;

/** Propellant source data: fluid identifier, stored amount, density, O/F ratio, Isp values.
 *  Registry is data-driven from JSON under src/main/resources/data/aeronauticsplus/propellants/.
 *  Falls back to "generic_fuel" when ChemMod is absent. */
public final class PropellantSource {

    public final String fluidId;
    public final double amountMb;   // stored amount in millibuckets
    public final double densityKgPerM3; // fluid density at reference T
    public final double oxidizerRatio; // O/F ratio for this propellant type
    public final double ispVac;      // vacuum specific impulse (s)
    public final double ispSea;      // sea-level specific impulse (s)

    public PropellantSource(String fluidId, double amountMb, double densityKgPerM3,
                            double oxidizerRatio, double ispVac, double ispSea) {
        this.fluidId = fluidId;
        this.amountMb = amountMb;
        this.densityKgPerM3 = densityKgPerM3;
        this.oxidizerRatio = oxidizerRatio;
        this.ispVac = ispVac;
        this.ispSea = ispSea;
    }

    /** Propellants keyed by fluid ID string. */
    public static final java.util.Map<String, PropellantSource> REGISTRY = java.util.Map.of(
            "kerosene_lox", new PropellantSource("fuel", 5000.0, 800.0, 2.3, 350.0, 320.0),
            "ethanol_lox", new PropellantSource("ethanol", 5000.0, 789.0, 2.1, 310.0, 290.0),
            "hydrogen_lox", new PropellantSource("hydrogen", 5000.0, 0.08, 8.0, 450.0, 380.0),
            "n2o4_udMH", new PropellantSource("nitroxide", 5000.0, 1430.0, 2.0, 320.0, 300.0),

            /** Built-in fallback when ChemMod is absent. */
            "generic_fuel", new PropellantSource("fuel", 5000.0, 1.0, 2.0, 250.0, 220.0)
    );

    /** Look up a PropellantSource by fluid ID; returns the generic fallback. */
    public static PropellantSource forFluid(String fluidId) {
        return REGISTRY.getOrDefault(fluidId, REGISTRY.get("generic_fuel"));
    }

    /** O/F ratio at which engine was tuned (for mixture-ratio correction). */
    public double mixtureRatio() { return oxidizerRatio; }
}