package io.github.kusoroadeolu.jmhpretty.engine;

import io.github.kusoroadeolu.jmhpretty.model.BenchmarkVariantResult;
import io.github.kusoroadeolu.jmhpretty.model.GroupRole;
import io.github.kusoroadeolu.jmhpretty.model.Mode;

import java.util.*;

/**
 * Tells @Group roles from @AuxCounters, which JMH saves side by side without a label.
 * <p>
 * Only roles add up to the overall score: their sum in throughput mode, and their average weighted by threads in
 * average time mode. Counters must not be ranked, because a higher "queueEmpty" is not better. The other modes have
 * no counters.
 */
final class RoleFinder {

    private static final double TOLERANCE = 1e-9; // JMH writes scores in full, so only rounding can differ
    private static final int MAX_METRICS = 10;    // keeps the search short
    private static final int MAX_AVERAGED_ROLES = 4;

    private RoleFinder() {}

    /** The names that are certainly roles, or an empty set if that can't be told. */
    static Set<String> find(List<BenchmarkVariantResult> variants) {
        Set<String> names = new LinkedHashSet<>();
        for (BenchmarkVariantResult v : variants) for (GroupRole r : v.roles()) names.add(r.name());

        Mode mode = variants.getFirst().mode();
        if (mode != Mode.THRPT && mode != Mode.AVGT) return names;
        if (names.size() > MAX_METRICS) return Set.of();

        // Fewest first: counters that split one role, such as hits and misses, also add up when they replace it.
        int max = mode == Mode.AVGT ? Math.min(MAX_AVERAGED_ROLES, names.size()) : names.size();
        for (int size = 2; size <= max; size++) {
            List<Set<String>> found = new ArrayList<>();
            search(new ArrayList<>(names), 0, size, new ArrayDeque<>(), variants, found);
            if (found.size() == 1) return found.getFirst();
            if (found.size() > 1) return Set.of();
        }
        return Set.of();
    }

    private static void search(List<String> names, int from, int size, Deque<String> picked,
                               List<BenchmarkVariantResult> variants, List<Set<String>> found) {
        if (picked.size() == size) {
            if (variants.stream().allMatch(v -> makesUpOverallScore(v, picked))) found.add(Set.copyOf(picked));
            return;
        }
        for (int i = from; i < names.size(); i++) {
            picked.addLast(names.get(i));
            search(names, i + 1, size, picked, variants, found);
            picked.removeLast();
        }
    }

    private static boolean makesUpOverallScore(BenchmarkVariantResult v, Collection<String> names) {
        double[] scores = v.roles().stream().filter(r -> names.contains(r.name())).mapToDouble(GroupRole::score).toArray();
        // Each role runs on its own thread, so there can't be more roles than threads.
        if (scores.length != names.size() || scores.length > v.threads()) return false;

        if (v.mode() == Mode.THRPT) return same(Arrays.stream(scores).sum(), v.score());
        return averagesTo(scores, 0, v.threads(), v.score() * v.threads(), v.score() * v.threads());
    }

    /** Whether some split of the threads over the roles gives the overall average. JMH does not save the split. */
    private static boolean averagesTo(double[] scores, int role, int threadsLeft, double left, double total) {
        if (role == scores.length - 1) return Math.abs(scores[role] * threadsLeft - left) <= TOLERANCE * Math.abs(total);

        int rolesAfter = scores.length - role - 1;
        for (int threads = 1; threads <= threadsLeft - rolesAfter; threads++) {
            if (averagesTo(scores, role + 1, threadsLeft - threads, left - scores[role] * threads, total)) return true;
        }
        return false;
    }

    private static boolean same(double a, double b) {
        return Math.abs(a - b) <= TOLERANCE * Math.abs(b);
    }
}
