package io.github.kusoroadeolu.jmhpretty.engine;

import io.github.kusoroadeolu.clique.configuration.TableType;
import io.github.kusoroadeolu.jmhpretty.model.ParsedRun;
import io.github.kusoroadeolu.jmhpretty.utils.FileUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.regex.Pattern;

//TODO: Still experimental, working on making the api more cohesive
public final class MarkdownExporter {

    private static final Pattern ANSI = Pattern.compile("\033\\[[0-9;]*m");

    private MarkdownExporter() {}

    /** One heading and table per benchmark, without colors. */
    public static String toMarkdown(ParsedRun run, ResultRenderer builder) {
        return ANSI.matcher(builder.buildOutput(run, TableType.MARKDOWN, false)).replaceAll("");
    }

    /** Appends the tables to the file at {@code mdPath}, creating it if needed. */
    public static void exportToFile(String jsonPath, String mdPath, ResultRenderer builder) {
        ParsedRun run = FileUtils.readJmhJson(Objects.requireNonNull(jsonPath));
        Path p = FileUtils.toPath(mdPath);

        try {
            String gap = Files.exists(p) && Files.size(p) > 0 ? System.lineSeparator() + System.lineSeparator() : "";
            Files.writeString(p, gap + toMarkdown(run, builder), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new RuntimeException("Failed to write to path: " + p, e);
        }
    }
}
