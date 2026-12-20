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

## Source and license

The bundled `ffx_a.h` and `ffx_fsr1.h` files are from AMD's FidelityFX FSR 1.0
repository. Their MIT license is retained in
`src/main/resources/assets/hyperion/shaders/upscaling/LICENSE.txt`; the headers
also retain their copyright notices. The small GLSL wrapper and Hyperion
integration are separate prototype code.
