package io.github.kusoroadeolu.jmhpretty;

import io.github.kusoroadeolu.jmhpretty.utils.FileUtils;
import io.github.kusoroadeolu.jmhpretty.utils.ParseFailedException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;


public class Main {
    private static final String USAGE = """
            Usage: java -jar jmh-pretty.jar <path-to-jmh-results.json> [options]

            Options:
              -v, --verbose                 show every percentile (sample mode only)
              -c, --counters                also show profiler metrics and other counters
                  --compare-by <a>[,<b>...] compare rows by these @Param names;
                                            "method" compares the methods of a class
              -m, --markdown                print Markdown tables, for example for a readme
              -h, --help                    show this help
            """;

    public static void main(String[] args) {
        if (args.length == 0) printUsageAndExit();

        String filePath = null;
        boolean verbose = false;
        boolean counters = false;
        boolean markdown = false;
        Set<String> compareBy = new LinkedHashSet<>();

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--help", "-h" -> {
                    System.out.print(USAGE);
                    return;
                }
                case "--verbose", "-v" -> verbose = true;
                case "--counters", "-c" -> counters = true;
                case "--markdown", "-m" -> markdown = true;
                case "--compare-by" -> {
                    if (++i >= args.length) printErrorAndExit("--compare-by needs at least one @Param name");
                    for (String key : args[i].split(",")) {
                        if (!key.isBlank()) compareBy.add(key.trim());
                    }
                }
                default -> {
                    if (arg.startsWith("-")) printErrorAndExit("unknown option " + arg);
                    if (filePath != null) printErrorAndExit("expected one file, got " + filePath + " and " + arg);
                    filePath = arg;
                }
            }
        }

        if (filePath == null || filePath.isBlank()) printUsageAndExit();

        Path p = FileUtils.toPath(filePath);

        if (!Files.isRegularFile(p)) {
            System.err.println("Error: not a valid file path: " + p);
            System.exit(1);
        }

        JmhPrettyPrinter.Builder builder = JmhPrettyPrinter.builder();
        if (verbose) builder.verbose();
        if (counters) builder.showCounters();
        if (markdown) builder.markdown();
        if (!compareBy.isEmpty()) builder.compareBy(compareBy.toArray(String[]::new));
        try {
            builder.build().print(p.toString());
        } catch (ParseFailedException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(1);
        }
    }

    static void printUsageAndExit() {
        System.err.print(USAGE);
        System.exit(1);
    }

    static void printErrorAndExit(String message) {
        System.err.println("Error: " + message);
        printUsageAndExit();
    }
}