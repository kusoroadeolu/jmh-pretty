package io.github.kusoroadeolu.jmhpretty;

import io.github.kusoroadeolu.clique.Clique;
import io.github.kusoroadeolu.clique.configuration.TableType;
import io.github.kusoroadeolu.jmhpretty.engine.ResultRenderer;
import io.github.kusoroadeolu.jmhpretty.model.ParsedRun;
import io.github.kusoroadeolu.jmhpretty.model.Percentile;
import io.github.kusoroadeolu.jmhpretty.model.RenderTheme;
import io.github.kusoroadeolu.jmhpretty.utils.FileUtils;
import io.github.kusoroadeolu.jmhpretty.utils.ParseFailedException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Several result files printed together, with the scores of a real stack benchmark. */
class SweepTest {

    @TempDir
    Path dir;

    @BeforeAll
    static void plainText() {
        Clique.disableCliqueColors();
    }

    @Test
    void threadCountsBecomeRowsAndImplementationsBecomeColumns() throws IOException {
        saveSweep();
        String output = render(dir.toString(), null);

        assertRow(output, "Threads", "Rendezvous", "TreiberWithBackoff");
        assertRow(output, "1", "≈ 12.321 ± 0.435", "≈ 12.632 ± 0.313");
        assertRow(output, "2", "11.873 ± 0.252", "* 13.324 ± 0.344");
        assertRow(output, "16", "* 21.297 ± 0.728", "12.044 ± 0.409");
        assertTrue(output.contains(" StackBenchmark.pool (ops/us) "), output);
        assertTrue(output.indexOf("13.324") < output.indexOf("21.297"), "2 threads should come before 16:\n" + output);
    }

    @Test
    void patternsAreExpandedByTheToolItself() throws IOException {
        saveSweep();
        assertEquals(render(dir.toString(), null), render(dir + "/jmh-*threads.json", null));
        assertThrows(ParseFailedException.class, () -> FileUtils.readAll(List.of(dir + "/nothing-*.json")));
    }

    @Test
    void aFolderMayHoldOtherJsonFiles() throws IOException {
        saveSweep();
        String expected = render(dir.toString(), null);
        Files.writeString(dir.resolve("package.json"), "{}");
        assertEquals(expected, render(dir.toString(), null));
        assertThrows(ParseFailedException.class, () -> FileUtils.readAll(List.of(dir.resolve("package.json").toString())));
    }

    @Test
    void oneFileHasNoThreadsColumn() throws IOException {
        saveSweep();
        String output = render(dir.resolve("jmh-1threads.json").toString(), null);
        assertFalse(output.contains("Threads"), output);
        assertRow(output, "Rendezvous", "≈ 12.321 ± 0.435");
    }

    @Test
    void theSameResultInTwoFilesIsToldApartByFileName() throws IOException {
        save("before", entry("thrpt", 1, "Rendezvous", 10, 0.1, 0));
        save("after", entry("thrpt", 1, "Rendezvous", 20, 0.1, 0));
        String output = render(dir.toString(), null);
        assertRow(output, "Rendezvous", "after", "* 20.000 ± 0.100");
        assertRow(output, "before", "10.000 ± 0.100");
    }

    @Test
    void sampleModeStacksPercentilesUnlessOneIsPicked() throws IOException {
        for (int t : new int[]{1, 2}) {
            save("s" + t, entry("sample", t, "Rendezvous", 94, 1.2, 140), entry("sample", t, "TreiberWithBackoff", 80, 1.4, 151 * t));
        }

        String stacked = render(dir.toString(), null);
        assertRow(stacked, "Threads", "Type", "Mean (ops/us)", "p50", "p99", "p99.9", "max");

        String grid = render(dir.toString(), Percentile.P99);
        assertTrue(grid.contains("StackBenchmark.pool p99"), grid);
        assertRow(grid, "Threads", "Rendezvous", "TreiberWithBackoff");
        assertFalse(grid.contains("±"), grid);
    }

    @Test
    void aRealThreadsParamKeepsItsName() throws IOException {
        save("a", entry("thrpt", 1, "X", 10, 0.1, 0).replace("\"Type\"", "\"threads\": \"7\", \"Type\""));
        save("b", entry("thrpt", 2, "X", 10, 0.1, 0).replace("\"Type\"", "\"threads\": \"7\", \"Type\""));
        assertEquals(List.of("threads", "Type", "jmh threads"), FileUtils.readAll(List.of(dir.toString())).groups().getFirst().paramKeys());
    }

    private void saveSweep() throws IOException {
        save("jmh-1threads", entry("thrpt", 1, "Rendezvous", 12.321, 0.435, 0), entry("thrpt", 1, "TreiberWithBackoff", 12.632, 0.313, 0));
        save("jmh-2threads", entry("thrpt", 2, "Rendezvous", 11.873, 0.252, 0), entry("thrpt", 2, "TreiberWithBackoff", 13.324, 0.344, 0));
        save("jmh-16threads", entry("thrpt", 16, "Rendezvous", 21.297, 0.728, 0), entry("thrpt", 16, "TreiberWithBackoff", 12.044, 0.409, 0));
    }

    private void save(String name, String... entries) throws IOException {
        Files.writeString(dir.resolve(name + ".json"), "[" + String.join(",", entries) + "]");
    }

    private static String entry(String mode, int threads, String type, double score, double error, double p99) {
        return """
                {"benchmark": "io.github.tofa.StackBenchmark.pool", "mode": "%s", "threads": %d, "params": {"Type": "%s"},
                 "primaryMetric": {"score": %s, "scoreError": %s, "scoreUnit": "ops/us", "scorePercentiles": {"99.0": %s}}}"""
                .formatted(mode, threads, type, score, error, p99);
    }

    private static String render(String input, Percentile metric) {
        ParsedRun run = FileUtils.readAll(List.of(input));
        return new ResultRenderer(false, false, Set.of(), metric, RenderTheme.DEFAULT).buildOutput(run, TableType.COMPACT, true);
    }

    /** Some line holds exactly these cells, in this order. */
    private static void assertRow(String output, String... cells) {
        String expected = String.join(" ", cells);
        assertTrue(output.lines().map(l -> l.replace("│", "").trim().replaceAll(" +", " ")).anyMatch(expected::equals),
                "No row \"" + expected + "\" in:\n" + output);
    }
}
