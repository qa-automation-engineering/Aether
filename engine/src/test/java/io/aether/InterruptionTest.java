package io.aether;

import org.junit.jupiter.api.Test;
import static io.aether.Scenario.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

class InterruptionTest {
    @Test void interruptedFixtureClosesAndPreservesInterrupt() {
        AtomicBoolean closed = new AtomicBoolean();
        try {
            var result = Engine.evaluate(List.of(Step.PUBLISH), () -> new Scenario() {
                public Observation apply(Step step) throws InterruptedException {
                    throw new InterruptedException("Stopped while awaiting fixture");
                }
                public void close() { closed.set(true); }
            }, ignored -> ObservedRule.Outcome.SATISFIED);
            assertTrue(closed.get());
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals("INTERRUPTED", result.execution());
            assertEquals("UNKNOWN", result.verdict());
        } finally { Thread.interrupted(); }
    }
}
