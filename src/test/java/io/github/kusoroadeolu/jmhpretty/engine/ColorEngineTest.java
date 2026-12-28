package io.github.kusoroadeolu.jmhpretty.engine;

import io.github.kusoroadeolu.jmhpretty.model.ScoreUnit.Kind;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static io.github.kusoroadeolu.jmhpretty.engine.ColorEngine.Verdict.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ColorEngineTest {

    @Test
    void ranksScoresWhoseErrorsDoNotOverlap() {
        var a = ColorEngine.analyze(List.of(100.0, 101.0, 300.0), List.of(2.0, 2.0, 2.0), Kind.LATENCY);
        assertEquals(List.of(BEST, TIED, WORST), a.verdicts());
    }

    @Test
    void higherIsBetterForThroughput() {
        var a = ColorEngine.analyze(List.of(100.0, 300.0), List.of(1.0, 1.0), Kind.THROUGHPUT);
        assertEquals(List.of(WORST, BEST), a.verdicts());
    }

    @Test
    void ranksNothingWhenTheBestScoreHasNoError() {
        var a = ColorEngine.analyze(List.of(100.0, 300.0), Arrays.asList(null, 1.0), Kind.LATENCY);
        assertEquals(List.of(UNKNOWN, UNKNOWN), a.verdicts());
        assertEquals(List.of(1.0, 3.0), a.ratios());
    }

    @Test
    void oneMissingErrorDoesNotBlockTheOtherRows() {
        var a = ColorEngine.analyze(List.of(100.0, 900.0, 300.0), Arrays.asList(1.0, null, 1.0), Kind.LATENCY);
        assertEquals(List.of(BEST, UNKNOWN, WORST), a.verdicts());
    }

    @Test
    void valuesThatNeverCarryAnErrorAreStillRanked() {
        var a = ColorEngine.analyze(List.of(100.0, 300.0), null, Kind.LATENCY);
        assertEquals(List.of(BEST, WORST), a.verdicts());
    }
}
