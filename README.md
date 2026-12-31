<div align="center">

# 🚀 Aeronautics Plus

**First-principles aerospace, 3D aerodynamics, high-altitude Voxel LOD, and 1:1 planetary world architecture for Minecraft 1.21.1 (NeoForge)**

[![Language: English](https://img.shields.io/badge/Language-English-2ea44f?style=for-the-badge)](README.md)
[![Язык: Русский](https://img.shields.io/badge/Язык-Русский-0969da?style=for-the-badge)](README.ru.md)

[![CurseForge](https://img.shields.io/badge/CurseForge-Aeronautics%20Plus-f16436?style=flat-square&logo=curseforge)](https://www.curseforge.com/minecraft/mc-mods/aeronautics-plus)
[![GitHub Release](https://img.shields.io/github/v/release/antonovichkorp1985-maker/aeronautics-plus?style=flat-square&color=blue)](https://github.com/antonovichkorp1985-maker/aeronautics-plus/releases/latest)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1%20NeoForge-orange?style=flat-square)](https://neoforged.net/)
[![Discord](https://img.shields.io/badge/Discord-Join%20Community-5865F2?style=flat-square&logo=discord&logoColor=white)](https://discord.gg/8aaGuc8gt8)
[![X](https://img.shields.io/badge/X-@leonid__vol32981-000000?style=flat-square&logo=x&logoColor=white)](https://x.com/leonid_vol32981)
[![YouTube](https://img.shields.io/badge/YouTube-ChemistryCat-FF0000?style=flat-square&logo=youtube&logoColor=white)](https://www.youtube.com/@chemistrycat08414)

*Author: **ChemistryCat** · Mod ID: `aeronauticsplus` · Current Release: **v0.2.4***

</div>

---

## What Is Aeronautics Plus?

**Aeronautics Plus** is the aerospace, astrophysics, and planetary-scale world engine being built as a core pillar of our upcoming **hardcore realistic science & engineering modpack** for Minecraft 1.21.1 (NeoForge) — engineered from day one to work together with **Fundamental Science**, **Create**, **Create Aeronautics**, **Sable**, and **TerraFirmaCraft**.

- **No lookup tables or "magic" machines** — lift, wave drag, wing sweep, sonic booms, orbital trajectories, and planetary relief emerge from fundamental physical laws rather than hardcoded per-part or per-planet tables. You get the laws of physics and modular components; you engineer the aircraft, rockets, and orbital stations yourself.
- **Built as a unified scientific ecosystem** — Aeronautics Plus never duplicates the chemistry, thermodynamics, gas dynamics, or tectonic plate physics of **Fundamental Science**; instead, it bridges directly into Fundamental Science's aerothermal, atmospheric, and tectonic engines so flight, reentry, and planetary geology stay 100% consistent.
- **No fantasy shortcuts** — built for a realistic planetary universe where travel happens by engineering aircraft and spacecraft, not magic portals.

---

## Why We Built Our Own Voxel LOD & High-Speed Horizon Engine

Standard Minecraft chunk loading collapses the moment you build a supersonic aircraft or rocket:
- At **Mach 3 (~1,000 m/s)** you cross ~65 chunks every second — vanilla circular chunk generation and full-height chunk columns freeze the server and exhaust RAM.
- At high altitudes (1 km to 10+ km), vanilla's 2 km frustum and 384-block height limit hide the horizon and cut off mountain ranges completely.

**Aeronautics Plus solves this at the engine level:**
- **Seamless Vanilla-to-Horizon Voxel LOD:** Renders distant oceans, islands, and mountain ranges smoothly all the way to the horizon (180 km LOD frustum) right alongside **Sodium 0.8**, **Iris 1.8**, and **TerraFirmaCraft** — without requiring Distant Horizons.
- **Altitude & Speed Adaptive Streaming:** Automatically scales detail (`LOD 3` through `LOD 8`), prioritizes a predictive kinematic flight corridor ahead of fast aircraft while keeping 360° coverage for balloons/airships, and disables redundant distant vanilla chunk loading at high altitude and supersonic speeds.
- **Strictly Bounded RAM & VRAM:** Coalescing async mesh queue with pre-allocation back-pressure (`48 MiB` ready + in-flight cap, `256 MiB` VRAM eviction budget) and live `/aplod status` per-tier diagnostics.

---

## Core Systems (`v0.2.4`)

### ✈️ First-Principles 3D Aerodynamics & Flight Dynamics
- **Fundamental Science Aerothermal Bridge:** Directly queries Fundamental Science's `SupersonicAerothermodynamicsEngine` for speed of sound, shock heating, and aerothermal flight conditions.
- **Wing Sweep & Aeroelasticity:** Normal Mach (`M * cos(sweep)`), forward vs. swept-back stall progression, aileron authority, and torsional divergence with thermal softening.
- **Transonic Area Rule & Sonic Boom:** Whitcomb / Sears–Haack wave drag computed from arbitrary longitudinal cross-section area profiles `A(x)` and Whitham ground sonic boom overpressure.
- **Propulsion Compressibility & Hypersonics:** Helical propeller tip-Mach wave drag crisis, hypersonic wedge-fin yaw stability, and dynamic-pressure blending between aerodynamic surfaces and RCS.
- **Flight Control & Arrestor Dynamics:** Static margin, closed-loop angle-of-attack / G-limited pitch control, and kinetic-energy arrestor cable deceleration with tension limits.

### 🌌 Astrophysics, Cosmology & Free-Build Rocketry
- **Cosmology & Relativity:** FLRW cosmology (Hubble sphere, comoving/angular-diameter/luminosity distances, horizons), special & general relativity (Lorentz factor, relativistic Tsiolkovsky equation, Schwarzschild & Kerr horizons, gravitational redshift), and stellar/planetary radiative equilibrium.
- **4th-Order Symplectic N-Body Propagator:** Multi-body orbital mechanics with J2 oblateness and 1PN relativistic corrections.
- **Free-Build Rockets & Aircraft Propellers:** Multi-stage rockets compiled from modular tanks, engines, jettisonable payload fairings, crew habitats, RCS, control-moment gyros, and solar panels, plus large Create Aeronautics aircraft propellers.

---

## Active Roadmap: True 1:1 Scale Planetary Generation & Cubic Chunks

We are actively building the next architectural leap for the modpack:
- **1:1 Planetary Relief from Geophysics:** Generating full-scale planets (`1 block = 1 meter`, 40,075 km equatorial circumference for Earth-like worlds) directly from **Fundamental Science's tectonic plate engine**, Airy crustal isostasy, subduction trenches down to `-11 km`, and orogenic mountain belts up to `+8.85 km` — parameterized by any planet's radius, gravity, and crust/mantle densities.
- **16×16×16 Sparse Cubic Chunks:** Replacing RAM-heavy full-height vanilla chunk columns with 32-bit vertical `16×16×16` cubic sections (zero-allocation uniform air/ocean/crust storage) to break vanilla's `-2048..+2047` height ceiling and `±30M` border limit.
- **Realistic Universe Rules:** Disabling fantasy vanilla dimensions (The Nether & The End) along with ruined portals and End-portal strongholds so progression stays grounded in real aerospace engineering.

---

## Requirements & Compatibility

- **Minecraft:** 1.21.1
- **Mod Loader:** NeoForge 21.1.251+ (Java 21)
- **Required:** Create 6.0.10+, Create Aeronautics 1.3.2+ (and Sable 2.0.5+)
- **Designed to Pair With:** Fundamental Science, TerraFirmaCraft, Sodium 0.8+, Iris 1.8+
- **Environment:** Client & Server

---

## License

Licensed under the **Apache License 2.0**. See [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). All mod assets are original.
