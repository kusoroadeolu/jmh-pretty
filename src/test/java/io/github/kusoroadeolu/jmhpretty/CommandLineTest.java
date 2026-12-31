package io.github.kusoroadeolu.jmhpretty;

import io.github.kusoroadeolu.clique.Clique;
import io.github.kusoroadeolu.jmhpretty.engine.MarkdownExporter;
import io.github.kusoroadeolu.jmhpretty.engine.ResultRenderer;
import io.github.kusoroadeolu.jmhpretty.model.RenderTheme;
import io.github.kusoroadeolu.jmhpretty.utils.FileUtils;
import io.github.kusoroadeolu.jmhpretty.utils.ParseFailedException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CommandLineTest {

    private static final String RESULTS = """
            [{"benchmark": "b.A", "mode": "avgt", "params": {"impl": "[red]"},
              "primaryMetric": {"score": 100, "scoreError": 1, "scoreUnit": "ns/op"}},
             {"benchmark": "b.A", "mode": "avgt", "params": {"impl": "int[]"},
              "primaryMetric": {"score": 300, "scoreError": 1, "scoreUnit": "ns/op"}}]""";

    @TempDir
    Path dir;

    private record Output(String out, String err) {}

    @BeforeAll
    static void plainText() {
        Clique.disableCliqueColors();
    }

    @Test
    void helpGoesToStandardOutput() throws IOException {
        Output output = run("--help");
        assertTrue(output.out().contains("--compare-by"), output.out());
        assertEquals("", output.err());
    }

    @Test
    void doesNotClearTheScreen() throws IOException {
        assertFalse(run(results(RESULTS)).out().contains("\033[2J"));
    }

    @Test
    void paramValuesWithBracketsAreShownAsWritten() throws IOException {
        String out = run(results(RESULTS)).out();
        assertTrue(out.contains("[red]"), out);
        assertTrue(out.contains("int[]"), out);
    }

    @Test
    void compareByIgnoresCaseAndWarnsAboutUnknownNames() throws IOException {
        assertEquals("", run(results(RESULTS), "--compare-by", "Impl").err());

        String err = run(results(RESULTS), "--compare-by", "imp").err();
        assertTrue(err.contains("'imp'") && err.contains("Available: impl"), err);
    }

    @Test
    void emptyResultsAreReported() throws IOException {
        Output output = run(results("[]"));
        assertEquals("", output.out());
        assertTrue(output.err().contains("No benchmark results"), output.err());
    }

    @Test
    void markdownHasHeadingsAndNoColors() throws IOException {
        Clique.enableCliqueColors();
        try {
            String out = run(results(RESULTS.replace("int[]", "a|b")), "--markdown").out();
            assertTrue(out.contains("### b.A" + System.lineSeparator() + System.lineSeparator() + "|"), out);
            assertTrue(out.contains("[red]"), out);
            assertTrue(out.contains("a\\|b"), out);
            assertFalse(out.contains("\033"), out);
            assertFalse(out.contains("green"), out);
        } finally {
            Clique.disableCliqueColors();
        }
    }

    @Test
    void markdownExportCreatesTheFileAndThenAppends() throws IOException {
        Path md = dir.resolve("out.md");
        ResultRenderer renderer = new ResultRenderer(false, false, Set.of(), RenderTheme.DEFAULT);
        MarkdownExporter.exportToFile(results(RESULTS), md.toString(), renderer);
        MarkdownExporter.exportToFile(results(RESULTS), md.toString(), renderer);
        assertEquals(2, Files.readString(md).split("### b.A", -1).length - 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "[1]", "[{\"benchmark\":", "Benchmark Mode Cnt", "[{\"benchmark\": \"b.A\", \"mode\": \"avgt\", \"params\": 5}]"})
    void brokenFilesGiveAReadableError(String content) throws IOException {
        String file = results(content);
        ParseFailedException e = assertThrows(ParseFailedException.class, () -> FileUtils.readJmhJson(file));
        assertTrue(e.getMessage().contains(file), e.getMessage());
    }

    private String results(String json) throws IOException {
        return Files.writeString(dir.resolve("results.json"), json).toString();
    }

    private static Output run(String... args) {
        PrintStream realOut = System.out;
        PrintStream realErr = System.err;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
        try {
            Main.main(args);
        } finally {
            System.setOut(realOut);
            System.setErr(realErr);
        }
        return new Output(out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }
}
