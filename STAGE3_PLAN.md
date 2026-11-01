# Stage 3 Plan

Three possible directions for future development. Choose one. Do not implement all three.

## A) Docking
- **Files**: `space/core/DockingNode.java`, `space/core/DockingPort.java`, `space/core/SoftCapture.java`, `space/core/HardCapture.java`
- **Formulae**: Rigid body transformation alignment, capture force threshold, torque damping
- **Acceptance**: Two vessels can dock, soft capture absorbs relative velocity, hard capture rigidly links vessels, fuel transfer works between linked vessels
- **Estimate**: 5 steps

## B) Crew & Life Support
- **Files**: `space/core/LifeSupportSystem.java`, `space/core/Consumables.java`, `space/core/CrewStationSlice.java`
- **Formulae**: O2 consumption per EVA/hour, CO2 scrubber capacity, H2O generation rate, per-person resource budget
- **Acceptance**: Crew survives if O2 > 0, CO2 < threshold, H2O < tank capacity; failure occurs when any resource depletes; expansion of `CrewStageSlice` adds `maxCrew` field
- **Estimate**: 4 steps

## C) Polishing 2.3: Gimbal & Throttle
- **Files**: `space/core/EngineGimbal.java`, `space/core/EngineThrottle.java`, `data/Isp tables.json`
- **Formulae**: Thrust vectoring angle, Isp vs altitude lookup, throttle curve `F = F_max * throttle`, vacuum Isp vs sea-level Isp
- **Acceptance**: Gimbal adjusts engine thrust direction within angle limits; throttle scales thrust and fuel flow; height curve and crossover tests pass
- **Estimate**: 3 steps

---
**Last line: WAITING FOR OWNER CHOICE**