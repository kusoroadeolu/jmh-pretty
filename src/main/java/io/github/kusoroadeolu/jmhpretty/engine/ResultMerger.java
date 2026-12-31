package io.github.kusoroadeolu.jmhpretty.engine;

import io.github.kusoroadeolu.jmhpretty.model.*;

import java.util.*;

/**
 * Joins the results of several files, such as one file per thread count, into one run.
 * <p>
 * JMH takes one thread count per run, so it is not a @Param. When it differs between results it is added as a
 * "threads" param, and the rest of the renderer treats it like any other. When two files hold the same benchmark with
 * the same params and threads, a "file" param tells them apart.
 */
public final class ResultMerger {

    public static final String THREADS_KEY = "threads";
    public static final String FILE_KEY = "file";

    private ResultMerger() {}

    /** Scores are only comparable when all three match. */
    private record GroupKey(String benchmarkName, Mode mode, String scoreUnit) {}

    private record Entry(String file, BenchmarkVariantResult result) {}

    private record Identity(Map<String, String> params, int threads) {}

    /** @param runsByFile the results of each file, under the name to show for it */
    public static ParsedRun merge(SequencedMap<String, ParsedRun> runsByFile) {
        Map<GroupKey, List<Entry>> entries = new LinkedHashMap<>();
        Map<GroupKey, Set<String>> paramKeys = new HashMap<>();
        Set<Integer> threadCounts = new HashSet<>();

        runsByFile.forEach((file, run) -> {
            for (BenchmarkGroup group : run.groups()) {
                for (BenchmarkVariantResult v : group.variants()) {
                    GroupKey key = new GroupKey(group.benchmarkName(), v.mode(), v.scoreUnit().raw());
                    entries.computeIfAbsent(key, k -> new ArrayList<>()).add(new Entry(file, v));
                    paramKeys.computeIfAbsent(key, k -> new LinkedHashSet<>()).addAll(group.paramKeys());
                    threadCounts.add(v.threads());
                }
            }
        });

        List<BenchmarkGroup> groups = new ArrayList<>();
        entries.forEach((key, list) -> {
            List<String> keys = new ArrayList<>(paramKeys.get(key));
            String threadsKey = threadCounts.size() > 1 ? addKey(keys, THREADS_KEY) : null;
            String fileKey = sameResultInSeveralFiles(list) ? addKey(keys, FILE_KEY) : null;

            List<BenchmarkVariantResult> variants = new ArrayList<>();
            for (Entry e : list) {
                Map<String, String> params = new LinkedHashMap<>(e.result().params());
                if (threadsKey != null) params.put(threadsKey, Integer.toString(e.result().threads()));
                if (fileKey != null) params.put(fileKey, e.file());
                variants.add(e.result().withParams(params));
            }
            groups.add(new BenchmarkGroup(key.benchmarkName(), keys, variants, fileKey, true));
        });
        return new ParsedRun(groups);
    }

    private static boolean sameResultInSeveralFiles(List<Entry> entries) {
        Map<Identity, String> firstFile = new HashMap<>();
        for (Entry e : entries) {
            String first = firstFile.putIfAbsent(new Identity(e.result().params(), e.result().threads()), e.file());
            if (first != null && !first.equals(e.file())) return true;
        }
        return false;
    }

    /** A real @Param can already have this name; ours then gets a "jmh " prefix. */
    private static String addKey(List<String> keys, String wanted) {
        String key = keys.stream().anyMatch(wanted::equalsIgnoreCase) ? "jmh " + wanted : wanted;
        keys.add(key);
        return key;
    }
}
