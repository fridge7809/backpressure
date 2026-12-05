package backpressure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import backpressure.metrics.Metric;
import backpressure.rules.Rule;
import backpressure.config.Config;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

/** The flag rule as a pure function (FR-3). */
class RuleTest {
    static final Rule COGNITIVE = Config.shipped().ruleFor("A.java", Metric.COGNITIVE);

    static boolean fires(Rule r, Integer before, int after) {
        return r.fires(before == null ? OptionalInt.empty() : OptionalInt.of(before), after);
    }

    @Test
    void newMethodFlagsOnlyAboveThreshold() {
        assertEquals(15, COGNITIVE.threshold());
        assertFalse(fires(COGNITIVE, null, 15));
        assertTrue(fires(COGNITIVE, null, 16));
    }

    @Test
    void modifiedMethodGoingFrom10To25IsFlagged() {
        assertTrue(fires(COGNITIVE, 10, 25));
    }

    @Test
    void smallIncreaseUnderDeadBandIsQuietEvenWhenHigh() {
        assertFalse(fires(COGNITIVE, 40, 41));
        assertFalse(fires(COGNITIVE, 80, 81));
        assertTrue(fires(COGNITIVE, 40, 45));
    }

    @Test
    void increaseOnTinyMethodIsQuietBelowFloor() {
        var length = Config.shipped().ruleFor("A.java", Metric.LENGTH);
        assertFalse(fires(length, 2, 8), "increase 6 clears the dead band, but 8 is under the floor");
        assertTrue(fires(length, 2, length.floor()));
        assertFalse(fires(COGNITIVE, 2, 7));
        assertTrue(fires(COGNITIVE, 2, 8));
    }

    @Test
    void decreasesNeverFire() {
        assertFalse(fires(COGNITIVE, 40, 20));
        assertFalse(fires(COGNITIVE, 40, 40));
    }

    @Test
    void defaultFloorIsHalfTheThresholdRoundedUp() {
        assertEquals(new Rule(15, 5, 8), Rule.withDefaultFloor(15, 5));
    }

    @Test
    void addingOneParameterToAModifiedMethodIsQuiet() {
        assertFalse(fires(Config.shipped().ruleFor("A.java", Metric.PARAMS), 7, 8));
    }

    @Test
    void everyMetricHasADefault() {
        for (var m : Metric.values()) Config.shipped().ruleFor("x/Y.java", m);
    }

    @Test
    void ruleRendersForOutput() {
        assertEquals(">15", COGNITIVE.describe(OptionalInt.empty()));
        assertEquals("+5,>=8", COGNITIVE.describe(OptionalInt.of(10)));
    }
}
