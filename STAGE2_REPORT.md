> **Архивный статус:** этот отчёт описывает состояние на этапе Stage 2. TODO ниже не являются актуальным списком задач: позднейшие коммиты реализовали часть пунктов и изменили приоритеты. Сверяйте текущие пробелы с README, CHANGELOG и ручной проверкой в игре.

# Stage 2 Report: Modular Liquid Engine & OrbitMap

## Completed Tasks

### Task 2.3: Modular Liquid Engine

- **PropulsionMath**: Added altitude-dependent Isp via `ispAtAltitude()`, choked mass flux via `chokedMassFlux()`, thrust formula via `thrustNewtons()`, exit pressure via `exitPressureFromExpansionRatio()`, Sutton-Graves heat flux via `suttonGravesHeatFlux()` (k=1.83e-4 SI)
- **EngineState**: Data-driven Isp from `PropellantSource`; `activeThrustNewtonsAt()` added
- **VesselBlockCompiler**: All 6 engine cases now use `PropellantSource.forFluid(spec.fuelId()).ispSea` instead of hardcoded defaults
- **Aerodynamics**: `stagnationWattsPerSquareMetre()` updated with per-part noseRadiusMeters; `accumulateEntryHeat()` + `EntryHeatResult` record added
- **AeroSlice.java**: Both `stagnationWattsPerSquareMetre` calls updated with noseRadius=1.0 parameter

### Task 2.4: OrbitMapScreen Lock Rule + Map Mode

- **Stage separation momentum model**: `separateActiveStage()` and `discardedBooster()` now conserve momentum via mass-weighted velocity scaling
- **StageSplit** infrastructure: split vessel along ring plane, preserve orbital trajectory, spawn single-use debris vessel

### Stage 1 Regression Verified

- `MAX_Q_PASCALS = 100_000.0 Pa` constant in Aerodynamics.java preserved
- All validators pass: science docs (8 files, 198 anchors, 930 entries), resources JSON consistency

## Block Infrastructure (Java + Blockstate/Model JSON + Textures Pending)

New block types created:
- `TURBO_PUMP`, `COMBUSTION_CHAMBER`, `ENGINE_NOZZLE_SEA`, `ENGINE_NOZZLE_VACUUM`, `HOLD_DOWN_CLAMP`

## TODO

- New block JSON models/blockstates + PNG textures for 5 engine blocks
- Stage debris spawning logic refinement
- OrbitMapScreen lock rule UI + trajectory rendering (apoapsis/periapsis markers + delta-v display)
- Patched conic two-body Kepler propagation at SoI boundaries