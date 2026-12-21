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
Experimental-модули и их mixin-записи включены, но `mixin.experimental`
по умолчанию равно `false`; для включения также нужны их dependencies.

Generated resources:

- `assets/lithium/lithium-mixin-config-default.properties` — 150 rules
  (141 stable + 9 experimental);
- `assets/lithium/lithium-mixin-config-dependencies.properties` — dependencies
  между rules.

Files are generated from the upstream configuration specification for this
pinned release. Upstream defaults are preserved, including options that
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
  variant. Generated block writes preserve the vanilla section counters and
  Lithium block-tracking updates without a full section recalculation.
- The Lithium `BitSetDiscreteVoxelShape` storage accessor is named
  `lithium$getStorage`, avoiding a duplicate accessor with Hyperion's
  `BitSetDVSAccess.getStorage()` while preserving both shape-optimization paths.

## Scope and validation

The client with the integrated server is covered by the runtime smoke test.
The dedicated-server smoke test also starts the real server without Sodium and
checks that the server initializer runs with `sodiumLoaded=false` and without
client-only class or mixin failures. The server-safe mixin split is therefore
covered by CI; GPU rendering remains client-only.
Experimental Lithium modules are packaged but disabled by default; enabling
them requires dependency options and runtime validation rather than treating
them as a stable fallback.

CI compiles and tests the integrated source set, then inspects the packaged
JAR for the stable and experimental Lithium classes/resources, mixin configs,
service providers, access-widener directives, and the split shape accessor.
Runtime/FPS validation on a real Minecraft client is still required; a
successful JAR build or artifact check is not a runtime or FPS result.
