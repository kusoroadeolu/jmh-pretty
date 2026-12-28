package io.github.kusoroadeolu.jmhpretty;

import io.github.kusoroadeolu.clique.Clique;
import io.github.kusoroadeolu.clique.configuration.TableType;
import io.github.kusoroadeolu.jmhpretty.engine.ResultRenderer;
import io.github.kusoroadeolu.jmhpretty.model.*;
import io.github.kusoroadeolu.jmhpretty.mapper.RawResultMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Metric names and units are copied from real JMH 1.36 and 1.37 output. "·" is the separator 1.36 used. */
class MisleadingResultsTest {

    private static final String ALL_MODES = json(
            entry("thrpt", "X", 57394460.12, "28977.6", "ops/s"),
            entry("avgt", "X", 0.00000001428, "0.00000000072", "s/op"),
            entry("sample", "X", 0.0000001499, "0.0000000262", "s/op"),
            entry("ss", "X", 0.000007, "0.000001", "s/op"));

    @BeforeAll
    static void plainText() {
        Clique.disableCliqueColors();
    }

    @Test
    void eachModeGetsItsOwnTable() {
        ParsedRun run = parse(ALL_MODES);

        assertEquals(List.of(Mode.THRPT, Mode.AVGT, Mode.SAMPLE, Mode.SS),
                run.groups().stream().map(g -> g.variants().getFirst().mode()).toList());

        String output = render(run, false);
        assertTrue(output.contains("Plain.concat thrpt"), output);
        assertTrue(output.contains("Plain.concat avgt"), output);
        assertTrue(output.contains("Score (ops/s)"), output);
        assertTrue(output.contains("Score (s/op)"), output);
    }

    @Test
    void tinyScoresAreNotRoundedToZero() {
        assertFalse(render(parse(ALL_MODES), false).contains("0.000000 ±"));
    }

    /** Scores from a real producer/consumer run, where queueEmpty and successfulDeq are @AuxCounters. */
    @Test
    void countersAreNotRankedButRolesAre() {
        String output = render(parse(json(
                threads(4, entry("thrpt", "X", 12.0, "0.1", "ops/us", metric("consumer", 8.5, "ops/us"),
                        metric("producer", 3.5, "ops/us"), metric("queueEmpty", 6.25, "ops/us"), metric("successfulDeq", 2.5, "ops/us"))),
                threads(4, entry("thrpt", "Y", 40.0, "0.1", "ops/us", metric("consumer", 25.5, "ops/us"),
                        metric("producer", 14.5, "ops/us"), metric("queueEmpty", 19.25, "ops/us"), metric("successfulDeq", 7.0, "ops/us"))))), false);
        assertTrue(output.contains("* 25.500") && output.contains("* 14.500"), output);
        assertFalse(output.contains("* 19.250") || output.contains("* 7.000") || output.contains("* 40.000"), output);
    }

    @Test
    void rolesAreFoundInAverageTimeModeWhateverTheThreadSplit() {
        // One consumer thread and three producer threads: (0.25619473422105954 + 3 * 0.7358236922965018) / 4
        String output = render(parse(json(
                threads(4, entry("avgt", "X", 0.6159164527776413, "0.001", "us/op", metric("consumer", 0.25619473422105954, "us/op"),
                        metric("producer", 0.7358236922965018, "us/op"), metric("queueEmpty", 0.9719118803900297, "us/op"))),
                threads(4, entry("avgt", "Y", 7.0, "0.001", "us/op", metric("consumer", 4.0, "us/op"),
                        metric("producer", 8.0, "us/op"), metric("queueEmpty", 9.5, "us/op"))))), false);
        assertTrue(output.contains("≈ 0.256") || output.contains("* 0.256"), output);
        assertFalse(output.contains("* 0.972") || output.contains("≈ 0.972"), output);
    }

    @Test
    void countersOfAPlainBenchmarkLeaveTheOverallScoreRanked() {
        String output = render(parse(json(
                entry("thrpt", "X", 100, "1", "ops/s", metric("hits", 75, "ops/s"), metric("misses", 25, "ops/s")),
                entry("thrpt", "Y", 200, "1", "ops/s", metric("hits", 110, "ops/s"), metric("misses", 90, "ops/s")))), false);
        assertTrue(output.contains("* 200.00"), output);
        assertFalse(output.contains("* 110.00") || output.contains("* 90.00"), output);
    }

    @Test
    void anAlmostZeroCounterDoesNotAddDecimalsToTheWholeTable() {
        String output = render(parse(json(entry("thrpt", "X", 12.0298495, "1.8847746", "ops/us",
                metric("consumer", 4.2529827, "ops/us"), metric("queueEmpty", 0.0005231, "ops/us")))), false);
        assertTrue(output.contains("12.030 ± 1.885"), output);
        assertTrue(output.contains(" 4.253 ± "), output);
        assertTrue(output.contains(" 0.001 ± "), output);
    }

    @Test
    void titleStaysPlainWhenThereIsOnlyOneMode() {
        assertFalse(render(parse(json(entry("thrpt", "X", 100, "1", "ops/s"))), false).contains("thrpt"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"·gc.alloc.rate.norm", "gc.alloc.rate.norm"})
    void allocationColumnIsShownForOldAndNewJmh(String name) {
        String json = json(entry("thrpt", "X", 100, "1", "ops/s", metric(name, 16, "B/op")));
        assertTrue(render(parse(json), false).contains("alloc (B/op)"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"get·p0.50", "p0.50"})
    void percentilesAreNotMistakenForGroupRoles(String name) {
        BenchmarkVariantResult v = onlyResult(entry("sample", "X", 50, "1", "ns/op", metric(name, 36, "ns/op")));
        assertEquals(List.of(), v.roles());
        assertEquals(List.of(), v.counters());
    }

    @ParameterizedTest
    @ValueSource(strings = {"read·p0.50", "read:p0.50"})
    void realGroupRolesAreKept(String percentile) {
        BenchmarkVariantResult v = onlyResult(entry("sample", "X", 50, "1", "ns/op",
                metric("read", 40, "ns/op"), metric(percentile, 36, "ns/op"), metric("write", 60, "ns/op")));
        assertEquals(List.of("read", "write"), v.roles().stream().map(GroupRole::name).toList());
    }

    @Test
    void auxCountersAreNotLabelledAsRoles() {
        String output = render(parse(json(entry("thrpt", "X", 100, "1", "ops/s",
                metric("hits", 75, "ops/s"), metric("misses", 25, "ops/s")))), false);
        assertTrue(output.contains("Metric"), output);
        assertTrue(output.contains("overall"), output);
        assertFalse(output.contains("Role"), output);
        assertFalse(output.contains("aggregate"), output);
    }

    @Test
    void singleIterationRunIsNotRanked() {
        String output = render(parse(json(
                entry("avgt", "X", 2.9, "\"NaN\"", "ns/op"),
                entry("avgt", "Y", 3.3, "\"NaN\"", "ns/op"))), false);
        assertTrue(output.contains("2.900 ± NaN"), output);
        assertFalse(output.contains("* 2.900") || output.contains("≈ 2.900"), output);
    }

    @Test
    void countersAreRankedInsideOneSizeOnly() {
        ParsedRun run = new ParsedRun(List.of(new BenchmarkGroup("b.A", List.of("impl", "size"), List.of(
                variant("X", "1", 10), variant("Y", "1", 20),
                variant("X", "9", 1000), variant("Y", "9", 2000)))));

        Clique.enableCliqueColors();
        try {
            String output = render(run, true);
            String counters = output.substring(output.indexOf("A counters"));
            assertTrue(counters.contains(RenderTheme.DEFAULT.best().on("10.000")), counters);
            assertTrue(counters.contains(RenderTheme.DEFAULT.worst().on("20.000")), counters);
            assertTrue(counters.contains(RenderTheme.DEFAULT.best().on("1000.000")), counters);
            assertTrue(counters.contains(RenderTheme.DEFAULT.worst().on("2000.000")), counters);
        } finally {
            Clique.disableCliqueColors();
        }
    }

    private static BenchmarkVariantResult variant(String impl, String size, double score) {
        ScoreUnit unit = ScoreUnit.parse("ns/op");
        PercentileSet percentiles = PercentileSet.degenerate(score);
        GroupRole counter = new GroupRole("instructions", score, 1.0, ScoreUnit.parse("#/op"), percentiles);
        return new BenchmarkVariantResult(Map.of("impl", impl, "size", size), Mode.AVGT, 1, Map.of(), score, 1.0, unit,
                percentiles, List.of(), List.of(counter));
    }

    private static String render(ParsedRun run, boolean counters) {
        return new ResultRenderer(false, counters, Set.of(), RenderTheme.DEFAULT).buildOutput(run, TableType.COMPACT, true);
    }

    private static BenchmarkVariantResult onlyResult(String entry) {
        return parse(json(entry)).groups().getFirst().variants().getFirst();
    }

    private static ParsedRun parse(String json) {
        try {
            return RawResultMapper.parse(new StringReader(json));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static String json(String... entries) {
        return "[" + String.join(",", entries) + "]";
    }

    private static String entry(String mode, String impl, double score, String error, String unit, String... secondary) {
        return """
                {"benchmark": "b.Plain.concat", "mode": "%s", "params": {"impl": "%s"},
                 "primaryMetric": {"score": %s, "scoreError": %s, "scoreUnit": "%s"},
                 "secondaryMetrics": {%s}}""".formatted(mode, impl, score, error, unit, String.join(",", secondary));
    }

    private static String threads(int threads, String entry) {
        return entry.replace("\"mode\"", "\"threads\": " + threads + ", \"mode\"");
    }

    private static String metric(String name, double score, String unit) {
        return """
                "%s": {"score": %s, "scoreError": 1, "scoreUnit": "%s"}""".formatted(name, score, unit);
    }
}
