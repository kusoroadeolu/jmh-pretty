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
import java.util.function.Function;

/**
 * Layout rules:
 * <ul>
 *   <li>Params with several non-numeric values (impl=HASH|TREE) are the <b>comparison axis</b>;
 *       numeric params (size, threads) are <b>scale</b> params that stay fixed inside a block.</li>
 *   <li>Rows are only compared inside a block (same scale params), never across blocks.</li>
 *   <li>With no comparison axis there is nothing to rank, so nothing is marked.</li>
 *   <li>When a scale param varies and each result is a single number, the table is a <b>grid</b>: one row per
 *       block and one column per implementation. Otherwise it is <b>stacked</b>: one row per result.
 *       Sample mode is stacked because its percentiles need the columns, unless one metric is picked.</li>
 * </ul>
 */
public record ResultRenderer(boolean verbose, boolean showCounters, Set<String> compareBy, Percentile metric,
                             int countersPerTable, RenderTheme renderTheme) {

    /** Put as many counters in a table as fit in {@link #MAX_COUNTERS_WIDTH}. */
    public static final int AS_MANY_AS_FIT = 0;

    private static final String NO_VALUE = dim("—");
    private static final String AGGREGATE_ROLE_LABEL = "overall";
    private static final String HEADLINE_COUNTER = "gc.alloc.rate.norm";
    private static final String BEST_MARK = "*";
    private static final String TIE_MARK = "≈";
    private static final int MAX_GRID_COLUMNS = 4; // more would not fit in most terminals
    private static final int MAX_COUNTERS_WIDTH = 100; // Java can't ask how wide the terminal is
    private static final int FRAME_WIDTH = 6;          // borders and padding
    private static final String FOOTER = buildFooter();

    public ResultRenderer {
        compareBy = compareBy == null ? Set.of() : Set.copyOf(compareBy);
    }

    public ResultRenderer(boolean verbose, boolean showCounters, Set<String> compareBy, RenderTheme renderTheme) {
        this(verbose, showCounters, compareBy, null, renderTheme);
    }

    public ResultRenderer(boolean verbose, boolean showCounters, Set<String> compareBy, Percentile metric, RenderTheme renderTheme) {
        this(verbose, showCounters, compareBy, metric, AS_MANY_AS_FIT, renderTheme);
    }

    /** Each block holds the results that share the same values for the fixed keys, and so can be compared. */
    private record Layout(List<String> fixedKeys, List<String> axisKeys, List<List<BenchmarkVariantResult>> blocks) {
        boolean scaling() { return axisKeys.isEmpty(); }
    }

    /** What the score cells of one table hold: JMH's score, or a single percentile when one is picked. */
    private record Ctx(Layout layout, boolean ranked, boolean showAlloc, Percentile metric, boolean showPercentiles, int dp, boolean markdown) {
        double value(double score, PercentileSet percentiles) {
            return metric == null ? score : metric.of(percentiles);
        }

        double value(BenchmarkVariantResult v) { return value(v.score(), v.percentiles()); }

        double value(GroupRole r) { return value(r.score(), r.percentiles()); }
    }

    /** Verdicts for the score column plus one analysis per percentile column. */
    private record Comparison(Analysis score, List<Analysis> percentiles) {}

    public void renderOutput(ParsedRun run, TableType tableType, boolean appendFrame) {
        System.out.print(buildOutput(run, tableType, appendFrame));
        System.out.println(FOOTER);
    }

    public String buildOutput(ParsedRun parsedRun, TableType tableType, boolean appendFrame) {
        ParsedRun run = MethodComparison.apply(withShortNames(parsedRun), compareBy);
        StringBuilder sb = new StringBuilder();

        if (run.groups().stream().anyMatch(BenchmarkGroup::ranked)) sb.append(legend(tableType)).append(System.lineSeparator());
        if (!run.groups().stream().allMatch(BenchmarkGroup::ranked)) {
            if (!sb.isEmpty() && tableType == TableType.MARKDOWN) sb.append(System.lineSeparator()); // a new paragraph
            sb.append(renderTheme.legend().on("Methods that share a table are not ranked. Use --compare-by method to rank them."))
                    .append(System.lineSeparator());
        }
        sb.append(System.lineSeparator());

        Map<String, Integer> tablesPerBenchmark = new HashMap<>();
        for (BenchmarkGroup group : run.groups()) tablesPerBenchmark.merge(group.benchmarkName(), 1, Integer::sum);

        for (BenchmarkGroup group : run.groups()) {
            BenchmarkVariantResult first = group.variants().getFirst();
            String title = group.benchmarkName();
            if (tablesPerBenchmark.get(title) > 1) title += " " + first.mode().name().toLowerCase(Locale.ROOT);

            Ctx ctx = context(group, tableType);
            if (fitsGrid(group, ctx)) {
                String name = ctx.metric() == null ? title : title + " " + ctx.metric().label();
                append(sb, name + " (" + first.scoreUnit().raw() + ")", buildScoreGrid(ctx, tableType), tableType, appendFrame);
                if (ctx.showAlloc()) {
                    append(sb, title + " alloc (" + allocUnit(group) + ")", buildAllocGrid(ctx, tableType), tableType, appendFrame);
                }
            } else {
                append(sb, title, buildStackedTable(group, ctx, tableType), tableType, appendFrame);
            }

            if (showCounters) {
                List<Table> parts = buildCounterTables(group, tableType);
                for (int i = 0; i < parts.size(); i++) {
                    String part = parts.size() == 1 ? "" : " (" + (i + 1) + " of " + parts.size() + ")";
                    append(sb, title + " counters" + part, parts.get(i), tableType, appendFrame);
                }
            }
        }

        return sb.toString();
    }

    private String legend(TableType tableType) {
        String tie = " tied with the best (within " + (metric == null ? "error)" : "10%)");
        if (tableType == TableType.MARKDOWN) return "`*` best, `≈`" + tie;
        return renderTheme.best().on(BEST_MARK + " best") + renderTheme.legend().on(", ")
                + renderTheme.tie().on(TIE_MARK + tie) + renderTheme.legend().on(", ")
                + renderTheme.worst().on("red = worst");
    }

    private void append(StringBuilder sb, String title, Table table, TableType tableType, boolean frame) {
        String nl = System.lineSeparator();
        if (frame) sb.append(buildFrame(title, table));
        else if (tableType == TableType.MARKDOWN) sb.append("### ").append(title).append(nl).append(nl).append(table.get()).append(nl);
        else sb.append(table.get());
        sb.append(nl);
    }

    /** "com.acme.StackBenchmark.push" becomes "StackBenchmark.push", unless two packages have a StackBenchmark. */
    private static ParsedRun withShortNames(ParsedRun run) {
        Map<String, Set<String>> fullNames = new HashMap<>();
        for (BenchmarkGroup g : run.groups()) {
            String owner = beforeLastDot(g.benchmarkName());
            fullNames.computeIfAbsent(afterLastDot(owner), k -> new HashSet<>()).add(owner);
        }

        return new ParsedRun(run.groups().stream().map(g -> {
            String owner = beforeLastDot(g.benchmarkName());
            String simple = afterLastDot(owner);
            if (owner.isEmpty() || fullNames.get(simple).size() > 1) return g;
            return new BenchmarkGroup(simple + "." + afterLastDot(g.benchmarkName()), g.paramKeys(), g.variants(), g.fileKey(), g.ranked());
        }).toList());
    }

    private static String beforeLastDot(String s) {
        return s.substring(0, Math.max(0, s.lastIndexOf('.')));
    }

    private static String afterLastDot(String s) {
        return s.substring(s.lastIndexOf('.') + 1);
    }

    private static boolean isGroupBenchmark(BenchmarkGroup group) {
        return group.variants().stream().anyMatch(BenchmarkVariantResult::isGroupBenchmark);
    }

    // ------------------------------------------------------------------ layout

    private Ctx context(BenchmarkGroup group, TableType tableType) {
        List<BenchmarkVariantResult> all = group.variants();
        boolean hasPercentiles = all.getFirst().mode().showsPercentiles();
        Percentile picked = hasPercentiles ? metric : null;
        boolean showAlloc = all.stream().anyMatch(v -> counterOf(v, HEADLINE_COUNTER) != null);
        Ctx ctx = new Ctx(layout(group), group.ranked(), showAlloc, picked, hasPercentiles && picked == null, 0, tableType == TableType.MARKDOWN);
        return new Ctx(ctx.layout(), group.ranked(), showAlloc, picked, ctx.showPercentiles(), decimalsFor(all, ctx), ctx.markdown());
    }

    private Layout layout(BenchmarkGroup group) {
        List<String> keys = group.paramKeys();
        List<BenchmarkVariantResult> variants = group.variants();

        List<String> axis = new ArrayList<>();
        for (String k : keys) if (compareBy.stream().anyMatch(k::equalsIgnoreCase)) axis.add(k);

        // The same results in two files: the question is what changed for each implementation, not which one wins.
        if (axis.isEmpty() && group.fileKey() != null) axis.add(group.fileKey());

        if (axis.isEmpty()) {
            for (String k : keys) {
                Set<String> values = valuesOf(variants, k);
                if (values.size() > 1 && !allNumeric(values)) axis.add(k);
            }
        }

        List<String> fixed = new ArrayList<>(keys);
        fixed.removeAll(axis);

        List<BenchmarkVariantResult> sorted = new ArrayList<>(variants);
        sorted.sort(byScale(variants, fixed));
        if (axis.isEmpty()) return new Layout(fixed, axis, List.of(sorted));

        Map<List<String>, List<BenchmarkVariantResult>> blocks = new LinkedHashMap<>();
        for (BenchmarkVariantResult v : sorted) blocks.computeIfAbsent(valuesFor(v, fixed), k -> new ArrayList<>()).add(v);
        return new Layout(fixed, axis, new ArrayList<>(blocks.values()));
    }

    /** Numeric params in numeric order, so 16 threads come after 2 whatever the file order. Others stay as found. */
    private static Comparator<BenchmarkVariantResult> byScale(List<BenchmarkVariantResult> variants, List<String> keys) {
        Comparator<BenchmarkVariantResult> order = (a, b) -> 0;
        for (String k : keys) {
            Set<String> values = valuesOf(variants, k);
            List<String> ranked = new ArrayList<>(values);
            if (allNumeric(values)) ranked.sort(Comparator.comparingDouble(Double::parseDouble));
            order = order.thenComparingInt(v -> ranked.indexOf(v.params().getOrDefault(k, "")));
        }
        return order;
    }

    private static Set<String> valuesOf(List<BenchmarkVariantResult> variants, String key) {
        Set<String> values = new LinkedHashSet<>();
        for (BenchmarkVariantResult v : variants) values.add(v.params().getOrDefault(key, ""));
        return values;
    }

    private static List<String> valuesFor(BenchmarkVariantResult v, List<String> keys) {
        return keys.stream().map(k -> v.params().getOrDefault(k, "")).toList();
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

    // ------------------------------------------------------------------ grid

    private static boolean fitsGrid(BenchmarkGroup group, Ctx ctx) {
        Layout layout = ctx.layout();
        if (layout.scaling() || layout.blocks().size() < 2 || ctx.showPercentiles() || isGroupBenchmark(group)) return false;

        for (List<BenchmarkVariantResult> block : layout.blocks()) {
            Set<List<String>> seen = new HashSet<>();
            for (BenchmarkVariantResult v : block) if (!seen.add(valuesFor(v, layout.axisKeys()))) return false;
        }
        int columns = gridColumns(layout).size();
        return columns >= 2 && columns <= MAX_GRID_COLUMNS;
    }

    private static List<List<String>> gridColumns(Layout layout) {
        Set<List<String>> columns = new LinkedHashSet<>();
        for (List<BenchmarkVariantResult> block : layout.blocks()) {
            for (BenchmarkVariantResult v : block) columns.add(valuesFor(v, layout.axisKeys()));
        }
        return new ArrayList<>(columns);
    }

    private Table buildScoreGrid(Ctx ctx, TableType tableType) {
        return buildGrid(ctx, tableType, block -> compareScores(ctx, block), (v, verdict) -> scoreCell(ctx, v, verdict));
    }

    private Table buildAllocGrid(Ctx ctx, TableType tableType) {
        return buildGrid(ctx, tableType, block -> counterAnalysis(ctx, block, HEADLINE_COUNTER),
                (v, verdict) -> allocCell(counterOf(v, HEADLINE_COUNTER), verdict));
    }

    /** "burst / Treiber". A method that lacks a param the others have gets just "burst". */
    private String columnTitle(Ctx ctx, List<String> axisValues) {
        String title = String.join(" / ", axisValues.stream().filter(s -> !s.isBlank()).toList());
        return title.isEmpty() ? NO_VALUE : renderTheme.header().on(escape(ctx, title));
    }

    private interface CellWriter {
        String write(BenchmarkVariantResult result, Verdict verdict);
    }

    private Table buildGrid(Ctx ctx, TableType tableType, Function<List<BenchmarkVariantResult>, Analysis> analyze, CellWriter writer) {
        Layout layout = ctx.layout();
        List<String> fixed = layout.fixedKeys();
        List<List<String>> columns = gridColumns(layout);

        List<String> headers = new ArrayList<>(appendHeader(fixed));
        int firstNumericCol = headers.size();
        for (List<String> column : columns) headers.add(columnTitle(ctx, column));
        Table table = table(tableType, headers, firstNumericCol);

        List<String> previous = null;
        for (List<BenchmarkVariantResult> block : layout.blocks()) {
            List<String> values = valuesFor(block.getFirst(), fixed);
            Analysis analysis = analyze.apply(block);

            List<String> row = new ArrayList<>();
            boolean changed = previous == null;
            for (int k = 0; k < values.size(); k++) {
                // A repeated value is left blank, so the param that changes stands out.
                changed |= previous != null && !values.get(k).equals(previous.get(k));
                // Blank means "same as above", so a param that a method lacks needs its own sign.
                row.add(!changed ? "" : values.get(k).isBlank() ? NO_VALUE : escape(ctx, values.get(k)));
            }
            previous = values;

            for (List<String> column : columns) {
                String cell = NO_VALUE;
                for (int i = 0; i < block.size(); i++) {
                    if (valuesFor(block.get(i), layout.axisKeys()).equals(column)) cell = writer.write(block.get(i), analysis.verdict(i));
                }
                row.add(cell);
            }
            table.row(row);
        }
        return table;
    }

    // ------------------------------------------------------------------ stacked table

    private Table buildStackedTable(BenchmarkGroup group, Ctx ctx, TableType tableType) {
        BenchmarkVariantResult first = group.variants().getFirst();
        boolean isGroup = isGroupBenchmark(group);
        Layout layout = ctx.layout();

        List<String> headers = new ArrayList<>(appendHeader(layout.fixedKeys()));
        headers.addAll(appendHeader(layout.axisKeys()));
        if (isGroup) headers.add(renderTheme.header().on("Metric"));

        int firstNumericCol = headers.size();
        String scoreName = ctx.metric() != null ? ctx.metric().label() : ctx.showPercentiles() ? "Mean" : "Score";
        headers.add(renderTheme.header().on(scoreName + " (" + first.scoreUnit().raw() + ")"));
        if (ctx.showAlloc()) headers.add(renderTheme.header().on("alloc (" + allocUnit(group) + ")"));
        if (ctx.showPercentiles()) for (Percentile p : percentiles()) headers.add(renderTheme.header().on(p.label()));

        Table table = table(tableType, headers, firstNumericCol);
        Set<String> rankedRoles = isGroup ? RoleFinder.find(group.variants()) : Set.of();

        boolean firstBlock = true;
        for (List<BenchmarkVariantResult> block : layout.blocks()) {
            // Clique tables have no row dividers, so blocks are separated by a blank row.
            if (!firstBlock) table.row(blankRow(headers.size()));
            firstBlock = false;

            if (isGroup) renderGroupBlock(table, ctx, block, rankedRoles);
            else renderNormalBlock(table, ctx, block);
        }

        return table;
    }

    private void renderNormalBlock(Table table, Ctx ctx, List<BenchmarkVariantResult> block) {
        boolean scaling = ctx.layout().scaling();
        Comparison cmp = new Comparison(compareScores(ctx, block),
                comparePercentiles(ctx, block.stream().map(BenchmarkVariantResult::percentiles).toList(), block.getFirst().scoreUnit().kind()));
        Analysis alloc = ctx.showAlloc() ? counterAnalysis(ctx, block, HEADLINE_COUNTER) : null;

        for (int i = 0; i < block.size(); i++) {
            BenchmarkVariantResult v = block.get(i);
            List<String> row = new ArrayList<>();

            addParamCells(row, ctx, v, scaling || i == 0, true, false);
            row.add(scoreCell(ctx, v, cmp.score().verdict(i)));
            if (ctx.showAlloc()) row.add(allocCell(counterOf(v, HEADLINE_COUNTER), alloc.verdict(i)));
            if (ctx.showPercentiles()) addPercentileCells(row, v.percentiles(), cmp, i, ctx.dp());
            table.row(row);
        }
    }

    private void renderGroupBlock(Table table, Ctx ctx, List<BenchmarkVariantResult> block, Set<String> rankedRoles) {
        boolean scaling = ctx.layout().scaling();

        // role name -> that role's result from each variant in this block, in order
        Map<String, List<GroupRole>> rolesByName = new LinkedHashMap<>();
        for (BenchmarkVariantResult v : block) {
            for (GroupRole role : v.roles()) {
                rolesByName.computeIfAbsent(role.name(), k -> new ArrayList<>()).add(role);
            }
        }

        Map<String, Comparison> comparisons = new HashMap<>();
        rolesByName.forEach((name, roles) -> {
            // Counters are shown but never ranked: nothing says whether more of them is better.
            ScoreUnit.Kind kind = rankedRoles.contains(name) ? roles.getFirst().scoreUnit().kind() : ScoreUnit.Kind.NONE;
            comparisons.put(name, new Comparison(
                    compareValues(ctx, roles.stream().map(ctx::value).toList(), roles.stream().map(GroupRole::error).toList(), kind),
                    comparePercentiles(ctx, roles.stream().map(GroupRole::percentiles).toList(), kind)));
        });

        // Without known roles the overall score is the only one that can be ranked.
        Analysis overall = rankedRoles.isEmpty() ? compareScores(ctx, block) : null;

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
                row.add(scoreCell(ctx, ctx.value(role), role.error(), cmp.score().verdict(pos)));
                if (ctx.showAlloc()) row.add("");
                if (ctx.showPercentiles()) addPercentileCells(row, role.percentiles(), cmp, pos, ctx.dp());
                table.row(row);
                firstRowOfVariant = false;
            }

            // Overall row (JMH's primary score): last in its variant's block, dimmed + italic when the roles are ranked.
            List<String> agg = new ArrayList<>();
            addParamCells(agg, ctx, v, scaling ? firstRowOfVariant : (i == 0 && firstRowOfVariant), firstRowOfVariant, true);
            agg.add(italicize(AGGREGATE_ROLE_LABEL));
            agg.add(overall != null ? scoreCell(ctx, v, overall.verdict(i))
                    : italicize(num(ctx.value(v), ctx.dp()) + errorText(ctx, v.error())));
            if (ctx.showAlloc()) {
                GroupRole c = counterOf(v, HEADLINE_COUNTER);
                agg.add(c == null ? "" : italicize(plainNum(c.score())));
            }
            if (ctx.showPercentiles()) {
                for (Percentile p : percentiles()) agg.add(italicize(num(p.of(v.percentiles()), ctx.dp())));
            }
            table.row(agg);
        }
    }

    // ------------------------------------------------------------------ cells

    private Table table(TableType tableType, List<String> headers, int firstNumericCol) {
        var config = TableConfiguration.builder();
        for (int c = firstNumericCol; c < headers.size(); c++) config = config.columnAlignment(c, CellAlign.RIGHT);
        return Clique.table(tableType, config.build()).headers(headers);
    }

    private static List<String> blankRow(int columns) {
        return new ArrayList<>(Collections.nCopies(columns, ""));
    }

    private void addParamCells(List<String> row, Ctx ctx, BenchmarkVariantResult v,
                               boolean showFixed, boolean showAxis, boolean italic) {
        for (String k : ctx.layout().fixedKeys()) row.add(paramCell(ctx, v, k, showFixed, italic));
        for (String k : ctx.layout().axisKeys()) row.add(paramCell(ctx, v, k, showAxis, italic));
    }

    private static String paramCell(Ctx ctx, BenchmarkVariantResult v, String key, boolean show, boolean italic) {
        if (!show) return "";
        String s = escape(ctx, v.params().getOrDefault(key, ""));
        return italic ? italicize(s) : s;
    }

    /** Clique reads "[red]" as a style tag, so a param value that contains brackets has to be escaped. */
    private static String escape(Ctx ctx, String value) {
        String s = value.replace("[", "\\[");
        return ctx.markdown() ? s.replace("|", "\\|") : s;
    }

    private String scoreCell(Ctx ctx, BenchmarkVariantResult v, Verdict verdict) {
        return scoreCell(ctx, ctx.value(v), v.error(), verdict);
    }

    /** "* 52,310.4 ± 410.2": mark and score colored by verdict, error dimmed. */
    private String scoreCell(Ctx ctx, double value, Double error, Verdict verdict) {
        return marked(num(value, ctx.dp()), verdict) + dim(errorText(ctx, error));
    }

    /** The marks keep the result readable where there is no color, such as pasted text. */
    private String marked(String text, Verdict verdict) {
        String mark = switch (verdict) {
            case BEST -> BEST_MARK + " ";
            case TIED -> TIE_MARK + " ";
            case WORST, NEUTRAL -> "";
        };
        return ColorEngine.applyMarkup(mark + text, verdict, renderTheme);
    }

    private static String errorText(Ctx ctx, Double error) {
        if (ctx.metric() != null) return ""; // JMH gives no error for percentiles
        return " ± " + (error == null ? "NaN" : num(error, ctx.dp()));
    }

    private void addPercentileCells(List<String> row, PercentileSet set, Comparison cmp, int pos, int dp) {
        List<Percentile> shown = percentiles();
        for (int c = 0; c < shown.size(); c++) {
            Verdict v = cmp.percentiles().get(c).verdict(pos);
            if (v == Verdict.TIED) v = Verdict.NEUTRAL; // ties in a percentile column are just noise
            row.add(ColorEngine.applyMarkup(num(shown.get(c).of(set), dp), v, renderTheme));
        }
    }

    private String allocCell(GroupRole counter, Verdict verdict) {
        if (counter == null) return NO_VALUE;
        return ColorEngine.applyMarkup(plainNum(counter.score()), verdict, renderTheme);
    }

    private static String allocUnit(BenchmarkGroup group) {
        return group.variants().stream().map(v -> counterOf(v, HEADLINE_COUNTER)).filter(Objects::nonNull)
                .map(c -> c.scoreUnit().raw()).findFirst().orElse("B/op");
    }

    private static GroupRole counterOf(BenchmarkVariantResult v, String name) {
        if (v.counters() == null) return null;
        return v.counters().stream().filter(c -> c.name().equals(name)).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ comparison

    private List<Percentile> percentiles() {
        return verbose ? Percentile.EVERY : Percentile.COMMON;
    }

    private static Analysis compareScores(Ctx ctx, List<BenchmarkVariantResult> block) {
        return compareValues(ctx, block.stream().map(ctx::value).toList(),
                block.stream().map(BenchmarkVariantResult::error).toList(), block.getFirst().scoreUnit().kind());
    }

    private static Analysis compareValues(Ctx ctx, List<Double> values, List<Double> errors, ScoreUnit.Kind kind) {
        return ColorEngine.analyze(values, ctx.metric() == null ? errors : null, rankedKind(ctx, kind));
    }

    private List<Analysis> comparePercentiles(Ctx ctx, List<PercentileSet> sets, ScoreUnit.Kind kind) {
        if (!ctx.showPercentiles()) return List.of();
        return percentiles().stream()
                .map(p -> ColorEngine.analyze(sets.stream().map(p::of).toList(), null, rankedKind(ctx, kind)))
                .toList();
    }

    private static Analysis counterAnalysis(Ctx ctx, List<BenchmarkVariantResult> block, String name) {
        List<Double> scores = new ArrayList<>();
        List<Double> errors = new ArrayList<>();
        ScoreUnit.Kind kind = ScoreUnit.Kind.NONE;

        for (BenchmarkVariantResult v : block) {
            GroupRole c = counterOf(v, name);
            scores.add(c == null ? Double.NaN : c.score());
            errors.add(c == null ? null : c.error());
            if (c != null && kind == ScoreUnit.Kind.NONE) kind = c.scoreUnit().kind();
        }
        return ColorEngine.analyze(scores, errors, rankedKind(ctx, kind));
    }

    /** Without a comparison axis the rows differ in scale only, so there is nothing to rank either. */
    private static ScoreUnit.Kind rankedKind(Ctx ctx, ScoreUnit.Kind kind) {
        return ctx.layout().scaling() || !ctx.ranked() ? ScoreUnit.Kind.NONE : kind;
    }

    // ------------------------------------------------------------------ counters table (--counters)

    /**
     * Every counter except the headline one already shown inline. Empty when there is nothing to show.
     * Results without counters are left out, and so are params that only those results have.
     * Too many counters for one line are spread over several tables, since a wrapped table is unreadable.
     */
    private List<Table> buildCounterTables(BenchmarkGroup group, TableType tableType) {
        // counter name -> unit, in first-seen order
        Map<String, String> units = new LinkedHashMap<>();
        List<BenchmarkVariantResult> withCounters = new ArrayList<>();
        for (BenchmarkVariantResult v : group.variants()) {
            if (v.counters() == null) continue;
            List<GroupRole> shown = v.counters().stream().filter(c -> !c.name().equals(HEADLINE_COUNTER)).toList();
            for (GroupRole c : shown) units.putIfAbsent(c.name(), c.scoreUnit().raw());
            if (!shown.isEmpty()) withCounters.add(v);
        }
        if (units.isEmpty()) return List.of();

        List<String> usedKeys = group.paramKeys().stream()
                .filter(k -> withCounters.stream().anyMatch(v -> !v.params().getOrDefault(k, "").isBlank())).toList();
        Ctx ctx = context(new BenchmarkGroup(group.benchmarkName(), usedKeys, withCounters, group.fileKey(), group.ranked()), tableType);

        // Most counters are counts, which read better without decimals.
        Map<String, Integer> decimals = new HashMap<>();
        for (String name : units.keySet()) {
            boolean whole = withCounters.stream().map(v -> counterOf(v, name)).filter(Objects::nonNull)
                    .allMatch(c -> c.score() == Math.rint(c.score()));
            decimals.put(name, whole ? 0 : 3);
        }

        // "#" only says that it is a count, which the numbers already show.
        Map<String, String> titles = new LinkedHashMap<>();
        units.forEach((name, unit) -> titles.put(name, unit.equals("#") ? name : name + " (" + unit + ")"));

        List<Table> tables = new ArrayList<>();
        List<List<String>> parts = countersPerTable == AS_MANY_AS_FIT
                ? splitByWidth(withCounters, usedKeys, titles, decimals, tableType)
                : splitByCount(List.copyOf(titles.keySet()), countersPerTable);
        for (List<String> names : parts) {
            tables.add(buildCounterTable(ctx, names, titles, decimals, tableType));
        }
        return tables;
    }

    private static List<List<String>> splitByCount(List<String> names, int size) {
        List<List<String>> parts = new ArrayList<>();
        for (int i = 0; i < names.size(); i += size) parts.add(names.subList(i, Math.min(names.size(), i + size)));
        return parts;
    }

    /** Fills each table with as many counters as fit. Markdown is not split, because it scrolls instead of wrapping. */
    private static List<List<String>> splitByWidth(List<BenchmarkVariantResult> results, List<String> paramKeys,
                                                   Map<String, String> titles, Map<String, Integer> decimals, TableType tableType) {
        if (tableType == TableType.MARKDOWN) return List.of(List.copyOf(titles.keySet()));

        int paramsWidth = FRAME_WIDTH;
        for (String k : paramKeys) {
            int widest = results.stream().mapToInt(v -> v.params().getOrDefault(k, "").length()).max().orElse(0);
            paramsWidth += Math.max(k.length(), widest) + 1;
        }

        List<List<String>> parts = new ArrayList<>();
        int width = 0;
        for (String name : titles.keySet()) {
            int widest = results.stream().map(v -> counterOf(v, name)).filter(Objects::nonNull)
                    .mapToInt(c -> num(c.score(), decimals.get(name)).length()).max().orElse(0);
            int column = Math.max(titles.get(name).length(), widest) + 1;

            if (parts.isEmpty() || width + column > MAX_COUNTERS_WIDTH) {
                parts.add(new ArrayList<>());
                width = paramsWidth;
            }
            parts.getLast().add(name);
            width += column;
        }
        return parts;
    }

    private Table buildCounterTable(Ctx ctx, List<String> names, Map<String, String> titles,
                                    Map<String, Integer> decimals, TableType tableType) {
        Layout layout = ctx.layout();
        List<String> headers = new ArrayList<>(appendHeader(layout.fixedKeys()));
        headers.addAll(appendHeader(layout.axisKeys()));
        int firstNumericCol = headers.size();
        for (String name : names) headers.add(renderTheme.header().on(titles.get(name)));
        Table table = table(tableType, headers, firstNumericCol);

        boolean firstBlock = true;
        for (List<BenchmarkVariantResult> block : layout.blocks()) {
            if (!firstBlock) table.row(blankRow(headers.size()));
            firstBlock = false;

            Map<String, Analysis> analyses = new HashMap<>();
            for (String name : names) analyses.put(name, counterAnalysis(ctx, block, name));

            for (int i = 0; i < block.size(); i++) {
                BenchmarkVariantResult v = block.get(i);
                List<String> row = new ArrayList<>();
                addParamCells(row, ctx, v, layout.scaling() || i == 0, true, false);

                for (String name : names) {
                    GroupRole c = counterOf(v, name);
                    row.add(c == null ? NO_VALUE
                            : ColorEngine.applyMarkup(num(c.score(), decimals.get(name)), analyses.get(name).verdict(i), renderTheme));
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

    /**
     * Decimal places chosen from the smallest main score in the table so columns stay aligned and readable.
     * Group roles and counters are left out: one that is almost zero would stretch every other number.
     */
    private static int decimalsFor(List<BenchmarkVariantResult> variants, Ctx ctx) {
        double min = Double.MAX_VALUE;
        for (BenchmarkVariantResult v : variants) min = minPositive(min, ctx.value(v));
        if (min == Double.MAX_VALUE) return 3;
        if (min >= 1000) return 1;
        if (min >= 100) return 2;
        if (min >= 0.1) return 3;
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

    List<String> appendHeader(List<String> list) {
        return list.stream().map(s -> renderTheme.header().on(Character.toString(s.charAt(0)).toUpperCase(Locale.ROOT) + s.substring(1))).toList();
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
