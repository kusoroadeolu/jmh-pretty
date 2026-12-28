package io.github.kusoroadeolu.jmhpretty.model;

import java.util.Arrays;
import java.util.List;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

public enum Percentile {
    P0("p0", PercentileSet::p00),
    P50("p50", PercentileSet::p50),
    P90("p90", PercentileSet::p90),
    P95("p95", PercentileSet::p95),
    P99("p99", PercentileSet::p99),
    P99_9("p99.9", PercentileSet::p99_9),
    P99_99("p99.99", PercentileSet::p99_99),
    P99_999("p99.999", PercentileSet::p99_999),
    P99_9999("p99.9999", PercentileSet::p99_9999),
    MAX("max", PercentileSet::p100);

    public static final List<Percentile> COMMON = List.of(P50, P99, P99_9, MAX);
    public static final List<Percentile> EVERY = List.of(values());

    private final String label;
    private final ToDoubleFunction<PercentileSet> value;

    Percentile(String label, ToDoubleFunction<PercentileSet> value) {
        this.label = label;
        this.value = value;
    }

    public String label() {
        return label;
    }

    public double of(PercentileSet percentiles) {
        return value.applyAsDouble(percentiles);
    }

    /** @throws IllegalArgumentException if there is no percentile with this label */
    public static Percentile fromLabel(String label) {
        for (Percentile p : values()) if (p.label.equalsIgnoreCase(label.trim())) return p;
        throw new IllegalArgumentException("unknown metric " + label + ". Use one of: "
                + Arrays.stream(values()).map(Percentile::label).collect(Collectors.joining(", ")));
    }
}
