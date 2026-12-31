package io.github.kusoroadeolu.jmhpretty.model;

import java.util.List;
import java.util.Map;

public record BenchmarkVariantResult(
        Map<String, String> params,   // never null; {} when no @Param
        Mode mode,
        int threads,
        Map<String, String> settings, // how it was measured (forks, iterations, JDK), by readable name
        double score,
        Double error,                 // null on "NaN" or absent field
        ScoreUnit scoreUnit,
        PercentileSet percentiles,    // always present; degenerate for thrpt/avgt/ss
        List<GroupRole> roles,        // empty for normal benchmarks
        List<GroupRole> counters      // profiler metrics and @AuxCounters; never null, usually empty
) {
    public boolean isGroupBenchmark() {
        return roles != null && !roles.isEmpty();
    }

    public BenchmarkVariantResult withParams(Map<String, String> newParams) {
        return new BenchmarkVariantResult(newParams, mode, threads, settings, score, error, scoreUnit, percentiles, roles, counters);
    }
}
