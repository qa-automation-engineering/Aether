package io.aether.model;

import java.util.List;
import java.util.Objects;

/** A bounded, deterministic model of local application values. States must be immutable. */
public interface ValueModel<S> {
    String id();
    int version();
    S initial();
    List<String> enabled(S state);
    S apply(S state, String action);
    String stateKey(S state);
    Check observe(S state);

    enum Verdict { PASS, FAIL, UNKNOWN }

    /** The same rule can apply to several logical objects and kinds of effect. */
    record Check(String rule, String object, String effect, Verdict verdict, String expected, String actual) {
        public Check(String rule, Verdict verdict, String expected, String actual) {
            this(rule, "model", "value", verdict, expected, actual);
        }

        public Check {
            if (rule == null || rule.isBlank()) throw new IllegalArgumentException("Missing rule ID");
            if (object == null || object.isBlank() || effect == null || effect.isBlank())
                throw new IllegalArgumentException("Missing object or effect");
            Objects.requireNonNull(verdict);
            Objects.requireNonNull(expected);
            Objects.requireNonNull(actual);
        }
    }
}
