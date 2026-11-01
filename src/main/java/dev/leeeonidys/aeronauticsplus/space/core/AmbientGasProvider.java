package dev.leeeonidys.aeronauticsplus.space.core;

import dev.leeeonidys.aeronauticsplus.space.AmbientComposition;

/**
 * Provider of ambient atmospheric density and composition by geometric altitude
 * above a body surface. Used by wings (lift/drag), engines (combustion,
 * specific impulse), and life support (O2/CO2/H2O partial pressures).
 * Defaults to the SolarSystem atmospheric columns;
 * ChemMod may override with real multi-layer density and live GasField composition.
 */
@FunctionalInterface
public interface AmbientGasProvider {
    /** Default provider: SolarSystem atmospheric columns. */
    AmbientGasProvider DEFAULT = (bodyId, altitudeMeters) -> SolarSystem.atmosphereOf(
            SolarSystem.body(bodyId)).densityKgPerM3(altitudeMeters);

    /** Atmospheric density at geometric altitude above the body surface, kg/m³. */
    double densityKgPerM3(String bodyId, double geometricAltitudeMeters);

    /** Gas volume fractions at altitude. Default: Earth sea-level composition. */
    default AmbientComposition composition(String bodyId, double geometricAltitudeMeters) {
        return AmbientComposition.earthSeaLevel();
    }
}
