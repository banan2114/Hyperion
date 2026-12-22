# FSR 1.0 upscaling prototype

This is an **opt-in spatial-upscaling prototype**, not a complete DLSS/XeSS
integration. It uses AMD FidelityFX Super Resolution 1.0 EASU (the 32-bit GLSL
path) to enlarge a reduced-resolution world render target. RCAS, temporal
upscaling, and frame generation are not implemented.

## Configuration

The feature is off by default. In `hyperion-config.json`:

```json
{
  "fsr1_enabled": true,
  "fsr1_render_scale_percent": 75
}
```

The same options are available in Hyperion's settings page. `100%` bypasses the
upscaler. Disabling `fsr1_enabled` preserves the native-resolution path and does
not allocate a new reduced target.

The world color and depth are rendered into a temporary reduced render target.
EASU writes the native-resolution main target immediately after the world pass,
before screenshot and post-world handling. The HUD, screens, and toasts are
rendered at native resolution and are not upscaled; a world screenshot taken
after this point captures the upscaled world. The implementation currently falls
back to the native path when Hyperion's GPU renderer is inactive, Iris shader
packs are active, Fabulous/transparency post-processing is active, another
vanilla post effect is active, or an entity is actually glowing (the vanilla outline
post-process is not reduced with the world target). These compatibility
restrictions are intentional until the prototype has been tested with those
pipelines. Overridden entity-outline or blit resources also select the native
path. With the vanilla resources, the outline post-chain's mere existence does
not disable FSR when no entity is glowing: `PostChain` clears its temporary
target to transparent black, and the alpha-blended empty blit leaves the
upscaled image unchanged. Actual glowing entities retain the native outline
path. The reduced world viewport is restored after vanilla's auxiliary-target
clears; runtime visual validation is still required.

## Validation required

No FPS claim is made by this prototype or by CI. On the user's NVIDIA hardware,
use the same world, render distance, driver, and settings for native and FSR1
runs. Record the GPU, driver, resolution, render scale, and raw whole-frame
samples; compare warmed-up runs rather than a single frame. Before reporting a
result, check:

- image orientation, edges, transparent pixels/alpha, and native HUD sharpness;
- a no-glow vanilla outline chain, then a glowing entity (which must use the
  native path without losing the outline);
- an overridden outline/blit resource (which must select the native path);
- resizing and toggling the option during play, including world screenshots
  versus native screens and toasts.

See `docs/BENCHMARK.md` for the general whole-frame procedure.

Note that the paired `/hyperion benchmark` compares the Hyperion GPU renderer
on/off, not FSR1 on/off (with the renderer off, FSR1 always uses the native
path). To isolate FSR1, run one pair with `fsr1_enabled=false` and another
pair with it enabled at the same scale, then compare the enabled arms.

First hardware report (2026-12-21, RTX 3060, i5-11400F, render distance 32,
FSR1 at 75% in the enabled arm): Hyperion enabled averaged 366 FPS / 2.73 ms
(p95 4.01 ms, 1% low 136 FPS) versus 178 FPS / 5.62 ms (p95 7.43 ms, 1% low
85 FPS) with the renderer disabled — a 2.06x renderer gain. Manually toggling
FSR1 at 75% in that session showed no noticeable FPS change, consistent with
the scene not being fragment-bound at ~366 FPS. A later manual check at 50%
render scale in the same environment measured ~560 FPS versus ~480 FPS with
FSR1 off (about +17%, manual readings, not a paired benchmark run), so the
upscaler does engage and helps once the reduced resolution is low enough for
the scene to be fragment-bound. Raw comparison (enabled arm includes FSR1 at 75%):
`benchmark-20261221-231100-020-comparison.txt` from the paired run.

Second hardware report (2026-12-21, same machine, manual FPS readings,
1.6.5 versus 1.6.6): without FSR1 ~440 FPS on 1.6.5 and ~460 FPS on 1.6.6;
FSR1 at 75% measured ~450 FPS (1.6.5, +2%) and ~475 FPS (1.6.6, +3%);
FSR1 at 50% measured ~515 FPS (1.6.5, +17%) and ~570 FPS (1.6.6, +24%).
The renderer path did not change between 1.6.5 and 1.6.6, so the +4.5%
baseline shift is most likely scene variance between sessions; the
within-version FSR1 gains are the trustworthy comparison. Pattern matches
the first report: negligible gain at 75%, clear gain at 50%.

## FSR 2.2 temporal upscaling (experimental)

`fsr2_enabled` (default off) selects the AMD FSR 2.2 temporal upscaler instead
of FSR1; it takes precedence when both are enabled and falls back to FSR1, then
native, on any failure. `fsr2_render_scale_percent` defaults to 65 and
`fsr2_sharpness` (0-1, 0 = sharpest) controls the final RCAS pass. The pass
chain is a port of the upstream dispatch order (SPD luminance pyramid,
reconstruct/dilate, depth clip, lock, accumulate, RCAS) over the bundled
upstream GLSL, assembled at runtime by `Fsr2ShaderSource`.

Motion vectors come from a camera-reprojection compute pass (current depth
unprojected with the current inverse view-projection, reprojected with the
previous frame's), and the world projection receives the standard per-frame
Halton subpixel jitter while an FSR2 frame is active; matrices are captured
from the terrain pipeline's chunk render matrices. Known prototype limits:

- Only camera motion is in the motion vectors. Entities, the held item,
  water, particles, and other animated geometry have no per-object vectors and
  will smear or trail until reactive/lock handling compensates.
- No auto-exposure or auto-reactive masks (fixed exposure, unit reactivity);
  the luminance pyramid exists for the shading-change lock heuristic.
- The AMD GL wrappers flip workgroup rows for accumulate only; the SPD
  pyramid stays in native GL orientation, so its per-pixel luminance lookup in
  accumulate reads the vertically mirrored row. This only feeds the
  shading-change heuristic.
- The SPD pass uses upstream's shared-memory reduction
  (`SPD_NO_WAVE_OPERATIONS`); no subgroup operations are used anywhere.
  Subgroup quad shuffles were removed in 1.6.22 (see the hardware log
  below).

Hardware log (RTX 3060): the 1.6.16 run (`latest-10.log`) got past texture
creation (`FSR2 temporal upscaling active` was printed, no native crash) and
then died on the first jittered projection with a mixin
`CancellationException` — `MixinFsr2ProjectionJitter` called `setReturnValue`
without `cancellable = true`. An audit of every `setReturnValue` handler in
the mod found it was the only one missing the attribute; fixed in 1.6.18. The 1.6.18 run then
reached the dispatches and died about 1.6 s after engaging with a JVM-internal
fatal error in the Service Thread (`ConcurrentHashTable`: node hash code
changed, i.e. native heap corruption detected asynchronously), with no GL
errors visible in the log — the error drain wrote to `System.err`, which does
not reach `latest.log` under CurseForge, and the state snapshot walked a fixed
24 texture/sampler/UBO units regardless of the context limits. 1.6.19 routes
the drain through the log4j logger, traces every pass boundary of the first
frame, caps snapshot units by the queried limits, and uses direct buffers for
the vector queries. The 1.6.19 hardware run then worked end-to-end (FSR2
engaged, no crash) but the output only covered the left quarter of the screen:
the RCAS dispatch used `ceilDiv(w, 64) x h` while the shader remaps each
workgroup onto a 16x16 tile, so only the leftmost 640 of 2560 columns were
ever written. Fixed to a 16x16 tile dispatch in 1.6.20. The 1.6.20 run then
completed the whole first frame cleanly (all passes traced, no GL errors) yet
died about a second later with the same Service Thread `ConcurrentHashTable`
fatal, so the corruption is injected during the early frames and detected
asynchronously at the next StringTable/SymbolTable resize.

1.6.22 removes the prime suspect found by offline analysis instead of
shipping more diagnostics. The fatal was reproduced synthetically
(mutating an interned `String`'s bytes makes the next StringTable grow die
with the identical message — the JDK-8233525 mechanism), while heavy
parallel intern churn without mutation survives cleanly, ruling out a JDK
resize race. A full audit of the mod's native writes found no host-side
overflow; the remaining exotic driver surface on the FSR2 path was the SPD
pass's `GL_KHR_shader_subgroup_quad` shuffles, compiled by desktop NVIDIA
GL under Minecraft's OpenGL 3.2 context (the same driver path that crashed
inside `nvoglv64.dll` in the 1.6.13–1.6.15 runs). 1.6.22 therefore builds SPD
with `SPD_NO_WAVE_OPERATIONS` (shared-memory reduction, no subgroup
extension anywhere in the assembled shaders), fetches shader/program info
logs into slack-padded buffers instead of exact-size allocations, adds
slack to the snapshot query buffers, and removes the 1.6.21 diagnostic
staging. The 1.6.22 hardware run still died about a second after the first
frame with the same Service Thread fatal (this time as an access violation
while walking the table), so the subgroup shuffles were not the corruptor.
Offline follow-up ruled out a JDK resize race (3.2M parallel interns plus
160K parallel class definitions on the exact Temurin 21.0.13.1 build
survive cleanly) and a full re-audit found no host-side overflow in the
mod's native writes. 1.6.23 therefore also assembles every pass at GLSL
430 instead of upstream's 450, removing the remaining off-spec shader
compile path under Minecraft's OpenGL 3.2 context (compute dispatch,
image load/store/atomics and bitfield operations are all core in 430; all
six passes revalidated with glslang). The 1.6.23 hardware run confirmed
the crash is gone (FSR2 runs stably), but measured slower than native
(423 vs 605 fps; FSR1 650) at 75% scale. The overhead was host-side: the
per-frame state snapshot queried every texture/image/UBO unit the context
exposes (~100 synchronous glGet round-trips per frame) and every dispatch
ended with `GL_ALL_BARRIER_BITS`. 1.6.24 trims the snapshot to the units
the chain actually touches (texture/sampler 0-12, image 0-7, UBO 0-6),
uses targeted pass barriers (texture fetch + image access + atomics +
storage), reduces `bindSamplers` to the same texture range, and reuses a
scratch buffer for FOV extraction instead of allocating per frame. 1.6.25
adds the remaining allocation/switch trims on the same path: the snapshot
instance is reused across frames, texture/sampler bindings are read with
indexed queries (no active-texture switching during capture), and the
per-frame jitter offset no longer allocates an array. The 1.6.21-1.6.25
diagnostic/fix sequence above is released as 1.7.0.

1.7.1 fixes a strong image shake seen on hardware: our motion vectors are
generated from the jittered view-projection matrices, so they contain the
previous-minus-current jitter offset on every pixel, but the upstream
motion-vector jitter cancellation term was packed as zero with the shader
option disabled, so history was sampled at a jitter-dithered offset each
frame. The reconstruct/depth-clip/accumulate passes now compile with
`FFX_FSR2_OPTION_JITTERED_MOTION_VECTORS=1` and the host packs
`(previousJitter - currentJitter) / renderSize` per upstream ffx_fsr2.cpp
(verified by CPU simulation: the MV error drops from up to ~0.5px to zero).
FSR2 is still slower than native on the test hardware (427 vs ~622 fps);
per-pass GPU profiling is next.

1.7.2 hardens the shake fix and adds measurement. The captured terrain
projection's actual jitter is now read back from the matrix elements
themselves and used for the FSR2 constants and cancellation chain, and the
terrain pipeline guarantees its projection carries the intended jitter
(a corrected copy is substituted when the Sodium matrix chain delivered
an unjittered one), so mixin ordering can no longer desync terrain,
entities and FSR2. The config collapses the separate FSR1/FSR2 toggles
into one Upscaling mode selector (Off / FSR 1.0 / FSR 2.2) with a shared
render-scale slider; legacy configs are migrated automatically. FSR2 now
logs per-pass GPU timings every 240 frames ("FSR2 timing avg ...") so the
remaining slowdown can be attributed pass by pass.

1.7.3 fixes a bug in that instrumentation (scratch buffer position at the
first poll) which made FSR2 fail on its first frame and latch to the FSR1
fallback; timing is now fail-safe and can never break a frame.

1.7.4 fixes the timer query setup itself: it used core GL 3.3 query entry
points that Minecraft's GL 3.2 context does not export (hardware log:
"Query object not found" spam, all-zero GPU times). Timers now use the
ARB_timer_query entry points with one query object per pass slot, and the
log line also breaks out snapshot and constant-upload CPU time.

1.7.4 hardware timings (80% scale) put the chain at ~1.6ms GPU:
accumulate ~660us, depth-clip ~335us, reconstruct ~155us, lock ~140us,
RCAS ~150us, SPD ~40us; host-side FSR2 work is only ~100-240us, so the
chain is GPU-bound. 1.7.5 skips two passes whose outputs nothing consumes
in this configuration: SPD (auto-exposure off; Exposure() reads the 1x1
default) and Lock (thin-feature locks; accumulate zeroes newLocks after
reading, so the texture simply stays zero). Timer queries are also primed
at allocation to silence first-frame "Query object not found" errors.

1.7.6 attacks the hot paths the 1.7.4 timings identified, without waiting
for another hardware round. In accumulate (~660us): history reprojection
now uses the approximate Lanczos polynomial instead of the reference
sin-based weights (20 transcendental evaluations per pixel), and the
whole lock-status machine is compiled out - with the lock pass skipped
no locks are ever issued, and the shading-change input it consumed came
from the skipped SPD pyramid anyway. In depth-clip (~335us): the 3x3
reactive-mask similarity loop is dead when both masks are bound to 1x1
zero textures, the depth-separation scale/exponent are hoisted out of
the sample loop with exact multiply-cubes for the common exponent 3,
motion divergence uses squared lengths instead of per-tap sqrt/divides,
and the 9-tap depth-divergence scan is skipped whenever the temporal
motion difference is already zero. Reconstruct no longer computes the
lock-input luma whose only consumer was the lock pass. The simple
passes move from 8x8 to 16x16 workgroups (16x8 for accumulate; none use
shared memory). Host-side, the per-frame GL snapshot skips pixel-store
state the frame path never touches and caches the context unit limits.

## Source and license

The bundled `ffx_a.h` and `ffx_fsr1.h` files are from AMD's FidelityFX FSR 1.0
repository. Their MIT license is retained in
`src/main/resources/assets/hyperion/shaders/upscaling/LICENSE.txt`; the headers
also retain their copyright notices. The small GLSL wrapper and Hyperion
integration are separate prototype code.

The bundled FSR2 headers and pass wrappers under
`assets/hyperion/shaders/upscaling/fsr2/` are from AMD's FidelityFX FSR 2.2
repository (MIT, `LICENSE.txt` in the same directory); the maximum-bias LUT
(`fsr2_maximum_bias.bin`) is regenerated from the upstream table by
`Fsr2Pass`. The GLSL assembly, motion-vector pass, and dispatch port are
separate Hyperion code.
