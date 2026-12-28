package io.github.kusoroadeolu.jmhpretty;

import io.github.kusoroadeolu.clique.configuration.TableType;
import io.github.kusoroadeolu.jmhpretty.engine.MethodComparison;
import io.github.kusoroadeolu.jmhpretty.engine.ResultRenderer;
import io.github.kusoroadeolu.jmhpretty.model.ParsedRun;
import io.github.kusoroadeolu.jmhpretty.model.RenderTheme;
import io.github.kusoroadeolu.jmhpretty.utils.FileUtils;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

public class JmhPrettyPrinter {
    private final ResultRenderer builder;

    private JmhPrettyPrinter(ResultRenderer builder) {
        this.builder = builder;
    }

    public static Builder builder() {
        return new Builder();
    }

    public void print(String filePath) {
        Objects.requireNonNull(filePath);
        ParsedRun run = FileUtils.readJmhJson(filePath);
        if (run.groups().isEmpty()) {
            System.err.println("No benchmark results in " + filePath);
            return;
        }
        warnAboutUnknownCompareKeys(run);
        builder.renderOutput(run, TableType.COMPACT, true);
    }

    public static class Builder {
        private boolean verbose = false;
        private boolean showCounters = false;
        private final Set<String> compareBy = new LinkedHashSet<>();
        private RenderTheme renderTheme;

        private Builder() {}

        public Builder verbose() {
            this.verbose = true;
            return this;
        }

        /** Also print a table with every profiler metric / aux counter besides the headline allocation column. */
        public Builder showCounters() {
            this.showCounters = true;
            return this;
        }

        /** Force which @Param keys are the comparison axis instead of auto-detecting non-numeric ones. */
        public Builder compareBy(String... paramKeys) {
            compareBy.addAll(Arrays.asList(paramKeys));
            return this;
        }

        public Builder renderTheme(RenderTheme renderTheme) {
            this.renderTheme = renderTheme;
            return this;
        }

        public JmhPrettyPrinter build() {
            RenderTheme theme = renderTheme == null ? RenderTheme.DEFAULT : renderTheme;
            return new JmhPrettyPrinter(new ResultRenderer(verbose, showCounters, compareBy, theme));
        }
    }

    private void warnAboutUnknownCompareKeys(ParsedRun run) {
        Set<String> known = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        run.groups().forEach(g -> known.addAll(g.paramKeys()));
        known.add(MethodComparison.METHOD_KEY);

        for (String key : builder.compareBy()) {
            if (known.contains(key)) continue;
            System.err.println("Warning: no @Param named '" + key + "' to compare by. "
                    + "Available: " + String.join(", ", known));
        }
    }
}