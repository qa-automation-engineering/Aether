package io.aether.model;

import java.util.List;

public record ModelRecipe(String model, int version, String rule, String object, String effect, List<String> actions) {
    public ModelRecipe {
        if (model == null || model.isBlank() || rule == null || rule.isBlank()
                || object == null || object.isBlank() || effect == null || effect.isBlank())
            throw new IllegalArgumentException("Missing model or observation identity");
        if (actions == null || actions.size() > 512 || version < 1 ||
                actions.stream().anyMatch(a -> a == null || a.isBlank()))
            throw new IllegalArgumentException("Invalid model recipe");
        actions = List.copyOf(actions);
    }

    ModelRecipe withActions(List<String> candidate) {
        return new ModelRecipe(model, version, rule, object, effect, candidate);
    }
}
