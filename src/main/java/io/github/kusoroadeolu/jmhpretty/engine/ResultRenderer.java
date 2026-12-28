package io.github.kusoroadeolu.jmhpretty.engine;

import io.github.kusoroadeolu.clique.Clique;
import io.github.kusoroadeolu.clique.components.Table;
import io.github.kusoroadeolu.clique.configuration.CellAlign;
import io.github.kusoroadeolu.clique.configuration.FrameAlign;
import io.github.kusoroadeolu.clique.configuration.TableConfiguration;
import io.github.kusoroadeolu.clique.configuration.TableType;
import io.github.kusoroadeolu.jmhpretty.engine.ColorEngine.Analysis;
import io.github.kusoroadeolu.jmhpretty.engine.ColorEngine.Verdict;
import io.github.kusoroadeolu.jmhpretty.model.*;

import java.util.*;

/**
 * Layout rules:
 * <ul>
 *   <li>Params with several non-numeric values (impl=HASH|TREE) are the <b>comparison axis</b>;
 *       numeric params (size, threads) are <b>scale</b> params that stay fixed inside a block.</li>
 *   <li>Rows are only compared inside a block (same scale params), never across blocks.</li>
 *   <li>With no comparison axis there is nothing to rank, so nothing is colored and the
 *       "vs first" column shows how the score changes relative to the first row.</li>
 * </ul>
 */
public record ResultRenderer(boolean verbose, boolean showCounters, Set<String> compareBy, RenderTheme renderTheme) {

    private static final String NO_RATIO = dim("—");
    private static final String AGGREGATE_ROLE_LABEL = "overall";
    private static final String HEADLINE_COUNTER = "gc.alloc.rate.norm";
    private static final String FOOTER = buildFooter();

    public ResultRenderer {
        compareBy = compareBy == null ? Set.of() : Set.copyOf(compareBy);
    }

    private record Layout(List<String> fixedKeys, List<String> axisKeys, List<List<BenchmarkVariantResult>> blocks) {
        boolean scaling() { return axisKeys.isEmpty(); }
    }

    private record Ctx(Layout layout, boolean showAlloc, boolean showPercentiles, int dp, boolean markdown) {}

    /** Verdicts for the score column plus one analysis per percentile column. */
    private record Comparison(Analysis score, List<Analysis> percentiles, boolean scaling,
                              double baseline, ScoreUnit.Kind kind) {}

    public void renderOutput(ParsedRun run, TableType tableType, boolean appendFrame) {
        System.out.print(buildOutput(run, tableType, appendFrame));
        System.out.println(FOOTER);
    }

    public String buildOutput(ParsedRun parsedRun, TableType tableType, boolean appendFrame) {
        ParsedRun run = MethodComparison.apply(parsedRun, compareBy);
        StringBuilder sb = new StringBuilder();

        // Markdown has no colors, so the color legend would mean nothing there.
        if (tableType != TableType.MARKDOWN) sb.append("%s = %s, %s = %s, %s = %s".formatted(
                        renderTheme.best().on("green"), renderTheme.legend().on("fastest/best"),
                        renderTheme.tie().on("yellow"), renderTheme.legend().on("within error of best"),
                        renderTheme.worst().on("red"), renderTheme.legend().on("slowest/worst")))
                .append(System.lineSeparator());

        sb.append(renderTheme.legend().on("vs best: x slower than the best row in its block (≈ = score ± error overlap, ? = no error reported, so not ranked)"))
                .append(System.lineSeparator())
                .append(System.lineSeparator());

        Map<String, Integer> tablesPerBenchmark = new HashMap<>();
        for (BenchmarkGroup group : run.groups()) tablesPerBenchmark.merge(group.benchmarkName(), 1, Integer::sum);

        for (BenchmarkGroup group : run.groups()) {
            String title = group.benchmarkName();
            if (tablesPerBenchmark.get(title) > 1) {
                title += " (" + group.variants().getFirst().mode().name().toLowerCase(Locale.ROOT) + ")";
            }

            Table table = buildTable(group, tableType);
            if (appendFrame) sb.append(buildFrame(title, table));
            else appendPlain(sb, title, table, tableType);
            sb.append(System.lineSeparator());

            if (showCounters) {
                Table counters = buildCounterTable(group, tableType);
                if (counters != null) {
                    if (appendFrame) sb.append(buildFrame(title + " (counters)", counters));
                    else appendPlain(sb, title + " (counters)", counters, tableType);
                    sb.append(System.lineSeparator());
                }
            }
        }

        return sb.toString();
    }

    private static void appendPlain(StringBuilder sb, String title, Table table, TableType tableType) {
        String nl = System.lineSeparator();
        if (tableType == TableType.MARKDOWN) sb.append("### ").append(title).append(nl).append(nl);
        sb.append(table.get());
        if (tableType == TableType.MARKDOWN) sb.append(nl);
    }

    private boolean isGroupBenchmark(BenchmarkGroup group) {
        return group.variants().stream().anyMatch(BenchmarkVariantResult::isGroupBenchmark);
    }

    // ------------------------------------------------------------------ layout

    private Layout layout(BenchmarkGroup group) {
        List<String> keys = group.paramKeys();
        List<BenchmarkVariantResult> variants = group.variants();

        List<String> axis = new ArrayList<>();
        for (String k : keys) if (compareBy.stream().anyMatch(k::equalsIgnoreCase)) axis.add(k);

        if (axis.isEmpty()) {
            for (String k : keys) {
                Set<String> values = new LinkedHashSet<>();
                for (BenchmarkVariantResult v : variants) values.add(v.params().getOrDefault(k, ""));
                if (values.size() > 1 && !allNumeric(values)) axis.add(k);
            }
        }

        List<String> fixed = new ArrayList<>(keys);
        fixed.removeAll(axis);

        if (axis.isEmpty()) return new Layout(fixed, axis, List.of(variants));

        Map<List<String>, List<BenchmarkVariantResult>> blocks = new LinkedHashMap<>();
        for (BenchmarkVariantResult v : variants) {
            List<String> key = fixed.stream().map(k -> v.params().getOrDefault(k, "")).toList();
            blocks.computeIfAbsent(key, k -> new ArrayList<>()).add(v);
        }
        return new Layout(fixed, axis, new ArrayList<>(blocks.values()));
    }

    private static boolean allNumeric(Collection<String> values) {
        for (String s : values) {
            try {
                Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ main table

    private Table buildTable(BenchmarkGroup group, TableType tableType) {
        List<BenchmarkVariantResult> all = group.variants();
        BenchmarkVariantResult first = all.getFirst();
        boolean isGroup = isGroupBenchmark(group);
        Layout layout = layout(group);
        boolean showAlloc = all.stream().anyMatch(v -> counterOf(v, HEADLINE_COUNTER) != null);
        boolean showPercentiles = first.mode().showsPercentiles();
        Ctx ctx = new Ctx(layout, showAlloc, showPercentiles, decimalsFor(all), tableType == TableType.MARKDOWN);

        List<String> headers = new ArrayList<>(appendHeader(layout.fixedKeys()));
        headers.addAll(appendHeader(layout.axisKeys()));
        if (isGroup) headers.add(renderTheme.header().on("Metric"));

        int firstNumericCol = headers.size();
        headers.add(renderTheme.header().on("Score (" + first.scoreUnit().raw() + ")"));
        headers.add(renderTheme.header().on(layout.scaling() ? "vs first" : "vs best"));

        if (showAlloc) {
            String unit = all.stream().map(v -> counterOf(v, HEADLINE_COUNTER)).filter(Objects::nonNull)
                    .map(c -> c.scoreUnit().raw()).findFirst().orElse("B/op");
            headers.add(renderTheme.header().on("alloc (" + unit + ")"));
        }
        if (showPercentiles) headers.addAll(appendHeader(createPercentileHeaders(verbose)));

        var config = TableConfiguration.builder();
        for (int c = firstNumericCol; c < headers.size(); c++) config = config.columnAlignment(c, CellAlign.RIGHT);
        Table table = Clique.table(tableType, config.build()).headers(headers);

        boolean firstBlock = true;
        for (List<BenchmarkVariantResult> block : layout.blocks()) {
            // Clique tables have no row dividers, so blocks are separated by a blank row.
            if (!firstBlock && !layout.scaling()) table.row(new ArrayList<>(Collections.nCopies(headers.size(), "")));
            firstBlock = false;

            if (isGroup) renderGroupBlock(table, ctx, block);
            else renderNormalBlock(table, ctx, block);
        }

        return table;
    }

    private void renderNormalBlock(Table table, Ctx ctx, List<BenchmarkVariantResult> block) {
        boolean scaling = ctx.layout().scaling();

        Comparison cmp = compare(
                block.stream().map(BenchmarkVariantResult::score).toList(),
                block.stream().map(BenchmarkVariantResult::error).toList(),
                block.stream().map(BenchmarkVariantResult::percentiles).toList(),
                block.getFirst().scoreUnit().kind(),
                ctx.showPercentiles(), scaling);

        Analysis alloc = ctx.showAlloc() ? counterAnalysis(ctx, block, HEADLINE_COUNTER) : null;

        for (int i = 0; i < block.size(); i++) {
            BenchmarkVariantResult v = block.get(i);
            List<String> row = new ArrayList<>();

            addParamCells(row, ctx, v, scaling || i == 0, true, false);
            row.add(scoreCell(v.score(), v.error(), cmp.score().verdict(i), ctx.dp()));
            row.add(vsCell(cmp, i, v.score()));
            if (ctx.showAlloc()) row.add(allocCell(counterOf(v, HEADLINE_COUNTER), alloc.verdict(i)));
            if (ctx.showPercentiles()) addPercentileCells(row, v.percentiles(), cmp, i, ctx.dp());
            table.row(row);
        }
    }

    private void renderGroupBlock(Table table, Ctx ctx, List<BenchmarkVariantResult> block) {
        boolean scaling = ctx.layout().scaling();

        // role name -> that role's result from each variant in this block, in order
        Map<String, List<GroupRole>> rolesByName = new LinkedHashMap<>();
        for (BenchmarkVariantResult v : block) {
            for (GroupRole role : v.roles()) {
                rolesByName.computeIfAbsent(role.name(), k -> new ArrayList<>()).add(role);
            }
        }

        Map<String, Comparison> comparisons = new HashMap<>();
        rolesByName.forEach((name, roles) -> comparisons.put(name, compare(
                roles.stream().map(GroupRole::score).toList(),
                roles.stream().map(GroupRole::error).toList(),
                roles.stream().map(GroupRole::percentiles).toList(),
                roles.getFirst().scoreUnit().kind(),
                ctx.showPercentiles(), scaling)));

        Map<String, Integer> cursor = new HashMap<>();

        for (int i = 0; i < block.size(); i++) {
            BenchmarkVariantResult v = block.get(i);
            boolean firstRowOfVariant = true;

            for (GroupRole role : v.roles()) {
                int pos = cursor.merge(role.name(), 1, Integer::sum) - 1;
                Comparison cmp = comparisons.get(role.name());

                List<String> row = new ArrayList<>();
                addParamCells(row, ctx, v, scaling ? firstRowOfVariant : (i == 0 && firstRowOfVariant), firstRowOfVariant, false);
                row.add(role.name());
                row.add(scoreCell(role.score(), role.error(), cmp.score().verdict(pos), ctx.dp()));
                row.add(vsCell(cmp, pos, role.score()));
                if (ctx.showAlloc()) row.add("");
                if (ctx.showPercentiles()) addPercentileCells(row, role.percentiles(), cmp, pos, ctx.dp());
                table.row(row);
                firstRowOfVariant = false;
            }

            // Overall row (JMH's primary score): last in its variant's block, never colored, dimmed + italic.
            List<String> agg = new ArrayList<>();
            addParamCells(agg, ctx, v, scaling ? firstRowOfVariant : (i == 0 && firstRowOfVariant), firstRowOfVariant, true);
            agg.add(italicize(AGGREGATE_ROLE_LABEL));
            agg.add(italicize(num(v.score(), ctx.dp()) + " ± " + (v.error() == null ? "NaN" : num(v.error(), ctx.dp()))));
            agg.add("");
            if (ctx.showAlloc()) {
                GroupRole c = counterOf(v, HEADLINE_COUNTER);
                agg.add(c == null ? "" : italicize(plainNum(c.score())));
            }
            if (ctx.showPercentiles()) {
                for (double pv : percentileArray(v.percentiles())) agg.add(italicize(num(pv, ctx.dp())));
            }
            table.row(agg);
        }
    }

    // ------------------------------------------------------------------ cells

    private void addParamCells(List<String> row, Ctx ctx, BenchmarkVariantResult v,
                               boolean showFixed, boolean showAxis, boolean italic) {
        for (String k : ctx.layout().fixedKeys()) row.add(paramCell(ctx, v, k, showFixed, italic));
        for (String k : ctx.layout().axisKeys()) row.add(paramCell(ctx, v, k, showAxis, italic));
    }

    private static String paramCell(Ctx ctx, BenchmarkVariantResult v, String key, boolean show, boolean italic) {
        if (!show) return "";
        // Clique reads "[red]" as a style tag, so a param value that contains brackets has to be escaped.
        String s = v.params().getOrDefault(key, "").replace("[", "\\[");
        if (ctx.markdown()) s = s.replace("|", "\\|");
        return italic ? italicize(s) : s;
    }

    /** "52,310.4 ± 410.2": score colored by verdict, error dimmed. */
    private String scoreCell(double score, Double error, Verdict verdict, int dp) {
        String errorText = error == null ? "NaN" : num(error, dp);
        return ColorEngine.applyMarkup(num(score, dp), verdict, renderTheme) + dim(" ± " + errorText);
    }

    private String vsCell(Comparison cmp, int pos, double score) {
        if (cmp.scaling()) return scalingCell(score, cmp.baseline(), cmp.kind());
        return formatRatio(cmp.score(), pos);
    }

    private String scalingCell(double score, double baseline, ScoreUnit.Kind kind) {
        if (kind == ScoreUnit.Kind.NONE || !(score > 0) || !(baseline > 0)) return NO_RATIO;
        double f = kind == ScoreUnit.Kind.THROUGHPUT ? score / baseline : baseline / score; // > 1 = faster than first row
        if (Math.abs(f - 1) < 0.005) return dim("1.00x");
        return dim(f > 1
                ? String.format(Locale.ROOT, "%.2fx faster", f)
                : String.format(Locale.ROOT, "%.2fx slower", 1 / f));
    }

    String formatRatio(Analysis analysis, int pos) {
        Double ratio = analysis.ratio(pos);
        if (ratio == null) return NO_RATIO;

        Verdict verdict = analysis.verdict(pos);
        String text = switch (verdict) {
            case BEST -> "1.00x";
            case TIED -> String.format(Locale.ROOT, "≈%.2fx", ratio);
            case UNKNOWN -> dim(String.format(Locale.ROOT, "%.2fx ?", ratio));
            default -> String.format(Locale.ROOT, "%.2fx slower", ratio);
        };
        return ColorEngine.applyMarkup(text, verdict, renderTheme);
    }

    private void addPercentileCells(List<String> row, PercentileSet p, Comparison cmp, int pos, int dp) {
        double[] array = percentileArray(p);
        for (int c = 0; c < array.length; c++) {
            Verdict v = cmp.percentiles().get(c).verdict(pos);
            if (v == Verdict.TIED) v = Verdict.NEUTRAL; // ties in a percentile column are just noise
            row.add(ColorEngine.applyMarkup(num(array[c], dp), v, renderTheme));
        }
    }

    private String allocCell(GroupRole counter, Verdict verdict) {
        if (counter == null) return NO_RATIO;
        return ColorEngine.applyMarkup(plainNum(counter.score()), verdict, renderTheme);
    }

    private Analysis counterAnalysis(Ctx ctx, List<BenchmarkVariantResult> block, String name) {
        List<Double> scores = new ArrayList<>();
        List<Double> errors = new ArrayList<>();
        ScoreUnit.Kind kind = ScoreUnit.Kind.NONE;

        for (BenchmarkVariantResult v : block) {
            GroupRole c = counterOf(v, name);
            scores.add(c == null ? Double.NaN : c.score());
            errors.add(c == null ? null : c.error());
            if (c != null && kind == ScoreUnit.Kind.NONE) kind = c.scoreUnit().kind();
        }
        return ColorEngine.analyze(scores, errors, ctx.layout().scaling() ? ScoreUnit.Kind.NONE : kind);
    }

    private static GroupRole counterOf(BenchmarkVariantResult v, String name) {
        if (v.counters() == null) return null;
        return v.counters().stream().filter(c -> c.name().equals(name)).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ comparison

    private Comparison compare(List<Double> scores, List<Double> errors, List<PercentileSet> percentiles,
                               ScoreUnit.Kind kind, boolean showPercentiles, boolean scaling) {
        ScoreUnit.Kind analysisKind = scaling ? ScoreUnit.Kind.NONE : kind; // nothing to rank when scaling
        Analysis score = ColorEngine.analyze(scores, errors, analysisKind);
        List<Analysis> columns = new ArrayList<>();

        if (showPercentiles) {
            List<double[]> arrays = percentiles.stream().map(this::percentileArray).toList();
            int width = arrays.getFirst().length;
            for (int c = 0; c < width; c++) {
                List<Double> column = new ArrayList<>();
                for (double[] array : arrays) column.add(array[c]);
                columns.add(ColorEngine.analyze(column, null, analysisKind)); // percentiles carry no error
            }
        }

        return new Comparison(score, columns, scaling, scores.getFirst(), kind);
    }

    private double[] percentileArray(PercentileSet p) {
        return verbose ? p.toVerboseArray() : p.toDefaultArray();
    }

    // ------------------------------------------------------------------ counters table (--counters)

    /** Every counter except the headline one already shown inline. Null when there is nothing to show. */
    private Table buildCounterTable(BenchmarkGroup group, TableType tableType) {
        // counter name -> unit, in first-seen order
        Map<String, String> units = new LinkedHashMap<>();
        for (BenchmarkVariantResult v : group.variants()) {
            if (v.counters() == null) continue;
            for (GroupRole c : v.counters()) {
                if (!c.name().equals(HEADLINE_COUNTER)) units.putIfAbsent(c.name(), c.scoreUnit().raw());
            }
        }
        if (units.isEmpty()) return null;

        Layout layout = layout(group);
        Ctx ctx = new Ctx(layout, false, false, 3, tableType == TableType.MARKDOWN);

        List<String> headers = new ArrayList<>(appendHeader(layout.fixedKeys()));
        headers.addAll(appendHeader(layout.axisKeys()));
        units.forEach((name, unit) -> headers.add(renderTheme.header().on(name + " (" + unit + ")")));

        Table table = Clique.table(tableType).headers(headers);

        boolean firstBlock = true;
        for (List<BenchmarkVariantResult> block : layout.blocks()) {
            if (!firstBlock) table.row(new ArrayList<>(Collections.nCopies(headers.size(), "")));
            firstBlock = false;

            Map<String, Analysis> analyses = new HashMap<>();
            for (String name : units.keySet()) analyses.put(name, counterAnalysis(ctx, block, name));

            for (int i = 0; i < block.size(); i++) {
                BenchmarkVariantResult v = block.get(i);
                List<String> row = new ArrayList<>();
                addParamCells(row, ctx, v, layout.scaling() || i == 0, true, false);

                for (String name : units.keySet()) {
                    GroupRole c = counterOf(v, name);
                    row.add(c == null ? NO_RATIO : formatCell(c.score(), analyses.get(name).verdict(i)));
                }
                table.row(row);
            }
        }
        return table;
    }

    // ------------------------------------------------------------------ formatting

    String buildFrame(String title, Table table) {
        return Clique.frame()
                .title(renderTheme.title().on(title))
                .nest(table, FrameAlign.LEFT)
                .get();
    }

    /** Decimal places chosen from the smallest score in the table so columns stay aligned and readable. */
    private static int decimalsFor(List<BenchmarkVariantResult> variants) {
        double min = Double.MAX_VALUE;
        for (BenchmarkVariantResult v : variants) {
            min = minPositive(min, v.score());
            for (GroupRole r : v.roles()) min = minPositive(min, r.score());
        }
        if (min == Double.MAX_VALUE) return 3;
        if (min >= 1000) return 1;
        if (min >= 100) return 2;
        if (min >= 1) return 3;
        if (min >= 0.01) return 4;
        // Tiny scores, such as nanoseconds reported in s/op: keep four significant digits instead of printing 0.000000.
        return Math.min(15, 3 - (int) Math.floor(Math.log10(min)));
    }

    private static double minPositive(double current, double value) {
        double abs = Math.abs(value);
        return Double.isFinite(abs) && abs > 0 ? Math.min(current, abs) : current;
    }

    static String num(double value, int dp) {
        return String.format(Locale.ROOT, "%,." + dp + "f", value);
    }

    static String plainNum(double value) {
        return value == Math.rint(value)
                ? String.format(Locale.ROOT, "%,.0f", value)
                : String.format(Locale.ROOT, "%,.2f", value);
    }

    String formatTo3dp(double rawValue) {
        return String.format(Locale.ROOT, "%.3f", rawValue);
    }

    String formatCell(double rawValue, Verdict verdict) {
        return ColorEngine.applyMarkup(formatTo3dp(rawValue), verdict, renderTheme);
    }

    List<String> appendHeader(List<String> list) {
        return list.stream().map(s -> renderTheme.header().on(Character.toString(s.charAt(0)).toUpperCase(Locale.ROOT) + s.substring(1))).toList();
    }

    static List<String> createPercentileHeaders(boolean verbose) {
        if (verbose) return List.of("p00", "p50", "p90", "p95", "p99", "p99.9", "p99.99", "p99.999", "p99.9999", "max");
        return List.of("p50", "p99", "p99.9", "p99.99", "max");
    }

    static String dim(String s) {
        return RenderTheme.DIM.on(s);
    }

    static String italicize(String s) {
        return RenderTheme.DIM.italic().on(s);
    }

    static String buildFooter() {
        return Clique.divider(30).title("[blue]Generated with JMHPretty").get();
    }
}