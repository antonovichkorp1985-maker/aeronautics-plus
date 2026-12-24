# Aeronautics Plus — CurseForge Description

> Ready-to-paste description for CurseForge (Markdown / HTML-friendly). Includes English (primary) and Russian sections.

---

## English

# Aeronautics Plus

**Aeronautics Plus** is an aviation, aerospace, and cross-mod integration addon for **Minecraft 1.21.1 (NeoForge)** built on **Create**, **Create Aeronautics**, and **Sable**.

Designed as the physical vehicle and propulsion glue layer for engineering modpacks, Aeronautics Plus extends Create Aeronautics with aircraft propellers, kinetic drive adapters, helicopter rotor systems, and a full-featured rocket & orbital flight framework — while keeping optional integrations cleanly isolated.

### Key Features
- **Aircraft Propellers & Kinetic Drive**
  - 10 aircraft propellers (2-, 3-, and 4-blade variants across wood, iron, aluminum, and steel) plus a prototype propeller.
  - **Propeller Shaft Adapter**: a true kinetic Create block that bridges standard Create shafts to aircraft propellers with linear RPM-to-thrust scaling and wrench-reversible orientation.
  - Custom triangulated OBJ models with smooth Create kinetic rotation rendering.
- **Helicopter & Coaxial Rotor Systems (In Development)**
  - Dedicated helicopter rotor and blade blocks with coaxial counter-rotating kinematics designed around Create Aeronautics / Sable physics.
- **Rocketry & Orbital Spaceflight**
  - **Vessel Block Compiler**: scans and compiles multi-stage block-built rockets with tanks, engines, fairings, docking ports, payloads, and stage recovery.
  - **Realistic Flight & Orbital Mechanics**: ISA 1976 atmosphere, aerodynamics, nozzle/ISP propulsion math, orbital simulation, patched conics, Hohmann transfers, and server-verified maneuver burns.
  - **Worlds & Destinations**: Moon, Mars, Asteroid Belt, and Orbital Station pocket dimensions.
  - **Flight UI**: Flight HUD, Mission Control screen, Orbit Map, and Build Diagnostics screen.
- **Optional Cross-Mod Integrations (No Hard Dependencies)**
  - **ChemMod** *(optional)*: runtime reflection bridge for real material densities (`BlockMassApi`), atmospheric gas columns (`ChemAtmosphere` / `GasField`), and chemical tanks.
  - **TerraFirmaCraft** *(optional)*: extensible `aeronauticsplus:blade_materials/*` item tags and latitude-aware launch pads.
  - **Create Trains** *(optional)*: rocket/vessel train mounting support.

### Requirements
- **Minecraft**: `1.21.1`
- **Mod Loader**: NeoForge `21.1.251+` (Java 21)
- **Required Mods**:
  - **Create** `6.0.0+`
  - **Create Aeronautics** `1.3.2+` (and **Sable**)
- **Optional Mods**:
  - **ChemMod** `1.0.0+`
  - **TerraFirmaCraft** `4.2.11+`

### Community & Links
- **Discord**: https://discord.gg/8aaGuc8gt8
- **License**: Code is licensed under **Apache-2.0**. All models, textures, and assets are original.

---

## Русский

# Aeronautics Plus

**Aeronautics Plus** — авиационный, ракетно-космический и интеграционный аддон для **Minecraft 1.21.1 (NeoForge)** на базе **Create**, **Create Aeronautics** и **Sable**.

Мод создан как связующий физический слой для инженерных и научных модпаков: он расширяет Create Aeronautics авиационными винтами, кинетическими переходниками, вертолётными системами и полноценным ракетно-орбитальным модулем, сохраняя все сторонние интеграции опциональными.

### Основные возможности
- **Авиационные винты и кинетика**
  - 10 авиационных винтов (2-, 3- и 4-лопастные варианты из дерева, железа, алюминия и стали) + прототип винта.
  - **Переходник вала винта**: полноценный кинетический блок Create, соединяющий обычный вал с авиационным винтом (линейная зависимость тяги от RPM, разворот гаечным ключом).
  - Собственные OBJ-модели со сглаженным кинетическим вращением.
- **Вертолётные и соосные роторы (в разработке)**
  - Блоки несущего винта и лопастей, кинематика соосной схемы на базе физики Create Aeronautics / Sable.
- **Ракетостроение и орбитальные полёты**
  - **Компилятор аппаратов**: сканирование и сборка многоступенчатых блочных ракет с баками, двигателями, обтекателями, стыковочными узлами и возвратом ступеней.
  - **Физика и орбитальная механика**: атмосфера ISA 1976, аэродинамика, расчёт сопел и удельного импульса, орбитальный симулятор, манёвры и серверно-подтверждаемые импульсы.
  - **Миры**: Луна, Марс, пояс астероидов и орбитальные станции.
  - **Интерфейсы полёта**: Flight HUD, экран миссий, карта орбит и диагностика сборки.
- **Опциональные интеграции (без жёстких зависимостей)**
  - **ChemMod** *(опционально)*: runtime-мост через рефлексию для реальной плотности материалов (`BlockMassApi`), атмосферы (`ChemAtmosphere` / `GasField`) и химических баков.
  - **TerraFirmaCraft** *(опционально)*: расширяемые теги материалов лопастей и учёт широты стартовой площадки.
  - **Create Trains** *(опционально)*: транспортировка аппаратов на поездах Create.

### Требования
- **Minecraft**: `1.21.1`
- **Загрузчик**: NeoForge `21.1.251+` (Java 21)
- **Обязательные моды**: **Create** `6.0.0+`, **Create Aeronautics** `1.3.2+` (и **Sable**)
- **Опциональные моды**: **ChemMod** `1.0.0+`, **TerraFirmaCraft** `4.2.11+`

### Сообщество и лицензия
- **Discord**: https://discord.gg/8aaGuc8gt8
- **Лицензия**: Код — **Apache-2.0**. Все текстуры и модели — оригинальные.
