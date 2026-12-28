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
        NEUTRAL   // in between, or not ranked because JMH reported no error for it or for the best score
    }

    public record Analysis(List<Verdict> verdicts) {
        public Verdict verdict(int index) {
            return verdicts.get(index);
        }
    }

    /** Percentiles carry no error, so a gap smaller than this share of the lower value counts as a tie. */
    private static final double TIE_WITHOUT_ERRORS = 0.10;

    /**
     * @param errors one entry per score, where a null or non-finite entry means JMH could not measure the error
     *               (too few iterations). Pass a null list for values that never carry one, such as percentiles.
     */
    public static Analysis analyze(List<Double> scores, List<Double> errors, ScoreUnit.Kind kind) {
        int n = scores.size();
        Verdict[] verdicts = new Verdict[n];
        Arrays.fill(verdicts, Verdict.NEUTRAL);

        if (n < 2 || kind == ScoreUnit.Kind.NONE) return wrap(verdicts);

        boolean higherIsBetter = kind == ScoreUnit.Kind.THROUGHPUT;

        int best = -1;
        for (int i = 0; i < n; i++) {
            double v = scores.get(i);
            if (!Double.isFinite(v)) continue;
            if (best == -1 || (higherIsBetter ? v > scores.get(best) : v < scores.get(best))) best = i;
        }
        if (best == -1) return wrap(verdicts);

        boolean bestIsKnown = errorKnown(errors, best);
        boolean[] tiedWithBest = new boolean[n];
        int worst = -1;

        for (int i = 0; i < n; i++) {
            double v = scores.get(i);
            if (!Double.isFinite(v)) continue;

            if (!bestIsKnown || !errorKnown(errors, i)) continue;

            tiedWithBest[i] = overlaps(scores, errors, best, i);
            if (!tiedWithBest[i] && (worst == -1 || (higherIsBetter ? v < scores.get(worst) : v > scores.get(worst)))) {
                worst = i;
            }
        }

        if (worst == -1) {
            int tied = 0;
            for (boolean t : tiedWithBest) if (t) tied++;
            // One row on its own is not a tie: the others have no known error.
            for (int i = 0; i < n; i++) if (tied > 1 && tiedWithBest[i]) verdicts[i] = Verdict.TIED;
            return wrap(verdicts);
        }

        for (int i = 0; i < n; i++) {
            if (!Double.isFinite(scores.get(i)) || !bestIsKnown || !errorKnown(errors, i)) continue;
            if (i == best) verdicts[i] = Verdict.BEST;
            else if (tiedWithBest[i]) verdicts[i] = Verdict.TIED;
            else if (overlaps(scores, errors, worst, i)) verdicts[i] = Verdict.WORST;
        }

        return wrap(verdicts);
    }

    private static boolean overlaps(List<Double> scores, List<Double> errors, int a, int b) {
        double gap = Math.abs(scores.get(a) - scores.get(b));
        if (errors == null) return gap < TIE_WITHOUT_ERRORS * Math.min(Math.abs(scores.get(a)), Math.abs(scores.get(b))) || gap == 0;
        return gap <= errors.get(a) + errors.get(b);
    }

    private static boolean errorKnown(List<Double> errors, int i) {
        if (errors == null) return true;
        Double e = errors.get(i);
        return e != null && Double.isFinite(e);
    }

    private static Analysis wrap(Verdict[] verdicts) {
        return new Analysis(Arrays.asList(verdicts));
    }

    public static String applyMarkup(String cellText, Verdict verdict, RenderTheme renderTheme) {
        return switch (verdict) {
            case BEST -> renderTheme.best().on(cellText);
            case TIED -> renderTheme.tie().on(cellText);
            case WORST -> renderTheme.worst().on(cellText);
            case NEUTRAL -> cellText;
        };
    }
}