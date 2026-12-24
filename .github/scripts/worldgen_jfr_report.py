#!/usr/bin/env python3
"""Turn JFR execution samples into a compact, sampling-based worldgen CPU report."""

import json
import sys
from collections import Counter
from pathlib import Path


WORLDGEN_PREFIXES = (
    "net/minecraft/world/level/levelgen/",
    "net/minecraft/world/level/chunk/",
    "net/minecraft/world/level/lighting/",
    "net/minecraft/server/level/",
    "dev/hyperion/worldgen/",
)
DENSITY_MARKERS = (
    "densityfunction",
    "densityfunctions",
    "noisechunk",
    "materialrule",
    "normalnoise",
    "simplexnoise",
    "blendednoise",
    "aquifer",
)


def normalized_class(value):
    return str(value or "?").replace(".", "/")


def is_worldgen_class(class_name):
    return any(class_name.startswith(prefix) for prefix in WORLDGEN_PREFIXES)


def is_density_class(class_name):
    lowered = class_name.lower()
    return any(marker in lowered for marker in DENSITY_MARKERS)


def method_key(frame):
    method = frame.get("method") or {}
    type_value = method.get("type") or {}
    if isinstance(type_value, dict):
        class_name = type_value.get("name")
    else:
        class_name = type_value
    return normalized_class(class_name), str(method.get("name") or "?")


def display_method(key):
    return key[0].replace("/", ".") + "." + key[1]


def event_frames(event):
    values = event.get("values") or {}
    stack = values.get("stackTrace") or {}
    if isinstance(stack, list):
        return stack
    return stack.get("frames") or []


def event_thread(event):
    values = event.get("values") or {}
    thread = values.get("sampledThread") or values.get("eventThread") or {}
    if isinstance(thread, dict):
        return str(thread.get("javaName") or thread.get("name") or thread.get("osName") or "unknown")
    return str(thread or "unknown")


def top_items(counter, limit=20):
    return sorted(counter.items(), key=lambda item: (-item[1], display_method(item[0])))[:limit]


def main():
    if len(sys.argv) != 3:
        raise SystemExit("usage: worldgen_jfr_report.py EVENTS_JSON REPORT_TXT")
    source, destination = map(Path, sys.argv[1:])
    payload = json.loads(source.read_text())
    events = (payload.get("recording") or {}).get("events") or []

    samples_total = 0
    samples_without_stack = 0
    worldgen_samples = 0
    density_samples = 0
    threads = Counter()
    leaves = Counter()
    density_frames = Counter()
    worldgen_frames = Counter()
    leaf_parents = Counter()
    tl_callers = Counter()
    # Leaf attribution inside expensive inclusive frames (their direct
    # parents are usually uninformative plumbing).
    contexts = ("JigsawPlacement", "NoiseChunk.wrap", "createStructures", "SurfaceSystem", "WorldCarver", "applyBiomeDecoration", "LevelLightEngine")
    context_leaves = {context: Counter() for context in contexts}

    for event in events:
        if event.get("type") != "jdk.ExecutionSample":
            continue
        samples_total += 1
        frames = event_frames(event)
        keys = [method_key(frame) for frame in frames if isinstance(frame, dict)]
        if not keys:
            samples_without_stack += 1
            continue
        if not any(is_worldgen_class(key[0]) for key in keys):
            continue
        if keys[0][0].startswith("dev/hyperion/worldgenprofile/") or (
            len(keys) > 1 and keys[1][0].startswith("dev/hyperion/worldgenprofile/")
        ):
            # Leaf (or its direct parent) is the profiler's own timer
            # plumbing; excluding it keeps phase shares about the game,
            # not the measuring instrument. The parent check catches JDK
            # leaves called from the profiler, e.g. LongAdder.add from
            # ProfileTimer$Stats.record under contention.
            continue

        worldgen_samples += 1
        threads[event_thread(event)] += 1
        leaves[keys[0]] += 1
        if len(keys) > 1:
            leaf_parents[(keys[0], keys[1])] += 1
        if keys[0][0].startswith("java/lang/ThreadLocal"):
            # Attribute ThreadLocal leaves to the first non-ThreadLocal
            # caller below them (the direct parent is usually another
            # ThreadLocal frame and says nothing).
            for key in keys[1:]:
                if not key[0].startswith("java/lang/ThreadLocal"):
                    tl_callers[key] += 1
                    break
        stack_text = "\n".join(display_method(key) for key in keys)
        for context in contexts:
            if context in stack_text:
                context_leaves[context][keys[0]] += 1
        if any(is_density_class(key[0]) for key in keys):
            density_samples += 1
        for key in set(keys):
            if is_density_class(key[0]):
                density_frames[key] += 1
            if is_worldgen_class(key[0]):
                worldgen_frames[key] += 1

    lines = [
        "status=RECORDED",
        "profiler=JAVA_FLIGHT_RECORDER",
        "event=jdk.ExecutionSample",
        "report_scope=SAMPLING_BASED_INCLUSIVE_STACK_COUNTS_OVERLAP",
        f"samples_total={samples_total}",
        f"samples_with_worldgen_stack={worldgen_samples}",
        f"density_function_samples={density_samples}",
        f"samples_without_stack={samples_without_stack}",
    ]
    lines.extend(f"thread\t{count}\t{name}" for name, count in threads.most_common())
    lines.append("[leaf_methods]")
    lines.extend(f"leaf\t{count}\t{display_method(key)}" for key, count in top_items(leaves))
    lines.append("[density_function_frames]")
    lines.extend(f"density\t{count}\t{display_method(key)}" for key, count in top_items(density_frames))
    lines.append("[worldgen_frames]")
    lines.extend(f"worldgen\t{count}\t{display_method(key)}" for key, count in top_items(worldgen_frames))
    lines.append("[leaf_parents]")
    for (leaf, parent), count in sorted(
            leaf_parents.items(),
            key=lambda item: (-item[1], display_method(item[0][0])))[:25]:
        lines.append(f"pair\t{count}\t{display_method(leaf)} <- {display_method(parent)}")
    lines.append("[threadlocal_callers]")
    lines.extend(f"tlcaller\t{count}\t{display_method(key)}" for key, count in top_items(tl_callers, limit=15))
    for context in contexts:
        lines.append(f"[under_{context}]")
        lines.extend(
            f"context\t{count}\t{display_method(key)}"
            for key, count in top_items(context_leaves[context], limit=10))

    report = "\n".join(lines) + "\n"
    destination.write_text(report)
    print(report, end="")


if __name__ == "__main__":
    main()
