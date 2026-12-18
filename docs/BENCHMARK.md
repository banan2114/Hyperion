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
