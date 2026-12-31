package io.github.kusoroadeolu.jmhpretty.engine;

import io.github.kusoroadeolu.jmhpretty.model.BenchmarkGroup;
import io.github.kusoroadeolu.jmhpretty.model.BenchmarkVariantResult;
import io.github.kusoroadeolu.jmhpretty.model.Mode;
import io.github.kusoroadeolu.jmhpretty.model.ParsedRun;

import java.util.*;

/**
 * Puts the benchmark methods of one class into one table, with the method name as an extra "method" param,
 * so the rest of the renderer compares methods the same way it compares any other param.
 * <p>
 * This happens when the user asks for it with {@code --compare-by method}, or on its own when each method has a
 * single result per thread count, because its own table would have nothing to compare.
 * In that second case the methods are not ranked, because they can be different workloads, such as burst and pool.
 */
public final class MethodComparison {

    public static final String METHOD_KEY = "method";

    private MethodComparison() {}

    private record ClassKey(String className, Mode mode, String scoreUnit) {}

    public static ParsedRun apply(ParsedRun run, Set<String> compareBy) {
        boolean requested = compareBy.stream().anyMatch(METHOD_KEY::equalsIgnoreCase);
        if (!requested && !compareBy.isEmpty()) return run;

        Map<ClassKey, List<BenchmarkGroup>> byClass = new LinkedHashMap<>();
        for (BenchmarkGroup group : run.groups()) {
            byClass.computeIfAbsent(classKey(group), k -> new ArrayList<>()).add(group);
        }

        List<BenchmarkGroup> out = new ArrayList<>();
        Set<ClassKey> merged = new HashSet<>();
        for (BenchmarkGroup group : run.groups()) {
            ClassKey key = classKey(group);
            List<BenchmarkGroup> methods = byClass.get(key);

            if (!canMerge(methods, requested)) out.add(group);
            else if (merged.add(key)) out.add(merge(key.className(), methods, requested));
        }
        return new ParsedRun(out);
    }

    private static boolean canMerge(List<BenchmarkGroup> methods, boolean requested) {
        if (methods.size() < 2) return false;
        for (BenchmarkGroup m : methods) {
            if (!requested && !hasOneResultPerThreadCount(m)) return false;
            if (m.variants().stream().anyMatch(BenchmarkVariantResult::isGroupBenchmark)) return false;
            if (m.paramKeys().stream().anyMatch(METHOD_KEY::equalsIgnoreCase)) return false; // a real @Param wins
        }
        return true;
    }

    private static boolean hasOneResultPerThreadCount(BenchmarkGroup method) {
        Set<Integer> threads = new HashSet<>();
        return method.variants().stream().allMatch(v -> threads.add(v.threads()));
    }

    private static BenchmarkGroup merge(String className, List<BenchmarkGroup> methods, boolean ranked) {
        Set<String> paramKeys = new LinkedHashSet<>();
        paramKeys.add(METHOD_KEY);
        List<BenchmarkVariantResult> variants = new ArrayList<>();

        for (BenchmarkGroup m : methods) {
            paramKeys.addAll(m.paramKeys());
            String method = m.benchmarkName().substring(m.benchmarkName().lastIndexOf('.') + 1);

            for (BenchmarkVariantResult v : m.variants()) {
                Map<String, String> params = new LinkedHashMap<>();
                params.put(METHOD_KEY, method);
                params.putAll(v.params());
                variants.add(v.withParams(params));
            }
        }
        return new BenchmarkGroup(className, List.copyOf(paramKeys), variants, null, ranked);
    }

    private static ClassKey classKey(BenchmarkGroup group) {
        String name = group.benchmarkName();
        BenchmarkVariantResult first = group.variants().getFirst();
        return new ClassKey(name.substring(0, Math.max(0, name.lastIndexOf('.'))), first.mode(), first.scoreUnit().raw());
    }
}
