<div align="center">

# ✈️ Aeronautics Plus

**Modpack-specific aviation, rotorcraft, aerospace & physical vehicle integration mod for Minecraft 1.21.1 (NeoForge)**

[![Language: English](https://img.shields.io/badge/Language-English-2ea44f?style=for-the-badge)](README.md)
[![Язык: Русский](https://img.shields.io/badge/Язык-Русский-0969da?style=for-the-badge)](README.ru.md)

[![GitHub Release](https://img.shields.io/github/v/release/antonovichkorp1985-maker/aeronautics-plus?style=flat-square&color=blue)](https://github.com/antonovichkorp1985-maker/aeronautics-plus/releases/latest)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1%20NeoForge-orange?style=flat-square)](https://neoforged.net/)
[![Discord](https://img.shields.io/badge/Discord-Join%20Community-5865F2?style=flat-square&logo=discord&logoColor=white)](https://discord.gg/8aaGuc8gt8)
[![X](https://img.shields.io/badge/X-@leonid__vol32981-000000?style=flat-square&logo=x&logoColor=white)](https://x.com/leonid_vol32981)
[![YouTube](https://img.shields.io/badge/YouTube-ChemistryCat-FF0000?style=flat-square&logo=youtube&logoColor=white)](https://www.youtube.com/@chemistrycat08414)

*Author: **ChemistryCat** · Mod ID: `aeronauticsplus` · Stable Release: **v0.2.1** (active dev on `v0.2.2-test`)*

</div>

---

## Overview & Role in the Modpack

**Aeronautics Plus** is a modpack-specific compatibility and vehicle-systems integration mod for **Minecraft 1.21.1 / NeoForge / Java 21**. Built on top of **Create Aeronautics** and **Sable**, it acts as the **glue layer for physical vehicle systems** — connecting aerodynamics, rotorcraft, orbital/aerospace flight, propulsion, and progression mods without duplicating the chemistry, materials, or energy laws owned by **Fundamental Science (`chemmod`)**.

- All optional integrations (such as **TerraFirmaCraft 4.2.11+**, **Create Propulsion / More Propulsion**, and **Create Deep Seas**) remain strictly isolated so absent mods never become hard dependencies.
- Active technical & scientific documentation lives in [`docs/README.md`](docs/README.md); compatibility contracts are in [`docs/architecture/COMPATIBILITY_LAYER.md`](docs/architecture/COMPATIBILITY_LAYER.md).

---

## Key Features & Development Direction

- **Create Aeronautics / Sable Native Parts:** Built directly on `BasePropellerBlock` / `BasePropellerBlockEntity`, `PropellerActorBehaviour`, and gyro-bearing tilt APIs — full compatibility with Create shafts, wrenches, Ponders, and Sable physics.
- **Helicopter & Rotorcraft Priority:**
  - Main rotor assemblies with mast, hub, swashplate, and pitch-control linkages;
  - Dedicated tail rotors, coaxial counter-rotating dual-Flywheel rotors, and tandem rotor configurations;
  - Collective and cyclic pitch control via Create Aeronautics / Sable.
- **Propellers & Kinetic Adapter (`v0.2.1`):**
  - 10 survival-craftable 2/3/4-blade propellers with smooth Flywheel/BER rotation, linear RPM-to-thrust scaling, and extensible `aeronauticsplus:blade_materials/*` tags for TerraFirmaCraft compatibility;
  - Kinetic `Propeller Shaft Adapter` coupling Create shafts to propeller hubs with wrench-reversible orientation.
- **Aerospace / Orbital Flight (`v0.2.2-test`):**
  - Server-authoritative `ORBIT_MAP` maneuver burn execution, replay-safe `burnId` guards, flight-loop liftoff verification, and mission UI feedback.

---

## Engineering & Science Reference Library

This repository also hosts the project's structured Russian-language engineering & science study guides in `docs/references/`:
- [`INTEGRATED_SCIENCE_CURRICULUM_RU.md`](docs/references/INTEGRATED_SCIENCE_CURRICULUM_RU.md) — unified prerequisite-ordered curriculum;
- [`SCIENCE_COVERAGE_MAP_RU.md`](docs/references/SCIENCE_COVERAGE_MAP_RU.md) — domain coverage & dependency audit;
- [`MATHEMATICS_STUDY_GUIDE_RU.md`](docs/references/MATHEMATICS_STUDY_GUIDE_RU.md), [`REALISM_STUDY_GUIDE_RU.md`](docs/references/REALISM_STUDY_GUIDE_RU.md), [`CHEMISTRY_MOD_STUDY_GUIDE_RU.md`](docs/references/CHEMISTRY_MOD_STUDY_GUIDE_RU.md), [`INTERFACIAL_TRANSPORT_ENERGY_STUDY_GUIDE_RU.md`](docs/references/INTERFACIAL_TRANSPORT_ENERGY_STUDY_GUIDE_RU.md), [`MEASUREMENT_SYSTEMS_RELIABILITY_STUDY_GUIDE_RU.md`](docs/references/MEASUREMENT_SYSTEMS_RELIABILITY_STUDY_GUIDE_RU.md), and [`EARTH_MATERIALS_ENVIRONMENT_STUDY_GUIDE_RU.md`](docs/references/EARTH_MATERIALS_ENVIRONMENT_STUDY_GUIDE_RU.md).

---

## Installation & Verification

1. Install **Minecraft 1.21.1** with **NeoForge 21.1+**, **Create**, and **Create Aeronautics / Sable**.
2. Download `v0.2.1` (or latest test build) from [GitHub Releases](https://github.com/antonovichkorp1985-maker/aeronautics-plus/releases) and place it into `mods/`.
3. Verify in-game:
   - `/give @s aeronauticsplus:propeller_shaft_adapter`
   - `/give @s aeronauticsplus:aluminum_three_blade_propeller`
   - Recommended drive chain: `Create Shaft → wide side of Adapter → narrow side → Propeller` (right-click end face with a Wrench to flip).

---

## Building from Source

Requires **JDK 21** and Gradle 8.9:

```bash
./gradlew build
python3 scripts/validate_resources.py
```
