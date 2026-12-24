# Hyperion

Hyperion — форк [Nvidium](https://github.com/MCRcortex/nvidium), объединяющий
GPU-рендер террейна с оптимизациями MoreFPS, Lithium и другими портами.

## Требования

- Minecraft **1.21 / 1.21.1**
- Java **21**
- Fabric Loader **0.15+**
- Sodium **0.6.13** — только на клиенте; для dedicated server не требуется

GPU-рендер доступен только после проверки поддерживаемых OpenGL-расширений.
На неподдерживаемом GPU он отключается, а оптимизации Frame Boost остаются.

## Возможности

- **GPU terrain:** mesh shaders, GPU occlusion culling и sparse/bindless
  буферы при поддержке драйвера.
- **Frame Boost:** budgets и distances для частиц, сущностей и block entities,
  отключение теней, throttle анимаций и async line-of-sight culling.
- **Память и загрузка:** порты FerriteCore и Ksyxis; конфликтующие оригинальные
  моды отключают соответствующий порт автоматически.
- **Быстрый выход:** фоновое сохранение при выходе из одиночного мира (FastQuit).
- **Генерация и UI:** порты Noisium и ImmediatelyFast, встроенный Lithium.

### Аппроксимация генерации

Noise-grid аппроксимация включена по умолчанию: горизонтальная noise-клетка
увеличивается до 4 раз (потолок 16 блоков), вертикальная — вдвое (тоже потолок
16). Дополнительно в том же режиме результат material-правил переиспользуется
на колонках 8×8 на той же высоте Y (вертикальное бандинг поверхности —
трава/земля/камень по глубине — сохраняется точным), а биомы сэмплируются
раз на 4×4×4 квартов вместо каждого кварты по отдельности. Это может
изменять блоки и рельеф, поэтому результат не гарантирует
vanilla-equivalent генерацию, но остаётся близким к ванильной.
На сидированном харнессе (фаза `doCreateBiomes`+`doFill`) пакет даёт
paired median ≈0.44× времени генерации при среднем абсолютном
отклонении поверхности ≈1.7 блока (половина колонок точна).
Тумблер можно переключать на лету в настройках Hyperion (Video Settings → Hyperion);
применяется к 새로 генерируемым чанкам, уже созданные не перестраиваются.
Для полного возврата исходной сетки и точной генерации
укажите JVM-свойство `-Dhyperion.worldgen.disableNoiseGridApproximation=true`
либо Gradle-свойство `-PworldgenNoNoiseGridApproximation` для `runClient`/`runServer`.

Независимо от аппроксимации всегда включены точные (bit-exact) кэши
генерации: 2D-шум сдвигов `ShiftA`/`ShiftB` запоминается по колонке (x, z)
вместо пересчёта на каждый блок, сэмплы климата и поиск биома в R-tree —
по кварту и точке климата, а совпадение jigsaw-блоков при сборке
структур — по паре шаблонов. Попадание в кэш возвращает ровно тот же
результат, что посчитала бы ваниль, поэтому блоки и биомы не меняются
(проверяется сидированным харнесом на паритет); отключаются только
probe-свитчами `-Dhyperion.worldgen.probe.disableClimateCache` /
`-Dhyperion.worldgen.probe.disableShiftNoiseCache` для A/B-замеров.

## Iris

При активном shader pack террейн рисует **Sodium + Iris**, а GPU-рендер
Hyperion отключается. Переключение пакета обрабатывается без перезахода в мир.
Перевод Iris-шейдеров в mesh-pipeline в рантайме сейчас не включён.

## Установка

1. Установите Fabric Loader, Sodium 0.6.13 и JAR Hyperion в `.minecraft/mods/`.
2. Запустите Minecraft и проверьте отчёт `Hyperion capability report` в логе.
3. Настройки доступны во вкладке **Hyperion** в Video Settings Sodium или в
   `config/hyperion-config.json`.

## Сборка

```bash
gradle build
gradle benchmark --args='500000 123456789'
```

`build` собирает мод и запускает тесты. JAR находится в `build/libs/`.
Benchmarks проверяют CPU/allocation regression, а не FPS на GPU.

## Совместимость и тестирование

Матрица runtime-проверок: [docs/RUNTIME_COMPATIBILITY.md](docs/RUNTIME_COMPATIBILITY.md).
Методика измерений: [docs/BENCHMARK.md](docs/BENCHMARK.md).
Успешная CI-сборка не заменяет проверку на реальном клиенте и GPU.

## Лицензия

LGPL-3.0, унаследована от Nvidium. Атрибуция и сведения о портах:
[LICENSE.txt](LICENSE.txt) и [NOTICE](NOTICE).
