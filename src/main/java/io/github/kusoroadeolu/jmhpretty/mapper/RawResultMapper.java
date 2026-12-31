package io.github.kusoroadeolu.jmhpretty.mapper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.kusoroadeolu.jmhpretty.model.*;

import java.io.IOException;
import java.io.Reader;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Parses JMH's `-rf json` output into the lean internal model.
 * <p>
 * Uses Gson's tree API (JsonObject/JsonArray) rather than fixed-shape POJOs,
 * since JMH JSON has some optional/nullable fields (error, params, secondaryMetrics)
 * that are easier to handle defensively as a tree.
 * <p>
 * Deliberately does NOT parse: RunMetadata fields (jvm, jdkVersion, vmVersion,
 * jmhVersion, warmup/measurement iteration counts, jvmArgs), rawData, rawDataHistogram,
 * scoreConfidence. secondaryMetrics IS parsed, into GroupRole, for @Group benchmarks.
 */
public final class RawResultMapper {

    private static final String MODE = "mode";
    private static final String BENCHMARK = "benchmark";
    private static final String PARAMS = "params";
    private static final String THREADS = "threads";
    private static final String PRIMARY_METRIC = "primaryMetric";
    private static final String SCORE = "score";
    private static final String SCORE_ERROR = "scoreError";
    private static final String SCORE_UNIT = "scoreUnit";
    private static final String SCORE_PERCENTILES = "scorePercentiles";
    private static final String SECONDARY_METRICS = "secondaryMetrics";
    private static final String JFR = "jfr";
    private static final String NaN = "NaN";
    /** Percentiles JMH repeats as secondary metrics: "p0.50", "read:p0.50" (1.37) or "read\u00b7p0.50" (1.36 and older). */
    private static final Pattern PERCENTILE_DUMP = Pattern.compile("(?:.*[:\\u00b7])?p\\d+\\.\\d+");
    private static final String LEGACY_PROFILER_PREFIX = "\u00b7";

    /** Scores are only comparable when all three match, so these decide which results share a table. */
    private record GroupKey(String benchmarkName, Mode mode, String scoreUnit) {}

    /** JMH field -> the name to show for it. Only settings that affect how far a score can be trusted. */
    private static final Map<String, String> SETTINGS = new LinkedHashMap<>();
    static {
        SETTINGS.put("forks", "forks");
        SETTINGS.put("warmupIterations", "warmup iterations");
        SETTINGS.put("warmupTime", "warmup time");
        SETTINGS.put("measurementIterations", "measurement iterations");
        SETTINGS.put("measurementTime", "measurement time");
        SETTINGS.put("jdkVersion", "JDK version");
    }

    private RawResultMapper() {}

    public static ParsedRun parse(Reader jsonReader) throws IOException {
        JsonElement root = JsonParser.parseReader(jsonReader);
        if (!root.isJsonArray()) {
            throw new IllegalArgumentException("Expected top-level JSON array from JMH -rf json output.");
        }
        JsonArray entries = root.getAsJsonArray();

        SequencedMap<GroupKey, List<String>> paramKeysByGroup = new LinkedHashMap<>();
        SequencedMap<GroupKey, List<BenchmarkVariantResult>> variantsByGroup = new LinkedHashMap<>();

        for (JsonElement elem : entries) {
            JsonObject obj = elem.getAsJsonObject();
            String benchmarkName = requiredString(obj, BENCHMARK);
            Mode mode = Mode.fromJmhCode(requiredString(obj, MODE));

            Map<String, String> params = parseParams(obj.getAsJsonObject(PARAMS));

            JsonObject primary = obj.getAsJsonObject(PRIMARY_METRIC);

            if (primary == null) throw new IllegalArgumentException("Missing primaryMetric for benchmark: " + benchmarkName);


            double score = requiredDouble(primary, SCORE);
            Double error = optionalDouble(primary, SCORE_ERROR);
            ScoreUnit scoreUnit = ScoreUnit.parse(requiredString(primary, SCORE_UNIT));

            PercentileSet percentiles = parsePercentiles(primary.getAsJsonObject(SCORE_PERCENTILES), score);

            List<GroupRole> secondary = parseSecondaryMetrics(obj.getAsJsonObject(SECONDARY_METRICS));
            List<GroupRole> roles = new ArrayList<>();
            List<GroupRole> counters = new ArrayList<>();
            for (GroupRole r : secondary) {
                if (r.scoreUnit().raw().equalsIgnoreCase(scoreUnit.raw())) roles.add(r);
                else counters.add(r);
            }

            BenchmarkVariantResult variant = new BenchmarkVariantResult(
                    params, mode, optionalInt(obj, THREADS, 1), parseSettings(obj), score, error, scoreUnit, percentiles, roles, counters
            );

            GroupKey groupKey = new GroupKey(benchmarkName, mode, scoreUnit.raw());
            variantsByGroup.computeIfAbsent(groupKey, k -> new ArrayList<>()).add(variant);

            List<String> paramKeys = paramKeysByGroup.computeIfAbsent(groupKey, k -> new ArrayList<>());
            for (String key : params.keySet()) {
                if (!paramKeys.contains(key)) paramKeys.add(key);
            }
        }

        List<BenchmarkGroup> groups = new ArrayList<>();
        variantsByGroup.forEach((key, variants) ->
                groups.add(new BenchmarkGroup(key.benchmarkName(), paramKeysByGroup.get(key), variants)));
        return new ParsedRun(groups);
    }

    private static Map<String, String> parseSettings(JsonObject obj) {
        Map<String, String> out = new LinkedHashMap<>();
        SETTINGS.forEach((field, name) -> {
            JsonElement el = obj.get(field);
            if (el != null && !el.isJsonNull()) out.put(name, el.getAsString());
        });
        return out;
    }

    private static Map<String, String> parseParams(JsonObject paramsObj) {
        if (paramsObj == null) return Map.of();

        LinkedHashMap<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : paramsObj.entrySet()) {
            out.put(e.getKey(), e.getValue().getAsString());
        }
        return out;
    }

    private static boolean isRedundantPercentileDump(String key) {
        return PERCENTILE_DUMP.matcher(key).matches();
    }

    /** JMH 1.37 renamed profiler metrics from "\u00b7gc.alloc.rate" to "gc.alloc.rate"; use the new form for both. */
    private static String metricName(String key) {
        return key.startsWith(LEGACY_PROFILER_PREFIX) ? key.substring(LEGACY_PROFILER_PREFIX.length()) : key;
    }

    private static boolean isJfr(String key) {
        return key.equalsIgnoreCase(JFR);
    }

    private static List<GroupRole> parseSecondaryMetrics(JsonObject secondaryObj) {
        if (secondaryObj == null || secondaryObj.entrySet().isEmpty()) return List.of();

        List<GroupRole> out = new ArrayList<>();
        for (Map.Entry<String, JsonElement> e : secondaryObj.entrySet()) {
            String name = e.getKey();
            if (isRedundantPercentileDump(name) || isJfr(name)) continue;

            JsonObject obj = e.getValue().getAsJsonObject();
            double score = requiredDouble(obj, SCORE);
            Double error = optionalDouble(obj, SCORE_ERROR);
            ScoreUnit unit = ScoreUnit.parse(requiredString(obj, SCORE_UNIT));
            PercentileSet percentiles = parsePercentiles(obj.getAsJsonObject(SCORE_PERCENTILES), score);
            out.add(new GroupRole(metricName(name), score, error, unit, percentiles));
        }
        return out;
    }

    private static PercentileSet parsePercentiles(JsonObject percentilesObj, double fallbackScore) {
        if (percentilesObj == null || percentilesObj.entrySet().isEmpty()) return PercentileSet.degenerate(fallbackScore);

        return new PercentileSet(
                percentileOrFallback(percentilesObj, "0.0", fallbackScore),
                percentileOrFallback(percentilesObj, "50.0", fallbackScore),
                percentileOrFallback(percentilesObj, "90.0", fallbackScore),
                percentileOrFallback(percentilesObj, "95.0", fallbackScore),
                percentileOrFallback(percentilesObj, "99.0", fallbackScore),
                percentileOrFallback(percentilesObj, "99.9", fallbackScore),
                percentileOrFallback(percentilesObj, "99.99", fallbackScore),
                percentileOrFallback(percentilesObj, "99.999", fallbackScore),
                percentileOrFallback(percentilesObj, "99.9999", fallbackScore),
                percentileOrFallback(percentilesObj, "100.0", fallbackScore)
        );
    }

    private static double percentileOrFallback(JsonObject obj, String key, double fallback) {
        JsonElement el = obj.get(key);
        return el == null || el.isJsonNull() ? fallback : el.getAsDouble();
    }

    private static String requiredString(JsonObject obj, String field) {
        JsonElement el = obj.get(field);
        if (el == null || el.isJsonNull()) throw new IllegalArgumentException("Missing required field '" + field + "' in JMH JSON entry.");
        return el.getAsString();
    }

    private static double requiredDouble(JsonObject obj, String field) {
        JsonElement el = obj.get(field);
        if (el == null || el.isJsonNull()) throw new IllegalArgumentException("Missing required field '" + field + "' in JMH JSON entry.");
        return el.getAsDouble();
    }

    private static int optionalInt(JsonObject obj, String field, int fallback) {
        JsonElement el = obj.get(field);
        return el == null || el.isJsonNull() ? fallback : el.getAsInt();
    }

    private static Double optionalDouble(JsonObject obj, String field) {
        JsonElement el = obj.get(field);
        if (el == null || el.isJsonNull()) return null;

        String s = el.getAsString();
        if (NaN.equalsIgnoreCase(s)) return null;

        try {
            return el.getAsDouble();
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
