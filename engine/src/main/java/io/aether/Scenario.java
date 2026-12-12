package io.aether;

import java.util.*;

public interface Scenario extends AutoCloseable {
    enum Step { NOTE, PUBLISH, RESTART, READ }
    record Observation(Step step, String phase, String expected, String actual) {}
    record Recipe(int version, String rule, List<Step> steps) {
        public Recipe {
            steps = List.copyOf(steps);
            if (version != 1 || !"published-title-survives-restart".equals(rule) || steps.size() > 32)
                throw new IllegalArgumentException("Unsupported recipe");
        }
    }
    record Run(String runId, String execution, String verdict, List<Observation> evidence, String detail) {
        public Run { evidence = List.copyOf(evidence); }
        public boolean violation() { return execution.equals("COMPLETED") && verdict.equals("VIOLATED"); }
    }
    Observation apply(Step step) throws Exception;
    void close() throws Exception;
}
