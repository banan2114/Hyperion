#!/usr/bin/env python3
"""Compare fixed-seed Perlin fast-path arms and emit portable timing evidence."""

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
        assert len(fields) >= 8, line
        named = dict(field.split("=", 1) for field in fields[1:])
        chunks[key] = {
            "coord": fields[0],
            "blocks": named["blocks"],
            "biomes": named["biomes"],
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
    assert values["timing_scope"] == "doCreateBiomes+doFill", arm
    assert values["pre_recalc_counter_mismatches"] == "0", arm
    assert values["pre_recalc_tracking_mismatches"] == "0", arm
    assert values["noisium_loaded"] == "false", arm
    assert values["baseline"] == "false", arm
    biome_total = sum(int(chunk["generation_nanos"]) - int(chunk["noise_generation_nanos"])
                      for chunk in chunks.values())
    assert int(values["biome_generation_time_sum_nanos"]) == biome_total, arm
    assert int(values["generation_time_sum_nanos"]) == sum(
        int(chunk["generation_nanos"]) for chunk in chunks.values()), arm
    return values, chunks


def comparison(off, on, field, label):
    keys = list(off)
    off_times = [int(off[key][field]) for key in keys]
    on_times = [int(on[key][field]) for key in keys]
    off_total = sum(off_times)
    on_total = sum(on_times)
    paired = [on_time / off_time for off_time, on_time in zip(off_times, on_times)]
    mean = statistics.mean(paired)
    median = statistics.median(paired)
    wins = sum(value < 1 for value in paired)
    losses = sum(value > 1 for value in paired)
    lines = [
        f"{label}_off_generation_time_sum_nanos={off_total}",
        f"{label}_on_generation_time_sum_nanos={on_total}",
        f"{label}_total_on_over_off={on_total / off_total:.9f}",
        f"{label}_paired_mean_on_over_off={mean:.9f}",
        f"{label}_paired_median_on_over_off={median:.9f}",
        f"{label}_paired_wins={wins}",
        f"{label}_paired_losses={losses}",
    ]
    return off_total, on_total, lines, {"mean": mean, "median": median, "wins": wins, "losses": losses}


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: worldgen_perlin_ab.py ARTIFACT_DIR")
    artifact_dir = Path(sys.argv[1])
    off_values, off = load(artifact_dir, "perlin_off")
    on_values, on = load(artifact_dir, "perlin_on")
    assert off_values.get("warmup_chunks") == on_values.get("warmup_chunks"), "warmup counts differ"
    assert int(off_values["warmup_chunks"]) >= 256, "insufficient Perlin warmup"
    assert off.keys() == on.keys(), "chunk sets differ"
    for key in off:
        for field in ("coord", "blocks", "biomes", "status", "tracking", "expected_tracking",
                      "counters", "expected_counters", "expected_recalc_counters"):
            assert off[key][field] == on[key][field], (key, field)
        for field in ("generation_nanos", "noise_generation_nanos"):
            assert int(off[key][field]) > 0, (key, field)
            assert int(on[key][field]) > 0, (key, field)

    off_log = (artifact_dir / "perlin_off.log").read_text()
    on_log = (artifact_dir / "perlin_on.log").read_text()
    assert "HYPERION_WORLDGEN_PERLIN_FAST_PATH_DISABLED" in off_log, "off arm did not disable mixin"
    assert "HYPERION_WORLDGEN_PERLIN_FAST_PATH_ENABLED" in on_log, "on arm did not enable mixin"
    assert "HYPERION_WORLDGEN_PERLIN_FAST_PATH_DISABLED" not in on_log

    generation = comparison(off, on, "generation_nanos", "generation")
    noise = comparison(off, on, "noise_generation_nanos", "noise")
    assert int(off_values["generation_time_sum_nanos"]) == generation[0]
    assert int(on_values["generation_time_sum_nanos"]) == generation[1]
    assert int(off_values["noise_generation_time_sum_nanos"]) == noise[0]
    assert int(on_values["noise_generation_time_sum_nanos"]) == noise[1]
    lines = [
        "PERLIN_FAST_PATH_PARITY=PASS",
        f"chunks_compared={len(off)}",
        "timing_comparison=GENERATION_ONLY_CORE_METHODS",
        "request_timing_comparison=DESCRIPTIVE_ONLY",
        *generation[2],
        *noise[2],
    ]
    (artifact_dir / "perlin-ab.txt").write_text("\n".join(lines) + "\n")
    print("\n".join(lines))

    evidence = {
        "parity": lines,
        "arms": {
            "perlin_off": {
                "timings": {key: off_values[key] for key in (
                    "generation_time_sum_nanos", "biome_generation_time_sum_nanos",
                    "noise_generation_time_sum_nanos")},
                "chunk_nanos": {key: chunk["generation_nanos"] for key, chunk in off.items()},
                "chunk_noise_nanos": {key: chunk["noise_generation_nanos"] for key, chunk in off.items()},
            },
            "perlin_on": {
                "timings": {key: on_values[key] for key in (
                    "generation_time_sum_nanos", "biome_generation_time_sum_nanos",
                    "noise_generation_time_sum_nanos")},
                "chunk_nanos": {key: chunk["generation_nanos"] for key, chunk in on.items()},
                "chunk_noise_nanos": {key: chunk["noise_generation_nanos"] for key, chunk in on.items()},
            },
        },
        "paired": {"generation": generation[3], "noise": noise[3]},
    }
    encoded = base64.b64encode(json.dumps(evidence, sort_keys=True).encode()).decode()
    for index, offset in enumerate(range(0, len(encoded), 3000)):
        print(f"::notice::WORLDGEN_PERLIN_AB_B64_{index}:{encoded[offset:offset + 3000]}")


if __name__ == "__main__":
    main()
