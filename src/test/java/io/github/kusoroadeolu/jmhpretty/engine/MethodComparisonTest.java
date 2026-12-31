package io.github.kusoroadeolu.jmhpretty.engine;

import io.github.kusoroadeolu.clique.Clique;
import io.github.kusoroadeolu.clique.configuration.TableType;
import io.github.kusoroadeolu.jmhpretty.model.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class MethodComparisonTest {

    @BeforeAll
    static void plainText() {
        Clique.disableCliqueColors();
    }

    @Test
    void methodsWithOneResultEachShareATable() {
        ParsedRun run = run(group("b.Plain.concat", result(10)), group("b.Plain.format", result(50)), group("b.Other.x", result(1)));

        ParsedRun merged = MethodComparison.apply(run, Set.of());
        assertEquals(List.of("b.Plain", "b.Other.x"), names(merged));

        String output = render(run, Set.of());
        assertTrue(output.contains(" 10.000") && output.contains(" 50.000"), output);
        assertFalse(output.contains("* 10.000"), "methods should not be ranked unless asked:\n" + output);
        assertTrue(render(run, Set.of("method")).contains("* 10.000"), output);
        assertTrue(output.contains("Method"), output);
    }

    @Test
    void methodsWithSeveralResultsStaySeparateUnlessAsked() {
        ParsedRun run = run(
                group("b.M.get", result(10, "impl", "A"), result(20, "impl", "B")),
                group("b.M.put", result(30, "impl", "A"), result(80, "impl", "B")));

        assertEquals(List.of("b.M.get", "b.M.put"), names(MethodComparison.apply(run, Set.of())));
        assertEquals(List.of("b.M.get", "b.M.put"), names(MethodComparison.apply(run, Set.of("impl"))));
        assertEquals(List.of("b.M"), names(MethodComparison.apply(run, Set.of("Method"))));

        // Methods are ranked inside each impl, so there is one winner for A and one for B.
        String output = render(run, Set.of("method"));
        assertTrue(output.contains("* 10.000") && output.contains("* 20.000"), output);
    }

    @Test
    void differentUnitsAreNeverMerged() {
        BenchmarkVariantResult perSecond = new BenchmarkVariantResult(Map.of(), Mode.THRPT, 1, Map.of(), 5, 1.0,
                ScoreUnit.parse("ops/s"), PercentileSet.degenerate(5), List.of(), List.of());
        ParsedRun run = run(group("b.P.a", result(10)), group("b.P.b", perSecond));
        assertEquals(List.of("b.P.a", "b.P.b"), names(MethodComparison.apply(run, Set.of("method"))));
    }

    @Test
    void aRealParamNamedMethodIsLeftAlone() {
        ParsedRun run = run(group("b.P.a", result(10, "method", "GET")), group("b.P.b", result(20, "method", "GET")));
        assertEquals(run, MethodComparison.apply(run, Set.of("method")));
    }

    private static List<String> names(ParsedRun run) {
        return run.groups().stream().map(BenchmarkGroup::benchmarkName).toList();
    }

    private static String render(ParsedRun run, Set<String> compareBy) {
        return new ResultRenderer(false, false, compareBy, RenderTheme.DEFAULT).buildOutput(run, TableType.COMPACT, true);
    }

    private static ParsedRun run(BenchmarkGroup... groups) {
        return new ParsedRun(List.of(groups));
    }

    private static BenchmarkGroup group(String name, BenchmarkVariantResult... variants) {
        return new BenchmarkGroup(name, List.copyOf(variants[0].params().keySet()), List.of(variants));
    }

    private static BenchmarkVariantResult result(double score, String... param) {
        Map<String, String> params = param.length == 0 ? Map.of() : Map.of(param[0], param[1]);
        return new BenchmarkVariantResult(params, Mode.AVGT, 1, Map.of(), score, 0.1, ScoreUnit.parse("ns/op"),
                PercentileSet.degenerate(score), List.of(), List.of());
    }
}
