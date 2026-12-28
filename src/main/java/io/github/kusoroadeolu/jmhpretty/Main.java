package io.github.kusoroadeolu.jmhpretty;

import io.github.kusoroadeolu.jmhpretty.model.Percentile;
import io.github.kusoroadeolu.jmhpretty.utils.ParseFailedException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;


public class Main {
    private static final String USAGE = """
            Usage: java -jar jmh-pretty.jar <results>... [options]

            <results> is a JMH json file, a folder of them, or a pattern such as jmh-*.json.
            Several files are joined, so runs with different thread counts share a table.

            Options:
              -v, --verbose                 show every percentile (sample mode only)
              -c, --counters                also show profiler metrics and other counters
                  --metric <percentile>     show one percentile, such as p99 (sample mode only)
                  --compare-by <a>[,<b>...] compare rows by these @Param names;
                                            "method" compares the methods of a class
              -m, --markdown                print Markdown tables, for example for a readme
              -h, --help                    show this help
            """;

    public static void main(String[] args) {
        if (args.length == 0) printUsageAndExit();

        List<String> inputs = new ArrayList<>();
        Percentile metric = null;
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
                case "--metric" -> {
                    if (++i >= args.length) printErrorAndExit("--metric needs a percentile, such as p99");
                    try {
                        metric = Percentile.fromLabel(args[i]);
                    } catch (IllegalArgumentException e) {
                        printErrorAndExit(e.getMessage());
                    }
                }
                case "--compare-by" -> {
                    if (++i >= args.length) printErrorAndExit("--compare-by needs at least one @Param name");
                    for (String key : args[i].split(",")) {
                        if (!key.isBlank()) compareBy.add(key.trim());
                    }
                }
                default -> {
                    if (arg.startsWith("-")) printErrorAndExit("unknown option " + arg);
                    if (!arg.isBlank()) inputs.add(arg);
                }
            }
        }

        if (inputs.isEmpty()) printUsageAndExit();

        JmhPrettyPrinter.Builder builder = JmhPrettyPrinter.builder();
        if (verbose) builder.verbose();
        if (counters) builder.showCounters();
        if (markdown) builder.markdown();
        if (metric != null) builder.metric(metric);
        if (!compareBy.isEmpty()) builder.compareBy(compareBy.toArray(String[]::new));
        try {
            builder.build().print(inputs);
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