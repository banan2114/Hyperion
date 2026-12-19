# Встроенный Lithium

## Источник и версия

- Upstream: `CaffeineMC/lithium`, tag `mc1.21.1-0.15.4`.
- Исходный commit: `4fe343603cc0108a8125c5fbdfebe4124ea5988b`.
- Версия в метаданных Hyperion: `0.15.4+mc1.21.1`.
- Minecraft: `1.21.1`; Java: `21`.
- Лицензия upstream: LGPL-3.0-only (`LICENSE-lithium.md`).

Исходники common/API/Fabric скопированы в `src/main/java/net/caffeinemc`.
Это не nested JAR и не зависимость от отдельного мод-Lithium.

## Что включено

Портированы stable и experimental common/Fabric mixin-пакеты, их
`package-info` annotations, ServiceLoader-провайдеры и access-widener directives.
Experimental-модули и их mixin-записи не включены.

Generated resources:

- `assets/lithium/lithium-mixin-config-default.properties` — 141 stable rule;
- `assets/lithium/lithium-mixin-config-dependencies.properties` — dependencies
  между оставшимися rules.

Files are generated from the upstream configuration specification for this
pinned release. Upstream defaults are preserved, including stable options that
upstream itself disables by default. User overrides are read from
`config/lithium.properties`.

## Hyperion integration

- `LithiumFabricMod` reads the pinned Lithium version from Hyperion metadata;
  the upstream standalone mod ID is not required.
- `hyperion.accesswidener` contains both Hyperion and Lithium directives.
- Fabric Transfer API is `modCompileOnly`: it is used only when the optional
  module is installed, matching upstream behavior.
- External `lithium`, `canary`, and `radium` mods are declared incompatible to
  prevent duplicate mixin application.
- The existing Hyperion Noisium worldgen fast path uses its Lithium-compatible
  variant, including `recalcBlockCounts()` after direct palette writes.
- The Lithium `BitSetDiscreteVoxelShape` storage accessor is named
  `lithium$getStorage`, avoiding a duplicate accessor with Hyperion's
  `BitSetDVSAccess.getStorage()` while preserving both shape-optimization paths.

## Scope and validation

Supported scope is the Minecraft client with the integrated server. Dedicated
server support is not claimed. Experimental Lithium modules are intentionally
not a fallback or partial compatibility port.

CI compiles and tests the integrated source set, then inspects the packaged
JAR for the stable Lithium classes/resources, filtered mixin configs, service
providers, access-widener directives, and the split shape accessor. Runtime/FPS
validation on a real Minecraft client is still required; a successful JAR build
or artifact check is not a runtime or FPS result.
