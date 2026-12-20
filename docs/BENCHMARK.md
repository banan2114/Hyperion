# Reproducible benchmarks

## Allocator / CPU regression benchmark

From the repository root, with JDK 21 and Gradle 8.10:

```bash
gradle benchmark --args='500000 123456789'
```

The workload is deterministic for a given seed. It performs allocation,
random free, in-place expansion, and final reclamation without requiring a
Minecraft window or an OpenGL context. The output contains elapsed time,
operations/second, checksum, and final address-space size. Run at least three
times and compare medians on the same machine. The benchmark is a regression
signal for allocator changes, not a claim about rendering FPS.

## GPU / memory benchmark

Use the same world, render distance, Sodium settings, driver, and Hyperion
configuration for every run. Warm up for 300 frames, then record 600 frames.
Capture:

- primary and translucent frame-time averages from the F3 Hyperion debug text;
- terrain and translucency-index allocated/used MiB;
- region count and asynchronous BFS queue sizes;
- temporal coherence on and off, and sparse versus fallback storage where the
  capability matrix permits both.

A valid comparison must include region eviction and chunk rebuild activity;
an idle world with no uploads does not exercise the upload/fence lifecycle.
No GPU/FPS result is checked into this repository unless it includes the
hardware, driver, world, settings, and raw frame samples.

## Paired whole-frame Hyperion comparison (Minecraft 1.21.1)

In a loaded singleplayer or multiplayer world with Sodium and a GPU which
passes Hyperion's capability checks, enter:

```text
/hyperion benchmark
```

The `/hyperion` root and its `benchmark`, `status`, and `cancel` subcommands are
registered with Fabric's client command API. They therefore appear in Minecraft
chat input suggestions and execute locally; the benchmark is not sent to the
server.

The command runs the Hyperion-enabled mode first and the Hyperion-disabled mode
second. Each mode gets 300 warmup frames followed by 600 measured whole-frame
intervals. `/hyperion status` shows the current stage and `/hyperion cancel`
stops an active pair and restores the original transient **Disable hyperion**
setting. Do not change video settings, Iris shaders, render distance, or the
world while a pair is running.

Reports are written below `.minecraft/hyperion-profiler/`:

- `benchmark-*-enabled.csv` and `benchmark-*-disabled.csv`: raw warmup and
  measured frames, including nanosecond durations and requested/actual/renderer
  state for every sample;
- the corresponding `.txt` files: run metadata and average, minimum, maximum,
  median, p95, p99, and 1% low frame-time/FPS statistics;
- `benchmark-*-comparison.txt`: paired FPS/frame-time results and the GPU, world,
  render-distance, vanilla, Sodium, and Hyperion settings metadata;
- with `-Dhyperion.performance.profiler=true`, `benchmark-*-enabled-performance.txt`:
  CPU/GPU stage percentiles and visibility/geometry/upload/readback metrics.

A run is rejected if requested Hyperion enablement differs from actual
enablement or renderer presence, if the frame clock fails, if the world changes,
or if the metadata changes between runs. Invalid pairs are marked `INVALID` and
do not contain comparison ratios. The original transient Hyperion setting is
restored after the pair.

For renderer-stage instrumentation, start Minecraft with
`-Dhyperion.performance.profiler=true`. The opt-in profiler uses deferred ring
timestamp queries and does not block on `GL_QUERY_RESULT`; it is disabled in
normal mode. See `docs/PERFORMANCE_SPRINT_1.md` for stage metrics and the
scenario matrix.

These measurements must be validated on the user's NVIDIA hardware and driver.
CI, Xvfb, and Mesa software OpenGL runs are not substitutes for that hardware
validation. Keep the generated CSV and comparison report with any claimed FPS
result.

## FSR 1.0 render-scale A/B

For the opt-in prototype in `docs/UPSCALING.md`, first run native resolution
with FSR1 disabled (or at 100%), then run FSR1 enabled at the chosen reduced
scale. Keep the world and all other graphics settings identical. Record native
and reduced resolutions, GPU/driver, and raw whole-frame intervals. Do not infer
FPS from the FSR shader alone or from worldgen/core timings; the upscaler needs
its own hardware A/B run.
