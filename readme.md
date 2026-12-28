# jmhpretty

A CLI tool that turns raw [JMH](https://openjdk.org/projects/code-tools/jmh/) `-rf json` output into readable, color-coded terminal tables instead of squinting at a giant JSON blob.

## Features

- Renders normal benchmarks and `@Group` benchmarks with different, purpose-built layouts.
- Relative color-coding: rows are compared only when their numeric params (such as size) match.
- Mode-aware: percentile columns (`p99`, `p99.9`, `p99.99`, `max`) are only shown for `SAMPLE` / `ALL` modes, since they're meaningless for `THRPT`, `AVGT`, and `SS`.
- `--verbose` mode expands percentiles to the full set: `p00, p50, p90, p95, p99, p99.9, p99.99, p99.999, p99.9999, max`.
- For `@Group` benchmarks, each role gets its own row (colored relative to other variants of that same role), followed by a dimmed/italicized `overall` row with JMH's score for the whole group.
- Prints a legend before the tables, so color meaning is always visible.

## Requirements

- **JDK 21+** (the JSON mapper uses `SequencedMap`).
- A JMH results file produced with `-rf json`, e.g.:

  ```bash
  java -jar your-benchmarks.jar -rf json -rff results.json
  ```

## Installation

> Maven is required

```bash
git clone https://github.com/kusoroadeolu/jmh-pretty.git
cd jmh-pretty
mvn clean package
```

This produces a runnable jar at `target/jmh-pretty.jar`.

## Usage

```bash
java -jar target/jmh-pretty.jar results.json
java -jar target/jmh-pretty.jar results.json --verbose
java -jar target/jmh-pretty.jar results.json --counters --compare-by impl
```

- `<path-to-jmh-results.json>`: required. Can be relative or absolute; relative paths are resolved against the current working directory.
- `--verbose` / `-v`: optional. Expands the percentile columns shown for `SAMPLE`/`ALL` mode benchmarks.
- `--counters` / `-c`: optional. Adds a second table per benchmark with profiler metrics (such as those from `-prof gc`) and other counters.
- `--compare-by <a>[,<b>...]`: optional. The `@Param` names to compare rows by, in any letter case. By default, params with non-numeric values are used. Use `method` to compare the benchmark methods of a class with each other.
- `--markdown` / `-m`: optional. Prints Markdown tables without colors. Save them with `... results.json --markdown > results.md`.
- `--help` / `-h`: prints the options.

If the table borders show up as `?`, your terminal is not using UTF-8. Run it with `java -Dstdout.encoding=UTF-8 -jar ...`.

If the path points to a directory instead of a file, `jmhpretty` exits with an error rather than guessing.

## Output

Each benchmark is rendered as its own framed table, titled with the benchmark name. A benchmark run in several modes gets one table per mode, with the mode added to the title. When the methods of a class have one result each, they share one table, so they can be compared. Columns, in order:

1. One column per `@Param` key (union of all param keys seen for that benchmark, in first-encountered order).
2. `Metric`: **only for `@Group` and `@AuxCounters` benchmarks**, naming the group role or counter (e.g. `readerEmpty`, `hits`). JMH's JSON does not say which of the two it is.
3. `Score`, with JMH's unit in the header and the error after `±` (`NaN` if JMH didn't report one).
4. `vs best`: how much slower the row is than the best row it is compared with. When only numeric params vary, this is `vs first` instead.
5. `alloc`: bytes allocated per operation, **only when run with `-prof gc`**.
6. Percentile columns: **only for `SAMPLE`/`ALL` mode**.

A legend line above the tables shows what the colors mean. They are themed via [Nord](https://www.nordtheme.com/).

### Color coding

Rows are compared when they differ in a non-numeric param (such as `impl`) and share the same numeric params (such as `size`). `@Group` roles are compared with the same role only. If only numeric params vary, nothing is colored, because a bigger input being slower is not a ranking.

| Verdict | Meaning                                       |
|---|-----------------------------------------------|
| **Best** (green) | The best score in its comparison set |
| **Tied** (yellow, `≈`) | Within the error of the best score, so not clearly different |
| **Worst** (red) | The worst score, and any score within its error |
| Neutral | Everything else (unstyled)                    |

Direction (higher-is-better vs. lower-is-better) is derived from the score unit (`ops/*` = throughput = higher is better; `*/op` = latency = lower is better), so every mode is ranked in the right direction.

If JMH reported no error for a score (`NaN`, usually from too few iterations), the row is not ranked and its ratio is followed by `?`.

### `@Group` benchmarks

For benchmarks using JMH's `@Group`, each variant produces one row per role (from `secondaryMetrics`), colored relative to that role across all param combinations, plus a trailing **overall** row (dimmed, italicized, never colored) with JMH's score for the whole group for that param combination.

## What gets parsed

From each JMH JSON entry, `jmhpretty` reads: `benchmark`, `mode`, `params`, and `primaryMetric` (`score`, `scoreError`, `scoreUnit`, `scorePercentiles`), plus `secondaryMetrics` for `@Group` roles.

It deliberately ignores: run metadata (JVM, JDK/VM version, JMH version, warmup/measurement iteration counts, JVM args), `rawData`, `rawDataHistogram`, and `scoreConfidence`, none of which affect the rendered comparison.

## License

MIT