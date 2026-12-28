package io.github.kusoroadeolu.jmhpretty.engine;

import io.github.kusoroadeolu.jmhpretty.model.*;

import java.util.*;
import java.util.stream.Collectors;

/** Finds files that hold the same benchmark but measured it with other forks, iterations or JDK. */
public final class SettingsCheck {

    private SettingsCheck() {}

    private record Benchmark(String name, Mode mode) {}

    /** One line per setting that differs, such as "forks: 5 (jmh-1threads, jmh-2threads), 1 (jmh-4threads)". */
    public static List<String> differences(SequencedMap<String, ParsedRun> runsByFile) {
        // benchmark -> setting -> value -> files. Benchmarks are kept apart because each can have its own @Fork.
        Map<Benchmark, Map<String, Map<String, Set<String>>>> seen = new LinkedHashMap<>();
        runsByFile.forEach((file, run) -> {
            for (BenchmarkGroup group : run.groups()) {
                for (BenchmarkVariantResult v : group.variants()) {
                    var settings = seen.computeIfAbsent(new Benchmark(group.benchmarkName(), v.mode()), k -> new LinkedHashMap<>());
                    v.settings().forEach((name, value) -> settings
                            .computeIfAbsent(name, k -> new LinkedHashMap<>())
                            .computeIfAbsent(value, k -> new LinkedHashSet<>()).add(file));
                }
            }
        });

        Set<String> lines = new LinkedHashSet<>(); // the benchmarks of a file usually differ in the same way
        for (var settings : seen.values()) {
            settings.forEach((name, filesByValue) -> {
                if (filesByValue.size() < 2) return;
                lines.add(name + ": " + filesByValue.entrySet().stream()
                        .map(e -> e.getKey() + " (" + String.join(", ", e.getValue()) + ")")
                        .collect(Collectors.joining(", ")));
            });
        }
        return List.copyOf(lines);
    }
}
