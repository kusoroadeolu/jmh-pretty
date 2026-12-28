package io.github.kusoroadeolu.jmhpretty.model;

public record PercentileSet(
        double p00, double p50, double p90, double p95,
        double p99, double p99_9, double p99_99, double p99_999,
        double p99_9999, double p100
) {
    public static PercentileSet degenerate(double score) {
        return new PercentileSet(score, score, score, score, score, score, score, score, score, score);
    }
}
