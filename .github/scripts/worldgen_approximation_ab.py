#!/usr/bin/env python3
"""Compare opt-in horizontal noise-grid approximation without vanilla parity."""

import base64
import json
import statistics
import sys
from pathlib import Path


def load(artifact_dir, arm):
    lines = (artifact_dir / f"{arm}.txt").read_text().splitlines()
    assert "status=PASS" in lines, arm
    values = dict(line.split("=", 1) for line in lines if "=" in line and not line.startswith("chunk."))
    chunks = {}
    for line in lines:
        if not line.startswith("chunk."):
            continue
        key, rest = line.split("=", 1)
        fields = rest.split(",")
        named = dict(field.split("=", 1) for field in fields[1:])
        chunks[key] = {
            "coord": fields[0],
            "blocks": named["blocks"],
            "biomes": named["biomes"],
            "surface_heights": named["surface_heights"],
            "request_nanos": named["request_nanos"],
            "biome_generation_nanos": named["biome_generation_nanos"],
            "noise_generation_nanos": named["noise_generation_nanos"],
            "generation_nanos": named["generation_nanos"],
            "status": named["status"],
            "tracking": named["tracking"],
            "expected_tracking": named["expected_tracking"],
            "counters": named["counters"],
            "expected_counters": named["expected_counters"],
            "expected_recalc_counters": named["expected_recalc_counters"],
        }
    assert chunks, arm
    assert values["baseline"] == "false", arm
    assert values["noisium_loaded"] == "false", arm
    assert values["timing_scope"] == "doCreateBiomes+doFill", arm
    assert values["pre_recalc_counter_mismatches"] == "0", arm
    assert values["pre_recalc_tracking_mismatches"] == "0", arm
    assert int(values["generation_time_sum_nanos"]) == sum(
        int(chunk["generation_nanos"]) for chunk in chunks.values()), arm
    assert int(values["biome_generation_time_sum_nanos"]) == sum(
        int(chunk["biome_generation_nanos"]) for chunk in chunks.values()), arm
    assert int(values["noise_generation_time_sum_nanos"]) == sum(
        int(chunk["noise_generation_nanos"]) for chunk in chunks.values()), arm
    return values, chunks


def comparison(off, on, field, label):
    keys = list(off)
    off_times = [int(off[key][field]) for key in keys]
    on_times = [int(on[key][field]) for key in keys]
    off_total = sum(off_times)
    on_total = sum(on_times)
    paired = [on_time / off_time for off_time, on_time in zip(off_times, on_times)]
    lines = [
        f"{label}_off_generation_time_sum_nanos={off_total}",
        f"{label}_on_generation_time_sum_nanos={on_total}",
        f"{label}_total_on_over_off={on_total / off_total:.9f}",
        f"{label}_paired_mean_on_over_off={statistics.mean(paired):.9f}",
        f"{label}_paired_median_on_over_off={statistics.median(paired):.9f}",
        f"{label}_paired_wins={sum(value < 1 for value in paired)}",
        f"{label}_paired_losses={sum(value > 1 for value in paired)}",
    ]
    return off_total, on_total, lines, {
        "mean": statistics.mean(paired),
        "median": statistics.median(paired),
        "wins": sum(value < 1 for value in paired),
        "losses": sum(value > 1 for value in paired),
    }


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: worldgen_approximation_ab.py ARTIFACT_DIR")
    artifact_dir = Path(sys.argv[1])
    off_values, off = load(artifact_dir, "approximation_off")
    on_values, on = load(artifact_dir, "approximation_on")
    assert off.keys() == on.keys(), "chunk sets differ"
    assert off_values["seed"] == on_values["seed"], "A/B arms used different world seeds"

    block_mismatches = 0
    biome_mismatches = 0
    height_errors = []
    exact_columns = 0
    for key in off:
        assert off[key]["coord"] == on[key]["coord"], key
        assert off[key]["status"] == on[key]["status"] == "NOISE", key
        block_mismatches += off[key]["blocks"] != on[key]["blocks"]
        biome_mismatches += off[key]["biomes"] != on[key]["biomes"]
        off_heights = [int(value) for value in off[key]["surface_heights"].split(";")]
        on_heights = [int(value) for value in on[key]["surface_heights"].split(";")]
        assert len(off_heights) == len(on_heights) == 256, key
        for off_height, on_height in zip(off_heights, on_heights):
            height_errors.append(abs(off_height - on_height))
            exact_columns += off_height == on_height

    off_log = (artifact_dir / "approximation_off.log").read_text()
    on_log = (artifact_dir / "approximation_on.log").read_text()
    assert "HYPERION_WORLDGEN_NOISE_GRID_APPROXIMATION_DISABLED" in off_log, "off arm did not disable approximation"
    assert "HYPERION_WORLDGEN_NOISE_GRID_APPROXIMATION_ENABLED" in on_log, "on arm did not enable approximation"
    assert "HYPERION_WORLDGEN_NOISE_GRID_APPROXIMATION_DISABLED" not in on_log

    generation = comparison(off, on, "generation_nanos", "generation")
    noise = comparison(off, on, "noise_generation_nanos", "noise")
    assert int(off_values["generation_time_sum_nanos"]) == generation[0]
    assert int(on_values["generation_time_sum_nanos"]) == generation[1]
    assert int(off_values["noise_generation_time_sum_nanos"]) == noise[0]
    assert int(on_values["noise_generation_time_sum_nanos"]) == noise[1]

    lines = [
        "NOISE_GRID_APPROXIMATION_AB=PASS",
        f"chunks_compared={len(off)}",
        f"seed={off_values['seed']}",
        "approximation=DOUBLE_NOISE_CELL_WIDTH",
        "parity_model=APPROXIMATION_NOT_VANILLA_EXACT",
        f"block_hash_mismatch_chunks={block_mismatches}",
        f"biome_hash_mismatch_chunks={biome_mismatches}",
        f"surface_columns_compared={len(height_errors)}",
        f"surface_height_mean_absolute_error_blocks={statistics.mean(height_errors):.6f}",
        f"surface_height_median_absolute_error_blocks={statistics.median(height_errors):.6f}",
        f"surface_height_max_absolute_error_blocks={max(height_errors)}",
        f"surface_height_exact_column_percent={100.0 * exact_columns / len(height_errors):.6f}",
        "timing_comparison=GENERATION_ONLY_CORE_METHODS",
        "request_timing_comparison=DESCRIPTIVE_ONLY",
        *generation[2],
        *noise[2],
    ]
    (artifact_dir / "approximation-ab.txt").write_text("\n".join(lines) + "\n")
    print("\n".join(lines))

    evidence = {
        "parity": lines,
        "seed": off_values["seed"],
        "arms": {
            "approximation_off": {
                "timings": {key: off_values[key] for key in (
                    "generation_time_sum_nanos", "biome_generation_time_sum_nanos",
                    "noise_generation_time_sum_nanos")},
                "chunk_nanos": {key: chunk["generation_nanos"] for key, chunk in off.items()},
                "chunk_noise_nanos": {key: chunk["noise_generation_nanos"] for key, chunk in off.items()},
                "blocks": {key: chunk["blocks"] for key, chunk in off.items()},
                "biomes": {key: chunk["biomes"] for key, chunk in off.items()},
            },
            "approximation_on": {
                "timings": {key: on_values[key] for key in (
                    "generation_time_sum_nanos", "biome_generation_time_sum_nanos",
                    "noise_generation_time_sum_nanos")},
                "chunk_nanos": {key: chunk["generation_nanos"] for key, chunk in on.items()},
                "chunk_noise_nanos": {key: chunk["noise_generation_nanos"] for key, chunk in on.items()},
                "blocks": {key: chunk["blocks"] for key, chunk in on.items()},
                "biomes": {key: chunk["biomes"] for key, chunk in on.items()},
            },
        },
        "paired": {"generation": generation[3], "noise": noise[3]},
        "differences": {
            "block_hash_mismatch_chunks": block_mismatches,
            "biome_hash_mismatch_chunks": biome_mismatches,
            "surface_columns": len(height_errors),
            "surface_height_absolute_error_sum": sum(height_errors),
            "surface_height_max_absolute_error": max(height_errors),
            "surface_height_exact_columns": exact_columns,
        },
    }
    encoded = base64.b64encode(json.dumps(evidence, sort_keys=True).encode()).decode()
    for index, offset in enumerate(range(0, len(encoded), 3000)):
        print(f"::notice::WORLDGEN_APPROXIMATION_AB_B64_{index}:{encoded[offset:offset + 3000]}")


if __name__ == "__main__":
    main()
