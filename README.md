# Hyperion 🔺 — один мод = все оптимизации

**Hyperion** — «всё в одном»: GPU-driven рендерер террейна поверх Sodium
(форк [Nvidium](https://github.com/MCRcortex/nvidium)) **+ полный набор
ванильных оптимизаций** (перенесены из нашего MoreFPS).

## Слои оптимизаций

### 🟢 Слой 1: GPU-рендер (только NVIDIA Turing+, GTX 16xx / RTX 20xx+)
- **Mesh shaders** (GL_NV_mesh_shader) — геометрия мира генерируется на GPU
- **GPU occlusion culling** — GPU сам решает, что видно (region → section)
- **Один индиректный draw** на весь террейн, CPU почти не участвует в кадре
- **Unified memory / bindless**, sparse-буферы, temporal coherence
- Бенчи оригинила: RD32 **588 → 653 FPS** (+11%), RD64 — кратные выигрыши

### 🟢 Слой 2: Frame Boost (ЛЮБОЙ GPU — работает всегда)
| Оптимизация | По умолчанию |
|---|---|
| Бюджет частиц (фермы, дождь, взрывы) | ≤300 одновременно |
| Частицы дальше камеры не спавнятся | 48 блоков |
| Частицы за спиной камеры не рисуются | ON |
| Сущности дальше не рисуются (игроки не трогаются!) | 96 блоков |
| Выпавшие предметы — отдельная дистанция | 48 блоков |
| Снаряды (стрелы, жемчуг) — отдельная дистанция | 64 блоков |
| Сундуки/знаки/маяки дальше не рисуются | 48 блоков |
| **LOS: закрытые стеной сущности/сундуки не рисуются** (async) | ON, 4–128 блоков |
| Никнеймы дальше не рисуются | 48 блоков |
| Луч маяка дальше не рисуется | 96 блоков |
| Тени сущностей полностью отключены | ON |
| Анимации текстур (вода/лава/огонь) вдвое реже | interval 2 |
| FPS в фоне (Alt-Tab / свёрнуто) | 20 |

## Требования

| Компонент | Значение |
|---|---|
| Minecraft | 1.21 / 1.21.1 |
| Fabric Loader | ≥ 0.15 |
| Sodium | **ровно 0.6.13 на клиенте**; на dedicated server не требуется |
| Java | 21 |
| GPU (для слоя 1) | NVIDIA Turing+ со свежим драйвером |

Без NVIDIA-карты слой 1 молча отключается (в лог — `Hyperion capability report`
с `[ OK ]`/`[MISS]` по каждому расширению), а **слой 2 продолжает работать**.

## Iris шейдеры ✅

Сосуществование с [Iris](https://irisshaders.dev/) реализовано по схеме
апстрима Nvidium + наши доработки:

| Состояние | Что рисует террейн | Boost (слой 2) |
|---|---|---|
| Шейдеры **выключены** | **Hyperion** (GPU mesh-рендер) | работает |
| Шейдеры **включены** | Sodium в пайплайне Iris (шейдеры как обычно) | работает |
| Переключил шейдеры **на лету** | автоперезагрузка пайплайна, **без перезахода** | работает |

- Оценка `IrisApi.isShaderPackInUse()` выполняется при создании мира и каждый
  тик; при смене состояния вызывается ванильный `LevelRenderer.allChanged()`
  (тот же путь, что при перезагрузке ресурс-паков) — Sodium пересобирает
  `RenderSectionManager`, Hyperion заново оценивает Iris и vertex format
- Отказоустойчивость: если API Iris недоступен/сломан, мы консервативно
  считаем шейдеры активными и не мешаем пайплайну Iris
- В GUI Sodium вкладки Hyperion появляется подсказка, пока шейдеры активны
- Полноценный перевод gbuffers-шейдеров на mesh-пайплайн (как в CAUSTIQ /
  LeatherJacket) — отдельный многомесячный проект, у нас такого нет:
  с активным пакетом рисует классический Sodium+Iris

## Память и загрузка ✅ (порты FerriteCore + Ksyxis, оба MIT)

Внутри Hyperion — два порта, которые **автоматически отключаются**, если рядом
стоят оригинальные моды (проверка в `HyperionMixinPlugin`):

**FerriteCore-дедупликация** (память):
- **FastMap**: одна компактная карта соседей на блок вместо отдельной
  таблицы в каждом состоянии (главный вклад FerriteCore)
- **Дедупликация кэшей форм**: общие экземпляры collision/occlusion-форм
  вместо копий в каждом состоянии
- **Сжатие пустых data-component патчей**
- Выигрыш: на ванили-сборке десятки–сотни МБ меньше хипа и реже GC,
  на модпаках — до ~800 МБ (бенч автора: 1792→984 МБ)
- `compact_fast_map: true` в конфиге — ещё компактнее ценой скорости
  (по умолчанию false, как в оригинале)

**Ksyxis-спавн-чанки** (загрузка):
- Спавн-чанки 5×5 больше не грузятся при входе → мир открывается быстрее,
  меньше RAM и фоновых тиков
- ⚠️ **Фермы у спавна перестают тикать** — включи их через
  `/forceload x z` (или выключи опцию: `skip_spawn_chunks: false`)
- Применяется при следующем входе в мир

Конфиг (`config/hyperion-config.json`): `skip_spawn_chunks`, `compact_fast_map`.
Совместимо с настоящими FerriteCore/Ksyxis и ModernFix. Lithium 0.15.4 для
Minecraft 1.21.1 уже встроен в Hyperion как source-port: stable и experimental
модули включены, но experimental package по умолчанию выключен
(`mixin.experimental=false`), как в upstream. Отдельный официальный Lithium,
Canary или Radium устанавливать не нужно и нельзя — они дублируют mixin-пакет.
Настройки Lithium лежат в `config/lithium.properties`. Поддерживаются клиент,
integrated server и dedicated server. На dedicated server GPU-рендер и
client-only mixins не загружаются; Sodium не требуется. CI проверяет startup
отдельного сервера без Sodium.

## Быстрый выход ✅ (порт FastQuit, MIT)



- Выход из одиночного мира **мгновенный**: клиент сразу возвращается на
  титульный экран, а мир дописывается в фоне (приоритет потока настраивается:
  `fast_exit_background_priority`, 0 — не менять)
- При закрытии игры или краше — сохранение **дожидается полностью**,
  данные не теряются
- Сохраняющийся мир виден в списке миров, его можно удалить/переименовать
  (удаление корректно отменяет сохранение); тост «мир сохранён (время)»
  (`fast_exit_toast`)
- Можно грузить новый мир, пока старый сохраняется
  (`fast_exit_allow_multiple_worlds`; некоторые моды конфликтуют — тогда
  принудительно выключается)
- `fast_exit: false` — выключить; при установленном настоящем FastQuit
  порт отключает себя сам

## Генерация чанков ✅ (порт Noisium, LGPL-3.0)

- Прямая запись блок-состояний в палитру при генерации (без лишних
  проверок детектора потоков) — чанки генерируются быстрее при исследовании
- Порядок обхода биомов X→Y→Z → Y→Z→X (кэше-дружелюбнее к палитре)
- Быстрый захват/освобождение секций вокруг генерации (индексный цикл
  вместо HashSet)
- Автоматически отключается при установленном Noisium; со встроенным Lithium
  используется совместимый вариант (пересчёт счётчиков блоков)
- 1:1 паритет с ванильной генерацией (как у оригинала)

## Рендер HUD и текста ✅ (порт ImmediatelyFast, LGPL-3.0-only)

Самый заметный буст в GUI — CPU-bound отрисовка интерфейса:

- **Universal batching** — весь immediate-рендер (сущности, блоки-сущности,
  частицы, HUD) копится в отложенных буферах и рисуется отсортированно
  в конце кадра, а не по одному draw-вызову;
- **HUD batching** — слои GUI группируются по состоянию освещения
  (предметы) и по текстурам; порядок слоёв сохраняется;
- **fast text lookup** — кэширование буферов и шрифтов при рендере текста
  (F3, чат, книги, неймтеги);
- **font atlas resizing** — атлас глифов 256→2048: текст больше не
  переключает текстуры каждые ~10 глифов;
- **map atlas** — до 1024 карт на одной текстуре вместо текстуры на карту;
- **fast buffer upload** — glBufferSubData вместо glBufferData при
  повторных загрузках (отключается на Apple GPU).

Конфиг: `fast_ui`, `fast_ui_hud_batching`, `fast_ui_fast_text_lookup`,
`fast_ui_font_atlas_resizing`, `fast_ui_map_atlas_generation`,
`fast_ui_fast_buffer_upload`, `fast_ui_debug_gl_errors`.

Автоматически отключается целиком, если установлен настоящий
ImmediatelyFast; совместимые ресурс-паки объявляют себя через секцию
метаданных `immediatelyfast` (как у оригинала).

## Компаньоны и JVM-флаги

Внешние companion-моды **не bundled** в этот JAR. Перед добавлением нужно
отдельно проверить лицензию, версию Minecraft и конфликты конфигурации:

| Мод | Что даёт | Текущий статус проверки |
|-----|----------|-------------------------|
| **ModernFix** | старт/загрузка/память на модпаках | LGPL-3.0-or-later; есть теги 1.21.1, конфигурация ещё не проверена |
| **Entity Culling** | асинхронный куллинг сущностей за стенами | custom license с ограничением коммерческой выгоды; bundling не cleared |
| **C2ME** | параллельная генерация/загрузка чанков | смешанная LGPL-3.0-only / All Rights Reserved; совместимый release не подтверждён |
| **Moonrise** | чанк-система из Paper | GPL-3.0; current metadata targets `~26.4` and declares `breaks("c2me", "*")` |

JVM-флаги для запуска (Aikar-style, Java 21):

```
-Xms4G -Xmx4G -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200
-XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC -XX:+AlwaysPreTouch
-XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M
-XX:G1ReservePercent=20 -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4
-XX:InitiatingHeapOccupancyPercent=15 -XX:G1MixedGCLiveThresholdPercent=90
-XX:G1RSetUpdatingPauseTimePercent=5 -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem
-XX:MaxTenuringThreshold=1 -Dusing.aikars.flags=https://mcflags.emc.gs
-Daikars.new.flags=true
```

(для 2–6 ГБ RAM; флаги читает Aikars-совместимый GC-tuning — снижают
микрофризы при генерации и сохранении).

## Установка

1. Fabric Loader для 1.21.1 + Sodium **0.6.13** → `.minecraft/mods/`
2. Положить `hyperion-1.1.0.jar` туда же
3. Настройки: **Sodium → Video Settings → вкладка Hyperion**
   (там и boost-слайдеры, и опции рендера) или правь `config/hyperion-config.json`

## Конфиг: `config/hyperion-config.json`

```json
{
  "boost": {
    "enabled": true,
    "max_particles": 300,
    "particle_distance": 48.0,
    "entity_render_distance": 96.0,
    "block_entity_render_distance": 48.0,
    "animation_interval": 2,
    "disable_entity_shadows": true
  },
  "...": "плюс все опции GPU-рендера (render_fog, async_bfs, ...)"
}
```

Профили: **Максимум FPS** = дефолты · **Сбалансировано** = distances 128/64,
max_particles 600 · **Без изменений картинки** = distances 0, interval 1,
particles 0, shadows false.

## Что мы изменили (наш вклад)

1. Полный ребрендинг Nvidium → Hyperion (id, пакеты, классы, ассеты)
2. **Слияние с MoreFPS**: все ванильные оптимизации теперь внутри Hyperion
   (7 миксинов + секция boost в конфиге + вкладка в GUI Sodium)
3. Диагностика возможностей GPU: построчный отчёт по GL-расширениям + лог GPU
4. Новый билд (Loom 1.8.13, official-маппинги, память под контролем),
   защита от null-конфига, автосоздание конфига с дефолтами при первом запуске

## Сборка

```bash
gradle build     # JDK 21 + интернет, также запускает unit-тесты
gradle benchmark --args='500000 123456789'  # детерминированный CPU-бенчмарк
# jar: build/libs/hyperion-1.1.0.jar
```

Матрица runtime-совместимости и procedura GPU-измерений:
[docs/RUNTIME_COMPATIBILITY.md](docs/RUNTIME_COMPATIBILITY.md) и
[docs/BENCHMARK.md](docs/BENCHMARK.md). Успешная CI-сборка не заменяет проверку
на реальном OpenGL context и замер FPS.

## Лицензия и атрибуция

LGPL-3.0 (унаследовано от Nvidium). Оригинал: **Nvidium**, автор Cortex,
contributors Drouarb — https://github.com/MCRcortex/nvidium.
Boost-оптимизации — из нашего мода MoreFPS (MIT, тот же автор).
См. `LICENSE.txt` и `NOTICE`.
