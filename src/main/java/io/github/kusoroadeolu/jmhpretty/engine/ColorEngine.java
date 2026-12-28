package io.github.kusoroadeolu.jmhpretty.engine;

import io.github.kusoroadeolu.jmhpretty.model.RenderTheme;
import io.github.kusoroadeolu.jmhpretty.model.ScoreUnit;

import java.util.Arrays;
import java.util.List;

public final class ColorEngine {

    private ColorEngine() {}

    public enum Verdict {
        BEST,     // best score, and clearly distinguishable from at least one other
        TIED,     // interval overlaps the best one: can't tell them apart
        WORST,    // clearly worse than best, and in the worst tier
        UNKNOWN,  // JMH reported no error for it or for the best score, so the gap proves nothing
        NEUTRAL
    }

    public record Analysis(List<Verdict> verdicts, List<Double> ratios) {
        public Verdict verdict(int index) {
            return verdicts.get(index);
        }

        public Double ratio(int index) {
            return ratios.get(index);
        }
    }

    /**
     * @param errors one entry per score, where a null or non-finite entry means JMH could not measure the error
     *               (too few iterations). Pass a null list for values that never carry one, such as percentiles.
     */
    public static Analysis analyze(List<Double> scores, List<Double> errors, ScoreUnit.Kind kind) {
        int n = scores.size();
        Verdict[] verdicts = new Verdict[n];
        Double[] ratios = new Double[n];
        Arrays.fill(verdicts, Verdict.NEUTRAL);

        if (n < 2 || kind == ScoreUnit.Kind.NONE) return wrap(verdicts, ratios);

        boolean higherIsBetter = kind == ScoreUnit.Kind.THROUGHPUT;

        int best = -1;
        for (int i = 0; i < n; i++) {
            double v = scores.get(i);
            if (!Double.isFinite(v)) continue;
            if (best == -1 || (higherIsBetter ? v > scores.get(best) : v < scores.get(best))) best = i;
        }
        if (best == -1) return wrap(verdicts, ratios);

        double bestScore = scores.get(best);
        boolean bestIsKnown = errorKnown(errors, best);
        boolean[] tiedWithBest = new boolean[n];
        int worst = -1;

        for (int i = 0; i < n; i++) {
            double v = scores.get(i);
            if (!Double.isFinite(v)) continue;

            if (v > 0 && bestScore > 0) ratios[i] = higherIsBetter ? bestScore / v : v / bestScore;

            if (!bestIsKnown || !errorKnown(errors, i)) {
                verdicts[i] = Verdict.UNKNOWN;
                continue;
            }

            tiedWithBest[i] = overlaps(scores, errors, best, i);
            if (!tiedWithBest[i] && (worst == -1 || (higherIsBetter ? v < scores.get(worst) : v > scores.get(worst)))) {
                worst = i;
            }
        }

        if (worst == -1) {
            for (int i = 0; i < n; i++) if (tiedWithBest[i]) verdicts[i] = Verdict.TIED;
            return wrap(verdicts, ratios);
        }

        for (int i = 0; i < n; i++) {
            if (!Double.isFinite(scores.get(i)) || verdicts[i] == Verdict.UNKNOWN) continue;
            if (i == best) verdicts[i] = Verdict.BEST;
            else if (tiedWithBest[i]) verdicts[i] = Verdict.TIED;
            else if (overlaps(scores, errors, worst, i)) verdicts[i] = Verdict.WORST;
        }

        return wrap(verdicts, ratios);
    }

    private static boolean overlaps(List<Double> scores, List<Double> errors, int a, int b) {
        return Math.abs(scores.get(a) - scores.get(b)) <= error(errors, a) + error(errors, b);
    }

    private static double error(List<Double> errors, int i) {
        return errors == null ? 0 : errors.get(i);
    }

    private static boolean errorKnown(List<Double> errors, int i) {
        if (errors == null) return true;
        Double e = errors.get(i);
        return e != null && Double.isFinite(e);
    }

    private static Analysis wrap(Verdict[] verdicts, Double[] ratios) {
        return new Analysis(Arrays.asList(verdicts), Arrays.asList(ratios));
    }

    public static String applyMarkup(String cellText, Verdict verdict, RenderTheme renderTheme) {
        return switch (verdict) {
            case BEST -> renderTheme.best().on(cellText);
            case TIED -> renderTheme.tie().on(cellText);
            case WORST -> renderTheme.worst().on(cellText);
            case NEUTRAL, UNKNOWN -> cellText;
        };
    }
}