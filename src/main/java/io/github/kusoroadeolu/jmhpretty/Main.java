package io.github.kusoroadeolu.jmhpretty;

import io.github.kusoroadeolu.jmhpretty.utils.FileUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;


public class Main {
    public static void main(String[] args) {
        if (args.length == 0) printUsageAndExit();

        String filePath = null;
        boolean verbose = false;
        boolean counters = false;
        Set<String> compareBy = new LinkedHashSet<>();

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--verbose", "-v" -> verbose = true;
                case "--counters", "-c" -> counters = true;
                case "--compare-by" -> {
                    if (++i >= args.length) printUsageAndExit();
                    for (String key : args[i].split(",")) {
                        if (!key.isBlank()) compareBy.add(key.trim());
                    }
                }
                default -> {
                    if (arg.startsWith("-") || filePath != null) printUsageAndExit();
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
        if (!compareBy.isEmpty()) builder.compareBy(compareBy.toArray(String[]::new));
        builder.build().print(p.toString());
    }

    static void printUsageAndExit() {
        System.err.println("Usage: jmhpretty <path-to-jmh-results.json> [--verbose|-v] [--counters|-c] [--compare-by <param>[,<param>...]]");
        System.exit(1);
    }
}