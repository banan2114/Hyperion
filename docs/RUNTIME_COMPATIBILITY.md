# Runtime compatibility matrix

This is a validation matrix, not a claim that CI has opened an OpenGL context.
The Gradle `build` job compiles, remaps and packages the mod; runtime and FPS
require a Minecraft client and a real GPU/driver.

| Environment | GPU terrain path | Terrain storage | Required validation |
|---|---|---|---|
| Minecraft 1.21.1, Sodium **0.6.13**, Java 21, Fabric Loader ≥ 0.15 | Available only after the capability check | Sparse when supported | Start world, load chunks, toggle Iris, reload shaders |
| NVIDIA Turing or newer, Windows, current driver | Mesh shaders + bindless indirect + representative fragment test | `ARB_sparse_buffer` when all unified-memory extensions are present | GPU occlusion, temporal coherence on/off, region eviction, 10-minute soak |
| NVIDIA Turing or newer, Linux | GPU path is gated by the same extensions | **Fallback device buffer**; persistent sparse addressing is disabled by `Hyperion` | Fallback memory limit, chunk upload/drain, region eviction |
| AMD/Intel/other GPU | Disabled; Frame Boost remains available | Not used by GPU terrain path | World loads without Hyperion renderer; Boost options still work |
| macOS / OpenGL without required NVIDIA extensions | Disabled | Fallback only where the rest of the renderer supports it | Capability report lists every missing extension; no crash on world exit |
| Dedicated server, Minecraft 1.21.1, Java 21, no Sodium | Not applicable; client renderer and client mixins are not loaded | Lithium common/server optimizations remain available | CI startup reaches `Done`, reports `sodiumLoaded=false`, and checks for client-only class/mixin failures |

## FastUI with Iris

Hyperion FastUI is automatically disabled when Iris is installed. This avoids
loading the FastUI Iris `ShadowRenderer` mixin, whose injection check failed
with Iris 1.8.8 / Sodium 0.6.13, and prevents FastUI initialization from
reflecting Iris's `ImmediateState.isRenderingLevel` as a `BooleanSupplier` when
that field has a `Boolean` type (the reported `Boolean cannot be cast to
BooleanSupplier` failure). The diagnostic is logged once during mixin
selection. Sodium and Iris continue to render normally; this does not disable
Hyperion's independent terrain or DLSS paths. FastUI remains available without
Iris when Sodium is present, `fast_ui=true`, and ImmediatelyFast is absent. The Iris
integration itself is not claimed compatible, and shader packs have not been
fully tested.

| Sodium | Iris | ImmediatelyFast | `fast_ui` | Hyperion FastUI |
|---|---|---|---|---|
| yes | no | no | true | Enabled |
| yes | yes | no | true | Automatically disabled; retain Sodium+Iris |
| yes | either | yes | true | Disabled (ImmediatelyFast is the existing alternative) |
| yes | either | either | false | Disabled by config |
| no | either | either | true | Disabled (FastUI requires Sodium) |

The capability report is printed at startup as `Hyperion capability report`.
Each row must be checked independently: mesh shader, UBO unified memory, VB
unified memory, representative fragment test, sparse buffer, and bindless
multi-draw. A successful JAR build is **not** runtime or FPS validation.

## Manual smoke matrix

1. Start a world and verify chunks appear; inspect the capability report.
2. Turn temporal coherence off and on, rotate the camera, and check for stale
   sections after leaving and re-entering the frustum.
3. Delete and reload chunks around a region to exercise swap-remove and region
   id reuse; watch for missing geometry or translucency sorting corruption.
4. Lower the geometry memory limit and evict regions repeatedly; verify that
   eviction terminates and memory does not grow without bound.
5. Exit and re-enter worlds repeatedly; check for leaked GL objects and hung
   upload/download shutdown.
6. Record frame times and memory with the settings below in
   [BENCHMARK.md](BENCHMARK.md). Do not substitute old RD32 numbers from the
   README for measurements of this build.
