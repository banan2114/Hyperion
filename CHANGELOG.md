# Changelog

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
