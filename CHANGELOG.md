# Changelog

## 1.9.0

New experimental world-generation speed tiers, dynamic resolution scaling, and small client QoL features. Everything new is off by default; the Balanced noise-grid approximation remains the default, and exact mode stays bit-identical to vanilla.

### New

- **Ultra / Turbo / Turbo-Max worldgen tiers (experimental, opt-in):** stronger/faster variants of the noise-grid approximation, each implying the previous one. Ultra uses coarser vertical cells, a wider biome mask and a sky shortcut. Turbo tightens the sky shortcut, generates deep caves dry far below the surface, and never approximates ore veins — vein blocks always run the full vanilla evaluation and are never served from the reuse cache. Turbo-Max additionally skips whole noise cells that sit far above the preliminary terrain surface during chunk filling; underground generation is identical to Turbo. Expect the biggest Turbo-Max gains in sky-heavy overworld terrain; in the Nether the gain is small. Toggle each tier separately in Video Settings → Hyperion → World Generation; they apply to newly generated chunks.
- **Dynamic resolution scaling (experimental, off by default):** with FSR 1.0/2.2 active, the render scale automatically moves between a configured minimum and your Render scale setting to hold a target frame time. Enable under Upscaling → "Dynamic resolution". With VSync on, set the target at or above your monitor refresh interval (e.g. 17 ms for 60 Hz).
- **Info overlay:** FPS, frame time, render scale, biome and coordinates in the top-left corner while playing (Video Settings → Hyperion, off by default).
- **Stats in window title:** appends FPS and coordinates to the game window title, OptiFine style (off by default).
- **High-res screenshots:** press F8 (rebindable in Controls → Hyperion) in-game to save a screenshot rendered at 2× your window resolution to the `screenshots` folder as `hires_*.png`.

### Performance

- Exact-mode generation optimizations with bit-identical output (verified by the CI surface-digest/parity harness): memoized exact biome sampling, the material-rule cache is now pinned to the noise chunk instead of a thread-local (removes cache-lookup overhead from the hot path), and jigsaw structure rotation/mirroring is memoized during structure assembly.
- Fixed surface-rule biome sampling in approximation mode so surface decoration uses the same coarse biome sample as chunk generation.

### Other

- Ultra, Turbo, Turbo-Max and dynamic resolution are experimental and off by default. Approximation quality in the new tiers degrades further than Balanced (terrain, biome borders, deep fluids) — exact mode (approximation toggle off) is always available and is bit-identical to vanilla.

## 1.8.0

Major world-generation update. Includes the changes from 1.7.10–1.7.13 relative to 1.7.9.

### New

- **In-game approximation toggle:** Video Settings → Hyperion → "Noise-grid approximation". Switches at runtime and applies to newly generated chunks; already-generated terrain is not rebuilt (terrain at chunk borders may differ slightly, same as restarting with a different flag).
- **4×4×4 biome sampling** in approximation mode: one climate sample and biome lookup per 64 quarts instead of one per quart. Biome borders can shift by up to 12 blocks.
- **Faster structures:** exact cache for jigsaw block matching during structure assembly — repeated checks no longer read NBT tags, results are bit-identical to vanilla.

### Performance

- Removed approximation-flag checking overhead: the flag used to read system properties on every call from hot paths (about 12% of profile samples). Applies in both exact and approximation modes.
- Seeded harness (chunk generation): approximation mode runs at ~0.32–0.47× vanilla time depending on the run (paired medians over 32 chunks); noise-only phase 0.21–0.38×.
- CI now profiles the full generation pipeline (noise, surface, structures, decoration, lighting) so future optimizations target measured bottlenecks.

### Approximation quality

- Surface: mean absolute error ~1.7 blocks, half of the columns exact, maximum 46 blocks (test seed). Exact mode (toggle off) produces bit-identical vanilla generation and is verified by the CI parity harness.

### Other

- The JVM property `-Dhyperion.worldgen.disableNoiseGridApproximation=true` still hard-disables approximation and overrides the menu setting.
- On a dedicated server, set `worldgen_noise_approximation` in `hyperion-config.json`; it applies at startup.

## 1.7.13

- In-game toggle for noise-grid approximation (runtime, newly generated chunks). See 1.8.0.

## 1.7.12

- Cached the approximation flag: removed per-call system-property reads from generation hot paths.

## 1.7.11

- Approximation-mode biome sampling widened from 2×2×2 to 4×4×4 quarts.

## 1.7.10

- Exact jigsaw `canAttach` cache for structure assembly; 2×2×2 biome rounding (later widened in 1.7.11).
