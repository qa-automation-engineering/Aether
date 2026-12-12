package io.aether;

import java.util.List;
import static io.aether.Scenario.Observation;

/** A side-effect-free assertion over observations from an application-owned fixture. */
@FunctionalInterface
public interface ObservedRule {
    enum Outcome { SATISFIED, VIOLATED, UNKNOWN }
    Outcome evaluate(List<Observation> observations);
}
