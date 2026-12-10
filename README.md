# Aeronautics Plus

**Aeronautics Plus** is a modpack-specific compatibility and integration mod for Minecraft 1.21.1 / NeoForge / Java 21. It uses Create Aeronautics as one of its physical foundations, but its primary purpose is to make the technology, vehicle, physics, and progression mods in the target custom modpack work together coherently. It is not intended to be a standalone general-purpose aviation mod; its feature set is designed around the modpack’s curated combination of mods and configuration.

## Дискорд

Обсуждение, поддержка и анонсы: https://discord.gg/8aaGuc8gt8

Действующие технические и научные документы собраны в
[`docs/README.md`](docs/README.md); заменённые спецификации и датированные отчёты
находятся отдельно в `docs/archive/`.

## Роль в архитектуре сборки

Aeronautics Plus is developed for inclusion in the project’s custom modpack, not as a standalone content expansion. The pack combines Create Aeronautics and Sable with a large science/industry foundation, vehicle and propulsion mods, and carefully scoped compatibility bridges (including KubeJS-based pack integrations). **Aeronautics Plus is the glue layer for physical vehicle systems**: it connects compatible APIs and data, fills specific integration gaps, and keeps propulsion, rotors, aerodynamics, and vessel behavior consistent across the pack. It must not duplicate the science mod’s authoritative chemistry, materials, energy systems, or progression. Optional integrations remain isolated so absent mods do not become hard dependencies. Подробный контракт и план TerraFirmaCraft:
[`docs/architecture/COMPATIBILITY_LAYER.md`](docs/architecture/COMPATIBILITY_LAYER.md).

## Почему аддон, а не «своё»
Части Create Aeronautics строятся на публичных (MIT) классах: `BasePropellerBlock` / `BasePropellerBlockEntity` (Sable-API `BlockEntityPropeller`) + `PropellerActorBehaviour` (тяга на корабле) + гиро-подшипник с наклоном вектора тяги (`setTilt/setStrictTilt` — основа вертолётного управления). Мы наследуем их же базовые классы — наши части автоматически дружат с подшипниками, гаечным ключом, пондерами и физикой Sable.

## Project direction

The implementation is organized around the target modpack’s integration needs rather than a standalone aircraft feature roadmap. Existing propellers and adapters are an initial, testable integration layer. The wider development direction is to make aircraft, rotorcraft, rockets, and other physical vehicles cooperate with the pack’s chosen systems without re-implementing features already owned by Create Aeronautics, propulsion mods, or the science mod. Each optional integration must be tested both with and without its target mod, then in the actual pack configuration.

## Приоритет: вертолётные системы без ненужного дублирования

Обычные самолётные винты уже есть в базовой Create Aeronautics, а More Propulsion
закрывает реактивные, турбореактивные и турбовентиляторные силовые установки. Поэтому
существующие винты Aeronautics Plus сохраняются и могут дополнять базовые по размеру и
характеристикам, но главная новая ветка аддона — **вертолётные системы**:

- несущий винт с мачтой, втулкой, автоматом перекоса и тягами изменения шага;
- отдельный рулевой винт;
- соосная пара винтов противоположного вращения;
- тандемная схема из двух синхронизированных несущих модулей;
- управление общим и циклическим шагом через возможности Create Aeronautics/Sable.

Для соосной схемы недостаточно одной статической OBJ-модели: верхний и нижний роторы
должны вращаться независимо. API Create Aeronautics 1.3.2 проверен: один block entity
может держать два отдельных Flywheel instance с противоположными углами. Текущие
требования находятся в
[`docs/architecture/MICRO_ASSEMBLED_ROTOR.md`](docs/architecture/MICRO_ASSEMBLED_ROTOR.md)
и [`docs/modeling/HELICOPTER_ROTOR_BLENDER_SPEC.md`](docs/modeling/HELICOPTER_ROTOR_BLENDER_SPEC.md),
а генератор шаблона — в `scripts/blender/`. Ранний моноблочный proof перенесён в архив
и не является заданием на реализацию. Игровой узел будет зарегистрирован после проверки
экспортированных partial models. Существующие самолётные винты v0.2.x пока сохраняются
ради совместимости и не удаляются без отдельного решения.

## Исследовательская ветка: надводные и подводные аппараты

В последнем синхронизированном аудите 207 JAR специализированного аддона подводной
физики ещё не было. Пользователь уже установил Create Deep Seas локально; его JAR пока
не появился в Drive-папке `mods`, но RU-pack v0.11-test заранее закрывает официальный
каталог 2.2.4 полностью. Установленный Big Water изменяет только масштаб и повторяемость
текстур жидкостей — плавучесть, затопление, балласт и давление он не рассчитывает.

1. **Create Deep Seas** — подлодки, балласт, плавучесть, глубинное давление и подводные винты;
2. **Create: High Seas** — объёмная плавучесть и затопление надводных кораблей;
3. **Aero Ship Buoyancy** — облегчённая плавучесть по контакту корпуса с водой без полной
   симуляции жидкости.

Эти решения частично перекрываются, поэтому их нельзя добавлять все одновременно без
изолированного теста совместимости с Create Aeronautics 1.3.2, Sable и текущей сборкой.
Если готовый аддон работает стабильно, Aeronautics Plus должен добавлять совместимые
гребные винты, рули глубины и крепления, а не копировать его балластную физику.

## Инженерная база реализма

Начинать следует с
[`docs/references/INTEGRATED_SCIENCE_CURRICULUM_RU.md`](docs/references/INTEGRATED_SCIENCE_CURRICULUM_RU.md) —
это единая точка входа с prerequisites, последовательностью общего ядра, параллельными
физико-химическими связками, отраслевыми ветвями и gates готовности. В конце программы
находится объединённый каталог источников всех дисциплин. Каждый предметный справочник
сохраняет собственные подробные разделы, рабочее оглавление и полный список использованных
источников.

Математический фундамент вынесен в отдельный обязательный маршрут:
[`docs/references/MATHEMATICS_STUDY_GUIDE_RU.md`](docs/references/MATHEMATICS_STUDY_GUIDE_RU.md).
Он охватывает путь от алгебры и тригонометрии до анализа, линейной алгебры, ОДУ/PDE,
вероятности, численных методов, оптимизации, тензоров и вариационных методов.

Полный русскоязычный маршрут изучения механики, термодинамики, гидро- и аэродинамики,
самолётов, вертолётов, соосных роторов, судов и подлодок находится в
[`docs/references/REALISM_STUDY_GUIDE_RU.md`](docs/references/REALISM_STUDY_GUIDE_RU.md).
Там же зафиксированы проверочные стандарты, расчётные инструменты, лестница точности,
формулы первого этапа и матрица источников для игровых механик.

Отдельный маршрут по общей, органической, физической и квантовой химии, полимерам,
материаловедению, металлургии, химической технологии, электрохимии и безопасной мирной
ядерной энергетике находится в
[`docs/references/CHEMISTRY_MOD_STUDY_GUIDE_RU.md`](docs/references/CHEMISTRY_MOD_STUDY_GUIDE_RU.md).
Он включает русские и международные книги, официальные базы данных, формулы,
практические проекты, отдельные ветви нефтехимии/нефтепереработки, coordination/
organometallic, photo/supramolecular, nano/computational chemistry и матрицу интеграции с
уже установленными индустриальными модами.

Оставшиеся важные междисциплинарные области добавлены в три связанных маршрута:

- [`docs/references/MEASUREMENT_SYSTEMS_RELIABILITY_STUDY_GUIDE_RU.md`](docs/references/MEASUREMENT_SYSTEMS_RELIABILITY_STUDY_GUIDE_RU.md) — метрология, DSP, V&V/UQ,
  systems/process engineering, надёжность, manufacturing и human factors;
- [`docs/references/INTERFACIAL_TRANSPORT_ENERGY_STUDY_GUIDE_RU.md`](docs/references/INTERFACIAL_TRANSPORT_ENERGY_STUDY_GUIDE_RU.md) — поверхности, коллоиды, rheology,
  многофазность, tribology, combustion, acoustics, plasma, vacuum и cryogenics;
- [`docs/references/EARTH_MATERIALS_ENVIRONMENT_STUDY_GUIDE_RU.md`](docs/references/EARTH_MATERIALS_ENVIRONMENT_STUDY_GUIDE_RU.md) — науки о Земле, добыча/обогащение,
  ceramics/glass/cement, электронные материалы, optics, water/environment и LCA.

Общий аудит научного покрытия, приоритетов и зависимостей:
[`docs/references/SCIENCE_COVERAGE_MAP_RU.md`](docs/references/SCIENCE_COVERAGE_MAP_RU.md).
Карта отвечает на вопрос «что покрыто и где остаётся риск», а единая программа — «что
учить дальше». Карта отделяет обязательное глубокое ядро от отраслевых и справочных
областей и задаёт критерии готовности научной механики к реализации.

## Реактивная тяга и дубли

Create Propulsion: Simulated и More Propulsion уже закрывают полноценные реактивные двигатели/сопла. Поэтому Aeronautics Plus **не должен заново добавлять те же сопла как отдельную параллельную ветку**. Наша зона, если она понадобится: крепления, мотогондолы, управляющие поверхности, KubeJS/TFMG fuel shim и совместимость этих двигателей с конструкциями Create Aeronautics.

## Текущее состояние

- Стабильный релиз: **v0.2.1** — рецепты и таблицы добычи для всех 10 винтов, проверки целостности ресурсов и первое обновление моделей.
- Последний найденный публичный GitHub-пререлиз: **v0.2.2-test.118**. Его прикреплённый JAR назван `aeronauticsplus-0.2.2-test.117.jar`, то есть tag и имя файла не совпадают; проверьте артефакт перед распространением.
- Текущая разработка после `.119` добавила Stage 4C.1: серверно-подтверждаемое исполнение одиночного burn на ORBIT_MAP, защиту от повторного `burnId`, сохранение ревизии состояния и подтверждение результата клиентскому экрану миссии. Также добавлены проверки FlightLoop liftoff и очистка SeatEntity после старта. Эти изменения ещё не опубликованы отдельным GitHub-релизом.
- В разработке: расширение планирования/исполнения манёвров за пределы одиночного burn, интеграционные и ручные игровые проверки физики и UI в целевой сборке, балансировка и завершение модпак-специфичных мостов. Межпланетные перелёты пока не реализованы; новый development-код не следует считать проверенным только потому, что CI проходит.
- Начат модульный слой совместимости TerraFirmaCraft 4.2.11: optional-обнаружение и расширяемые теги материалов без жёсткой зависимости от TFC API.
- Новые модели используют отдельные задний вал, ступицу и обтекатель; 2/3/4-лопастные варианты имеют точную симметричную геометрию.
- `Переходник вала винта` — настоящий кинетический блок: толстый вход совпадает с валом Create, узкий выход подходит к винту, RPM передаётся по общей оси, а сама муфта вращается вместе с сетью.
- Вращаемая OBJ-модель отрисовывается block entity renderer по сглаженному кинетическому углу Create; chunk-модель содержит только текстуру частиц и не оставляет неподвижный дубликат лопастей.
- У всех винтов отключено отсечение как у полного куба, чтобы их геометрия не скрывала грани соседних блоков.
- Тяга и воздушный поток линейно зависят от фактических RPM вала. Коэффициенты приведены к единицам Create Aeronautics и больше не должны насыщать Sable уже на минимальной скорости.
- Числа тяги/airflow/radius остаются стартовыми и требуют окончательной балансировки в тестовом мире.

Все винты и переходник доступны в творческой вкладке Aeronautics Plus. Рецепты винтов используют расширяемые теги `aeronauticsplus:blade_materials/*`, которые сейчас делегируют древесину и металлы стандартным `minecraft:*`/`c:*` tags. Это позволяет TerraFirmaCraft и другим интеграциям добавлять материалы без замены рецептов и без жёсткой зависимости. Материал лопастей располагается вокруг `create:shaft`; переходник собирается из `create:shaft` и двух `create:andesite_alloy`.

## Проверка установки

1. В списке модов должна быть строка `Aeronautics Plus <версия> (aeronauticsplus)`; в `latest.log` — сообщение `Aeronautics Plus registry ready: 11 items`.
2. В мире с командами проверить реестр напрямую:
   - `/give @s aeronauticsplus:propeller_shaft_adapter`
   - `/give @s aeronauticsplus:prototype_propeller`
   - `/give @s aeronauticsplus:aluminum_three_blade_propeller`
3. В творческом поиске искать `авиационный`, `винт` или `переходник`; отдельная вкладка называется **Aeronautics Plus** и имеет иконку алюминиевого трёхлопастного винта. Моды-организаторы вкладок могут перенести её на другую страницу.
4. В EMI выбрать боковую страницу **Index**, а не **Craftables**, и искать `@aeronauticsplus`. Обычный поиск `Aeronautics Plus` не работает, если в EMI отключён поиск по имени мода.
5. Рекомендуемая цепочка привода: `вал Create → толстая сторона переходника → тонкая сторона → авиационный винт`. При установке на вал переходник сам направляет узкую сторону наружу; щелчок гаечным ключом по торцу меняет стороны местами.
6. При переключении источника между 16, 64 и 256 RPM переходник и винт должны ускоряться синхронно, а показание тяги в инженерных очках — расти приблизительно в отношении 1:4:16 после короткого сглаживания.

Важно: устаревший v0.2.0 не содержит survival-рецептов и loot tables, поэтому его предметы отсутствуют на странице EMI **Craftables**. Используйте v0.2.1 или новее.

## Сборка
GitHub Actions собирает jar автоматически на каждый push (вкладка **Actions** → артефакт `aeronauticsplus-jars`).
Локально: `gradle build` (JDK 21, Gradle 8.9).
Проверка ресурсов без запуска Minecraft: `python3 scripts/validate_resources.py`.
Проверка оглавлений, anchors, относительных ссылок и научных каталогов:
`python3 scripts/validate_science_docs.py`. После изменения структуры или источников
справочников выполнить `python3 scripts/update_science_docs_navigation.py`, затем validator.
Исходные триангулированные OBJ-модели и 32×32-текстуры винтов воспроизводимо генерируются командой `python3 scripts/generate_propeller_models.py`; сторонние ассеты не используются.
## Лицензии

- Код — Apache-2.0. См. `LICENSE`, `NOTICE`, `THIRD_PARTY_NOTICES.md`.
- Текстуры/модели/звуки — свои собственные. Ассеты Create Aeronautics и Valkyrien Warium — All Rights Reserved: не копируются и не воспроизводятся.
