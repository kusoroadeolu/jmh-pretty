# jmhpretty

A CLI tool that turns raw [JMH](https://openjdk.org/projects/code-tools/jmh/) `-rf json` output into readable, color-coded terminal tables instead of squinting at a giant JSON blob.

```
$ java -jar target/jmh-pretty.jar jmh-*threads.json
* best, ≈ tied with the best (within error), red = worst

╭──────── StackBenchmark.burst (ops/us) ────────╮
│  Threads       Rendezvous TreiberWithBackoff  │
│  ------- ---------------- ------------------  │
│  1       ≈ 10.640 ± 0.297   ≈ 10.618 ± 0.324  │
│  2         16.199 ± 0.481   * 17.877 ± 0.560  │
│  4         14.781 ± 0.340   * 21.406 ± 0.357  │
│  8       * 21.540 ± 0.891     18.595 ± 0.573  │
╰───────────────────────────────────────────────╯
╭──────── StackBenchmark.pool (ops/us) ─────────╮
│  Threads       Rendezvous TreiberWithBackoff  │
│  ------- ---------------- ------------------  │
│  1       ≈ 12.321 ± 0.435   ≈ 12.632 ± 0.313  │
│  2         11.873 ± 0.252   * 13.324 ± 0.344  │
│  4       * 14.834 ± 0.340     12.465 ± 0.452  │
│  8       * 21.297 ± 0.728     12.044 ± 0.409  │
╰───────────────────────────────────────────────╯
── Generated with JMHPretty ──
```

## Features

- Joins several result files, such as one per thread count, into one set of tables.
- Renders normal benchmarks and `@Group` benchmarks with different, purpose-built layouts.
- Relative color-coding: rows are compared only when their numeric params (such as size) match.
- Mode-aware: percentile columns (`p50`, `p99`, `p99.9`, `max`) are only shown for `SAMPLE` mode, since they're meaningless for `THRPT`, `AVGT`, and `SS`.
- `--verbose` mode expands percentiles to the full set: `p0, p50, p90, p95, p99, p99.9, p99.99, p99.999, p99.9999, max`.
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
java -jar target/jmh-pretty.jar jmh-1threads.json jmh-2threads.json
java -jar target/jmh-pretty.jar jmh-*threads.json
java -jar target/jmh-pretty.jar results-folder
java -jar target/jmh-pretty.jar results.json --verbose
java -jar target/jmh-pretty.jar results.json --counters --compare-by impl
```

- `<results>...`: required. JMH json files, folders of them, or patterns such as `jmh-*.json`. A folder is read without its subfolders, and files in it that are not JMH results are skipped with a warning.
- `--verbose` / `-v`: optional. Expands the percentile columns shown for `SAMPLE` mode benchmarks.
- `--metric <percentile>`: optional. Shows only that percentile (`p0`, `p50`, `p90`, `p95`, `p99`, `p99.9`, `p99.99`, `p99.999`, `p99.9999` or `max`) for `SAMPLE` mode benchmarks.
- `--counters` / `-c`: optional. Adds a second table per benchmark with profiler metrics (such as those from `-prof gc`) and other counters.
- `--compare-by <a>[,<b>...]`: optional. The `@Param` names to compare rows by, in any letter case. By default, params with non-numeric values are used. Use `method` to compare the benchmark methods of a class with each other.
- `--markdown` / `-m`: optional. Prints Markdown tables without colors. Save them with `... results.json --markdown > results.md`.
- `--help` / `-h`: prints the options.

If the table borders show up as `?`, your terminal is not using UTF-8. Run it with `java -Dstdout.encoding=UTF-8 -jar ...`.

### Thread sweeps

JMH takes one thread count per run, so save each run to its own file and print them together:

```bash
java -jar benchmarks.jar -t 1 -rf json -rff jmh-1threads.json
java -jar benchmarks.jar -t 2 -rf json -rff jmh-2threads.json
java -jar target/jmh-pretty.jar jmh-*threads.json
```

A `Threads` column appears when the results have different thread counts. If two files hold the same benchmark with the same params and threads, a `File` column tells them apart, which also gives you a before/after comparison. For `@Group` benchmarks JMH only saves the total thread count, not how it was split between roles.

## Output

Each benchmark is rendered as its own framed table, titled with its class and method name. A benchmark run in several modes gets one table per mode. When the methods of a class have one result each per thread count, they share one table, so they can be compared.

There are two layouts:

- **Grid**, when a numeric param or the thread count varies and there are 2 to 4 implementations to compare. Each row is one thread count (or size) and each column is one implementation. With `-prof gc`, a second grid shows the bytes allocated per operation.
- **Stacked**, for everything else: one row per result. `SAMPLE` mode uses it because the percentiles need the columns. Pick one with `--metric p99` to get a grid.

A stacked table has these columns, in order:

1. `@Param` keys and `Threads`: numeric ones first, then the ones being compared.
2. `Metric`: **only for `@Group` and `@AuxCounters` benchmarks**, naming the group role or counter (e.g. `readerEmpty`, `hits`). JMH's JSON does not say which of the two it is.
3. `Score` (`Mean` in `SAMPLE` mode), with JMH's unit in the header and the error after `±` (`NaN` if JMH didn't report one).
4. `alloc`: bytes allocated per operation, **only when run with `-prof gc`**.
5. Percentile columns: **only for `SAMPLE` mode**.

A legend line above the tables shows what the colors mean. They are themed via [Nord](https://www.nordtheme.com/).

### Color coding

Rows are compared when they differ in a non-numeric param (such as `impl`) and share the same numeric params (such as `size`). `@Group` roles are compared with the same role only. If only numeric params vary, nothing is colored, because a bigger input being slower is not a ranking.

| Verdict | Meaning                                       |
|---|-----------------------------------------------|
| **Best** (green, `*`) | The best score in its comparison set |
| **Tied** (yellow, `≈`) | Within the error of the best score, so not clearly different |
| **Worst** (red) | The worst score, and any score within its error |
| Neutral | Everything else (unstyled)                    |

Direction (higher-is-better vs. lower-is-better) is derived from the score unit (`ops/*` = throughput = higher is better; `*/op` = latency = lower is better), so every mode is ranked in the right direction.

If JMH reported no error for a score (`NaN`, usually from too few iterations), the row is not ranked. JMH never reports an error for percentiles, so those count as tied when they are less than 10% apart.

### `@Group` benchmarks

For benchmarks using JMH's `@Group`, each variant produces one row per role (from `secondaryMetrics`), colored relative to that role across all param combinations, plus a trailing **overall** row (dimmed, italicized, never colored) with JMH's score for the whole group for that param combination.

## What gets parsed

From each JMH JSON entry, `jmhpretty` reads: `benchmark`, `mode`, `threads`, `params`, and `primaryMetric` (`score`, `scoreError`, `scoreUnit`, `scorePercentiles`), plus `secondaryMetrics` for `@Group` roles.

It deliberately ignores: run metadata (JVM, JDK/VM version, JMH version, warmup/measurement iteration counts, JVM args), `rawData`, `rawDataHistogram`, and `scoreConfidence`, none of which affect the rendered comparison.

## License

MIT