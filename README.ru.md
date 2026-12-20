<div align="center">

# ✈️ Aeronautics Plus

**Интеграционный мод авиации, вертолётных систем, космонавтики и физики транспорта для сборки на Minecraft 1.21.1 (NeoForge)**

[![Language: English](https://img.shields.io/badge/Language-English-0969da?style=for-the-badge)](README.md)
[![Язык: Русский](https://img.shields.io/badge/Язык-Русский-2ea44f?style=for-the-badge)](README.ru.md)

[![GitHub Release](https://img.shields.io/github/v/release/antonovichkorp1985-maker/aeronautics-plus?style=flat-square&color=blue)](https://github.com/antonovichkorp1985-maker/aeronautics-plus/releases/latest)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1%20NeoForge-orange?style=flat-square)](https://neoforged.net/)
[![Discord](https://img.shields.io/badge/Discord-Сообщество-5865F2?style=flat-square&logo=discord&logoColor=white)](https://discord.gg/8aaGuc8gt8)
[![X](https://img.shields.io/badge/X-@leonid__vol32981-000000?style=flat-square&logo=x&logoColor=white)](https://x.com/leonid_vol32981)
[![YouTube](https://img.shields.io/badge/YouTube-ChemistryCat-FF0000?style=flat-square&logo=youtube&logoColor=white)](https://www.youtube.com/@chemistrycat08414)

*Автор: **ChemistryCat** · Mod ID: `aeronauticsplus` · Стабильный релиз: **v0.2.1** (активная разработка `v0.2.2-test`)*

</div>

---

## О моде и роли в архитектуре сборки

**Aeronautics Plus** — мод совместимости и интеграции физических транспортных систем для **Minecraft 1.21.1 / NeoForge / Java 21**. Он опирается на **Create Aeronautics** и **Sable** как физический фундамент и служит **связующим слоем для авиации, вертолётов, ракет и надводного/подводного транспорта** в целевой сборке, не дублируя химию, материалы и физические законы мода **Fundamental Science (`chemmod`)**.

- Все опциональные интеграции (**TerraFirmaCraft 4.2.11+**, **Create Propulsion / More Propulsion**, **Create Deep Seas**) строго изолированы и не создают жёстких зависимостей.
- Действующая техническая документация собрана в [`docs/README.md`](docs/README.md), контракт совместимости — в [`docs/architecture/COMPATIBILITY_LAYER.md`](docs/architecture/COMPATIBILITY_LAYER.md).

---

## Ключевые возможности и направления разработки

- **Нативные узлы Create Aeronautics / Sable:** части строятся на публичных классах `BasePropellerBlock` / `BasePropellerBlockEntity`, `PropellerActorBehaviour` и гиро-подшипнике с наклоном вектора тяги — полная совместимость с валами Create, гаечным ключом, пондерами и физикой Sable.
- **Приоритет — вертолётные системы:**
  - несущий винт с мачтой, втулкой, автоматом перекоса и тягами изменения шага;
  - рулевой винт, соосная схема с двумя независимыми Flywheel-роторами и тандемная схема;
  - управление общим и циклическим шагом через Create Aeronautics / Sable.
- **Авиационные винты и кинетический переходник (`v0.2.1`):**
  - 10 винтов (2/3/4 лопасти) с survival-рецептами, таблицами добычи, плавным вращением и расширяемыми тегами `aeronauticsplus:blade_materials/*` для совместимости с TerraFirmaCraft;
  - `Переходник вала винта` — настоящий кинетический блок, стыкующий вал Create с тонкой осью винта (переворачивается гаечным ключом).
- **Космос и орбитальные манёвры (`v0.2.2-test`):**
  - серверно-подтверждаемое исполнение манёвров на `ORBIT_MAP`, защита от повторного `burnId`, проверки старта `FlightLoop` и синхронизация клиентского экрана миссии.

---

## Инженерно-научная база (`docs/references/`)

В репозитории собраны полные учебно-инженерные справочники проекта:
- [`INTEGRATED_SCIENCE_CURRICULUM_RU.md`](docs/references/INTEGRATED_SCIENCE_CURRICULUM_RU.md) — единый порядок изучения наук;
- [`SCIENCE_COVERAGE_MAP_RU.md`](docs/references/SCIENCE_COVERAGE_MAP_RU.md) — карта научного покрытия и зависимостей;
- [`MATHEMATICS_STUDY_GUIDE_RU.md`](docs/references/MATHEMATICS_STUDY_GUIDE_RU.md), [`REALISM_STUDY_GUIDE_RU.md`](docs/references/REALISM_STUDY_GUIDE_RU.md), [`CHEMISTRY_MOD_STUDY_GUIDE_RU.md`](docs/references/CHEMISTRY_MOD_STUDY_GUIDE_RU.md), [`INTERFACIAL_TRANSPORT_ENERGY_STUDY_GUIDE_RU.md`](docs/references/INTERFACIAL_TRANSPORT_ENERGY_STUDY_GUIDE_RU.md), [`MEASUREMENT_SYSTEMS_RELIABILITY_STUDY_GUIDE_RU.md`](docs/references/MEASUREMENT_SYSTEMS_RELIABILITY_STUDY_GUIDE_RU.md) и [`EARTH_MATERIALS_ENVIRONMENT_STUDY_GUIDE_RU.md`](docs/references/EARTH_MATERIALS_ENVIRONMENT_STUDY_GUIDE_RU.md).

---

## Установка и проверка

1. Установи **Minecraft 1.21.1** с **NeoForge 21.1+**, **Create** и **Create Aeronautics / Sable**.
2. Скачай `v0.2.1` (или актуальный тестовый билд) из [GitHub Releases](https://github.com/antonovichkorp1985-maker/aeronautics-plus/releases) и положи в папку `mods/`.
3. Проверка в игре:
   - `/give @s aeronauticsplus:propeller_shaft_adapter`
   - `/give @s aeronauticsplus:aluminum_three_blade_propeller`
   - Цепочка привода: `вал Create → толстая сторона переходника → тонкая сторона → винт` (щелчок гаечным ключом по торцу меняет ориентацию).

---

## Сборка из исходников

Требуется **JDK 21** и Gradle 8.9:

```bash
./gradlew build
python3 scripts/validate_resources.py
```
