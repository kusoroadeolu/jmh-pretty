# jmhpretty

Turns [JMH](https://openjdk.org/projects/code-tools/jmh/) `-rf json` results into readable terminal tables. It can join several result files, so a thread sweep shows up as one table.

## Build

Needs JDK 21+ and Maven.

```bash
mvn clean package
```

The jar is `target/jmh-pretty.jar`. The commands below assume `jmhpretty` runs `java -jar` on it.

## Usage

```bash
jmhpretty results.json          # one file
jmhpretty jmh-*threads.json     # several files, joined
jmhpretty results-folder        # every JMH .json file in a folder
```

| Option | What it does |
|---|---|
| `-v`, `--verbose` | Show every percentile (SampleTime only) |
| `-c`, `--counters` | Also show profiler metrics and other counters |
| `--metric p99` | Show only one percentile (SampleTime only) |
| `--compare-by impl` | Choose which params to compare; `method` compares the methods of a class |
| `-m`, `--markdown` | Print Markdown tables |
| `-h`, `--help` | Show the options |

`*` is the best score, `≈` is tied with it, and red is the worst.

## License

MIT