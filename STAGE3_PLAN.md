> **Статус на `.119`:** по текущему журналу ветки 3A (стыковка), 3C (кардан/дроссель/Isp) и 3B (экипаж/жизнеобеспечение) реализованы и имеют CI-тесты. Это не заменяет ручной проверки в игре и runtime-проверки ChemMod. Исходный план и критерии ниже оставлены как проектная история.

# Stage 3 Plan

Accepted order: 3A → 3C → 3B. This is a queue of stages, not alternatives.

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
3A -> 3C -> 3B (owner choice confirmed)

3A — ДОКСОВКА (5 шагов):
1. Блок docking_port: активный и пассивный, ось из направления блока, диаметр 1x1 м под наши составные детали.
2. Мягкий захват: конус, допуск по углу и смещению, гашение относительной скорости, расход рабочего тела
   считается по реальной тяге из 2.3.
3. Жёсткий захват: связка двух VesselState в один состав без телепорта блоков, сохранение импульса
   обратной формулой к separateActiveStage(), передача топлива, газов и власти между частями.
4. Расстыковка: одноразовый пироразъём, толчок, обломки, замок карты орбит.
5. GameTest-ы: успешный захват, отказ по углу, отказ по скорости, слияние и расстыковка.

3C — ПОЛИРОВКА 2.3 (3 шага):
1. Gimbal: отклонение сопла в двух плоскостях, момент относительно центра масс, пределы и скорость хода.
2. Дроссель: тяга 40-100% с задержкой, влияние на Isp, тест переходного процесса.
3. Таблицы Isp по соплам в JSON (sea и vacuum, разные epsilon), тест высотной кривой и точки кроссовера
   между морским и вакуумным соплом — точку кроссовера печатать одной строкой.

3B — ЭКИПАЖ И ЖИЗНЕОБЕСПЕЧЕНИЕ (4 шага):
1. CrewStageSlice расширяем: O2/CO2/H2O из живого GasField ChemMod через AmbientGasProvider, без ChemMod —
   документированный ISA-фолбэк.
2. Расход на человека в час по массе, регенерация CO2 -> O2 с расходом энергии, отказ по ступеням: предупреждение,
   потеря сознания, гибель.
3. Без экипажа автопилот ограничен, ручное управление недоступно.

После каждого подэтапа отчёт:
=== EVIDENCE STAGE 3x ===
build: BUILD SUCCESSFUL
validators: docs 8/198/930; resources 198 JSON
commit: <short-hash> <subject>
pushed: arena/6d181c5a-aeronautics-plus
files: <N> new / <M> modified
next: <подэтап>
=== END EVIDENCE ===