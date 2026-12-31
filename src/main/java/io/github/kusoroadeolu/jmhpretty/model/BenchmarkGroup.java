package io.github.kusoroadeolu.jmhpretty.model;

import java.util.List;

public record BenchmarkGroup(
        String benchmarkName,
        List<String> paramKeys,             // union across variants, first-encountered order
        List<BenchmarkVariantResult> variants,
        String fileKey,                     // the param that names the file, null unless files hold the same results
        boolean ranked                      // false when the results only share a table, such as unrelated methods
) {
    public BenchmarkGroup(String benchmarkName, List<String> paramKeys, List<BenchmarkVariantResult> variants) {
        this(benchmarkName, paramKeys, variants, null, true);
    }
}
