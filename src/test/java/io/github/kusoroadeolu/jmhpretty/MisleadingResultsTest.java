package io.github.kusoroadeolu.jmhpretty;

import io.github.kusoroadeolu.clique.Clique;
import io.github.kusoroadeolu.clique.configuration.TableType;
import io.github.kusoroadeolu.jmhpretty.engine.ResultRenderer;
import io.github.kusoroadeolu.jmhpretty.model.*;
import io.github.kusoroadeolu.jmhpretty.utils.FileUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The fixtures are real JMH output with the raw data removed; the file name ends with the JMH version. */
class MisleadingResultsTest {

    @BeforeAll
    static void plainText() {
        Clique.disableCliqueColors();
    }

    @Test
    void eachModeGetsItsOwnTable() {
        ParsedRun run = parse("modes-1.37");

        assertEquals(List.of(Mode.THRPT, Mode.AVGT, Mode.SAMPLE, Mode.SS),
                run.groups().stream().map(g -> g.variants().getFirst().mode()).toList());

        String output = render(run, false);
        assertTrue(output.contains("b.Plain.concat (thrpt)"), output);
        assertTrue(output.contains("b.Plain.concat (avgt)"), output);
        assertTrue(output.contains("Score (ops/s)"), output);
        assertTrue(output.contains("Score (s/op)"), output);
    }

    @Test
    void tinyScoresAreNotRoundedToZero() {
        assertFalse(render(parse("modes-1.37"), false).contains("0.000000 ±"));
    }

    @Test
    void titleStaysPlainWhenThereIsOnlyOneMode() {
        assertFalse(render(parse("params-gc-1.37"), false).contains("(thrpt)"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"params-gc-1.36", "params-gc-1.37"})
    void allocationColumnIsShownForOldAndNewJmh(String fixture) {
        assertTrue(render(parse(fixture), false).contains("alloc (B/op)"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"sample-1.36", "sample-1.37"})
    void percentilesAreNotMistakenForGroupRoles(String fixture) {
        for (BenchmarkVariantResult v : parse(fixture).groups().getFirst().variants()) {
            assertEquals(List.of(), v.roles());
            assertEquals(List.of(), v.counters());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"group-sample-1.36", "group-sample-1.37"})
    void realGroupRolesAreKept(String fixture) {
        BenchmarkVariantResult v = parse(fixture).groups().getFirst().variants().getFirst();
        assertEquals(List.of("read", "write"), v.roles().stream().map(GroupRole::name).toList());
    }

    @Test
    void auxCountersAreNotLabelledAsRoles() {
        String output = render(parse("aux-counters-1.37"), false);
        assertTrue(output.contains("Metric"), output);
        assertTrue(output.contains("overall"), output);
        assertFalse(output.contains("Role"), output);
        assertFalse(output.contains("aggregate"), output);
    }

    @Test
    void singleIterationRunIsNotRanked() {
        String output = render(parse("single-iteration-1.37"), false);
        assertTrue(output.contains("1.00x ?"), output);
        assertFalse(output.contains("slower  │"), output);
    }

    @Test
    void countersAreRankedInsideOneSizeOnly() {
        ParsedRun run = new ParsedRun(List.of(new BenchmarkGroup("b.A", List.of("impl", "size"), List.of(
                variant("X", "1", 10), variant("Y", "1", 20),
                variant("X", "9", 1000), variant("Y", "9", 2000)))));

        Clique.enableCliqueColors();
        try {
            String output = render(run, true);
            String counters = output.substring(output.indexOf("(counters)"));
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
        return new BenchmarkVariantResult(Map.of("impl", impl, "size", size), Mode.AVGT, score, 1.0, unit,
                percentiles, List.of(), List.of(counter));
    }

    private static String render(ParsedRun run, boolean counters) {
        return new ResultRenderer(false, counters, Set.of(), RenderTheme.DEFAULT).buildOutput(run, TableType.COMPACT, true);
    }

    private static ParsedRun parse(String fixture) {
        try {
            return FileUtils.readJmhJson(Path.of(
                    MisleadingResultsTest.class.getResource("/" + fixture + ".json").toURI()).toString());
        } catch (URISyntaxException e) {
            throw new AssertionError(e);
        }
    }
}
