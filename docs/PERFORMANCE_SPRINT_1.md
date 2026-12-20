# Hyperion performance Sprint 1

Status: instrumentation and traversal-coalescing implementation are complete;
NVIDIA hardware validation and A/B measurements remain pending. No NVIDIA
hardware benchmark has been run in this environment. `PENDING` below means not
measured; it is not a zero, a synthetic result, or a claim of no regression.

## HYP-PERF-001 — opt-in instrumentation

Enable before creating the client renderer:

```text
-Dhyperion.performance.profiler=true
```

The default is disabled. The opt-in profiler's disabled path does not allocate
its timestamp rings or issue timestamp queries. Legacy F3 debug timing uses the
same lazy storage and allocates only while the debug screen is active. CPU and
GPU rings use 32 samples for individual stages and 128 samples for
whole-pipeline stages. GPU results are polled with `GL_QUERY_RESULT_AVAILABLE`;
a result is read with `GL_QUERY_RESULT` only after both timestamps are
available. A full ring skips a new sample rather than waiting for the GPU.

Instrumented stages are the whole opaque/translucent pipeline, region traversal
and sorting, upload commit, primary/region/section/temporal/translucent terrain
rasterization, region visibility, region-section sorting, asynchronous occlusion
traversal/wait, and chunk build/sort result handling.

The F3 performance lines and `RenderPerformanceProfiler.snapshot()` expose:

- CPU and GPU stage median, p95, p99, average, minimum, and maximum;
- whole-frame median/p95/p99 and 1% low frame time/FPS through the existing
  paired `/hyperion benchmark` recorder;
- active/visible regions and checked/geometry-visible sections;
- GPU quad statistics, submitted and deferred-actual task/mesh/compute workgroups;
- actual buffer-copy bytes in the previous complete frame bucket and cumulative
  bytes;
- visibility readback requests/completions and per-frame completions;
- accepted chunk build/sort outputs and their quad counts;
- completed/coalesced/skipped traversals, worker busy state, and the 0/1 pending
  slot.

`SortRegionSectionPhase` is the implementation of the requested
`RegionSectionSorter` stage; no duplicate sorter class was introduced.
Submitted mesh/compute workgroups are CPU-observed draw/command counts. When the
profiler is enabled, optional shader statistics slots also count actual task,
mesh, and compute workgroups (including empty/early-exit workgroups). The normal
16-byte statistics buffer/download is unchanged; a separate profiler-only buffer
and deferred callback carry these values, which are labelled `latest`. CPU
active-region/geometry counters and GPU workgroup counters remain separate.

## HYP-PERF-002 — single-flight occlusion traversal

`AsyncOcclusionTracker` now uses `SingleFlightTraversal` instead of the
semaphore backlog. There is one active traversal and at most one pending state.
While the worker is busy, newer states replace the pending state; duplicate
active/pending/completed states are skipped. Shutdown prevents new work, drops
the pending state, wakes the worker, and waits for an active traversal before
renderer state is destroyed.

The worker still uses `Thread.MAX_PRIORITY`, preserving the previous default.
`NORM_PRIORITY` versus `MAX_PRIORITY` is a required A/B experiment, not a
claimed win. The default remains `MAX_PRIORITY`; use
`-Dhyperion.cull_thread_norm_priority=true` for the comparison build. Measure
traversal wait time, coalescing, p95/p99 frame time, and chunk rebuild backlog
in all scenarios below before choosing a default.

## HYP-PERF-003 — fog/search distance thread confinement

`getSearchDistance2()` is now used by the render-thread `update` method. It
resolves `useFogOcclusion`, `RenderSystem` fog color/end, and the configured
render distance before constructing the immutable traversal state. The worker
receives `searchDistance` and `useOcclusionCulling` in that state and does not
call `RenderSystem` or fog/settings getters. The old `getSearchDistance()` remains
the configured-distance base used by the non-fog path.

Verification required: fog on/off, fog end beyond and inside render distance,
render-distance changes while a traversal is active, and spectator/smart-cull
changes. These runtime checks are pending real-client smoke coverage.

## HYP-PERF-004 — experimental GPU-driven region path (research only)

The current pipeline remains the default. A comparison-capable experiment would
add an opt-in compute pass over persistent active-region bounds and frustum
planes, then compact visible region IDs/commands on the GPU. The existing
`uvec2(count, first)` mesh indirect commands are the natural output format.
`glMultiDrawMeshTasksIndirectCountNV` is a candidate only after verifying the
unified-memory/parameter-buffer capability path; a CPU readback of the GPU count
would defeat the purpose and is not part of the design.

Important constraints from the current implementation and the NV_mesh_shader
specification:

1. Keep a persistent GPU region table and update it on region/section changes,
   rather than re-uploading all bounds every frame.
2. Use a compute workgroup per region initially. A subgroup ballot can reduce
   atomic-counter contention, but a global atomic compaction is nondeterministic.
3. Insert `GL_COMMAND_BARRIER_BIT | GL_SHADER_STORAGE_BARRIER_BIT` between
   compute writes and indirect mesh draws. Do not block on a GPU count readback.
4. Opaque ordering needs an explicit decision. Atomic compaction can destroy the
   current distance/overdraw ordering and the CPU `regionMap`/slot mapping. Compare
   (a) ordered/prefix compaction, (b) stable sort keys with GPU compaction, and
   (c) GPU culling with the existing CPU mapping retained.
5. Translucent geometry must not use unordered atomic compaction. Back-to-front
   ordering and the existing per-region/per-quad sorting are correctness
   requirements. Start with a separate ordered path or leave translucent commands
   on the current path; evaluate any reordering only with visual and A/B tests.
6. Keep both command buffers and an experimental toggle so baseline and after
   runs use identical cameras/settings and can be compared directly.

Sources consulted for the research:

- Khronos `GL_NV_mesh_shader` GLSL specification:
  https://raw.githubusercontent.com/KhronosGroup/GLSL/master/extensions/nv/GLSL_NV_mesh_shader.txt
- Khronos OpenGL `NV_mesh_shader` extension, including indirect entry points:
  https://registry.khronos.org/OpenGL/extensions/NV/NV_mesh_shader.txt
- NVIDIA, *Introduction to Turing Mesh Shaders* (task generation, early culling,
  meshlet/workgroup tradeoffs):
  https://developer.nvidia.com/blog/introduction-turing-mesh-shaders/

No GPU-culling implementation or performance claim is included in this sprint
without the above comparison and hardware measurements.

## HYP-PERF-005 — task/mesh shader investigation (no value changes)

Current source facts:

- `terrain/task.glsl`, `terrain/temporal_task.glsl`,
  `terrain/translucent/task.glsl`, and `occlusion/section_raster/task.glsl` use
  `layout(local_size_x=1) in`.
- Primary/temporal `terrain/mesh.glsl` uses `local_size_x=32`,
  `max_vertices=64`, and `max_primitives=32`. Each invocation handles one
  triangle; a full workgroup covers 16 quads (two triangles per quad).
  `MESH_WORKLOAD_PER_INVOCATION` is 32 triangle invocations, and the task emits
  `ceil(2 * quadCount / 32)` mesh workgroups.
- Translucent `terrain/translucent/mesh.glsl` also uses 32 invocations, but each
  invocation handles one quad/two triangles. It emits up to 32 quads/64
  primitives per workgroup; its task emits `ceil(quadCount / 32)` workgroups.
- Empty/invisible sections already have early task exits. A cooperative 32-thread
  task variant cannot be produced by changing only `local_size_x`: current code
  uses `gl_WorkGroupID.x` as the section/region ID and writes one task payload
  per workgroup. It needs an explicit local-invocation mapping and payload/layout
  design.
- Small-quad/small-section special cases and quads per mesh invocation are A/B
  hypotheses, not measured conclusions. Current values remain unchanged.

The required experiment matrix is: current task=1 versus a correctly designed
cooperative task=32 variant; small-section early path on/off; and mesh workload
16/32/64 quads where hardware limits permit. Record task and mesh workgroups,
quads, CPU/GPU stage times, and visual ordering for every variant.

## Required identical A/B scenarios

For every row, use the same world seed, camera position/orientation, render
distance, graphics/fog settings, Sodium settings, driver, and Hyperion settings
for baseline and after. Run at least 300 warmup and 600 measured frames, with
raw samples retained.

| Scenario | Render distances to test | Required statistics |
| --- | --- | --- |
| Open terrain | 8, 12, 16, 24, 32 chunks | median/p95/p99 frame, CPU/GPU frame, 1% low, regions, sections, quads, workgroups, uploads, readbacks |
| Dense forest | 8, 12, 16, 24, 32 chunks | same set plus chunk build/sort backlog |
| Village/city | 8, 12, 16, 24, 32 chunks | same set plus translucent ordering/visual check |
| Underground cave | 8, 12, 16, 24, 32 chunks | same set plus occlusion traversal wait/coalescing |
| Elytra/high-speed camera | 8, 12, 16, 24, 32 chunks | same set plus pending traversal and fog-distance changes |

Baseline/after and separate A/B tables are **PENDING hardware runs**. A gain in
one scenario is not acceptable if another scenario has a substantial regression;
any compromise must be explicit and supported by the complete table.

### Baseline/after result table

Each cell must be replaced from raw samples for the same scenario/settings/camera;
`PENDING` is not a measurement.

| Scenario | Distance | Baseline median/p95/p99 ms | After median/p95/p99 ms | Baseline/after CPU+GPU ms | Baseline 1% low ms / FPS | After 1% low ms / FPS | Visibility/geometry delta | Decision |
| --- | ---: | --- | --- | --- | --- | --- | --- | --- |
| Open terrain | 8/12/16/24/32 | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| Dense forest | 8/12/16/24/32 | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| Village/city | 8/12/16/24/32 | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| Underground cave | 8/12/16/24/32 | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| Elytra/high-speed camera | 8/12/16/24/32 | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |

### Separate experiment A/B table

| Experiment | Baseline | After | Required evidence | Decision |
| --- | --- | --- | --- | --- |
| Single-flight coalescing | Semaphore backlog | One active + one pending | Traversal wait/counters and all-scenario frame/backlog stats | PENDING |
| Cull thread priority | `MAX_PRIORITY` | `NORM_PRIORITY` switch | Same-scenario priority A/B | PENDING |
| Fog-distance thread snapshot | Worker-side fog read | Render-thread immutable state | Fog/settings transition and visual checks | PENDING |
| GPU region culling/compaction | Current CPU region path | Experimental opt-in path | Capability check, ordered opaque/translucent comparison | RESEARCH ONLY |
| Cooperative task shader | `local_size_x=1` | Correctly designed 32-thread variant | Task/mesh workgroups and small-section A/B | PENDING |
| Mesh workload | Current 32 invocations | 16/32/64-quad variants | Actual workgroups, quads, GPU stage times | PENDING |

## Validation deliverables

- Build: see the GitHub Build run for the final commit; local JDK/Gradle is not
  available in this sandbox.
- Real-client runtime smoke and dedicated-server smoke: see the corresponding
  GitHub workflow runs for the final commit.
- Unit tests: GitHub Build JUnit XML, including deterministic single-flight
  scheduler tests.
- Bottleneck report: this document; hardware bottleneck conclusions remain
  pending the instrumentation runs.
- Baseline/benchmark results and separate A/B table: **PENDING**; no synthetic
  or allocator-only numbers are presented as renderer benchmarks.
- Final commit SHA: recorded in the final handoff after the last validation run.
