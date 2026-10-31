package dev.leeeonidys.aeronauticsplus.space;

/**
 * Composition of ambient atmospheric gases by volume fraction at a given altitude.
 * Used by air-breathing engines, wing aerodynamics, and entry heating models.
 * All fractions are in [0,1] and sum to approximately 1.0.
 */
public final class AmbientComposition {

    /** Volume fraction of oxygen O2. */
    public final double o2;

    /** Volume fraction of nitrogen N2. */
    public final double n2;

    /** Volume fraction of carbon dioxide CO2. */
    public final double co2;

    /** Volume fraction of water vapor H2O. */
    public final double h2o;

    public AmbientComposition(double o2, double n2, double co2, double h2o) {
        this.o2 = o2;
        this.n2 = n2;
        this.co2 = co2;
        this.h2o = h2o;
    }

    /** Earth-like dry air at sea level: 21% O2, 78% N2, ~0.04% CO2, ~1% H2O. */
    public static AmbientComposition earthSeaLevel() {
        return new AmbientComposition(0.21, 0.78, 0.0004, 0.01);
    }

    /** Mars ambient: thin CO2 atmosphere. */
    public static AmbientComposition mars() {
        return new AmbientComposition(0.0, 0.0, 0.95, 0.0);
    }

    /** Venus ambient: super-dense CO2. */
    public static AmbientComposition venus() {
        return new AmbientComposition(0.0, 0.0, 0.965, 0.0);
    }

    /** Get the mean molar mass of the composition, g/mol. */
    public double meanMolarMassGPerMol() {
        // Approximate: O2=32, N2=28, CO2=44, H2O=18
        return o2 * 32.0 + n2 * 28.0 + co2 * 44.0 + h2o * 18.0;
    }

    /** Get oxygen mass fraction. */
    public double oxygenMassFraction() {
        return o2 * 32.0 / meanMolarMassGPerMol();
    }
}