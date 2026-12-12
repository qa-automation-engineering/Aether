package io.aether.model;

import java.util.List;
import java.util.TreeSet;
import static io.aether.model.ValueModel.Verdict.UNKNOWN;

/** Standalone replay runtime shared by the engine and exported JUnit regressions. */
public final class ModelReplay {
    private ModelReplay() {}

    static <S> List<String> enabled(ValueModel<S> model, S state) {
        var values = new TreeSet<String>();
        for (String action : model.enabled(state)) {
            if (action == null || action.isBlank() || !values.add(action))
                throw new IllegalArgumentException("Invalid or duplicate action");
        }
        return List.copyOf(values);
    }

    public static <S> ValueModel.Check replay(ValueModel<S> model, ModelRecipe recipe) {
        if (!model.id().equals(recipe.model()) || model.version() != recipe.version())
            throw new IllegalArgumentException("Model identity or version mismatch");
        S state = model.initial();
        for (String action : recipe.actions()) {
            if (!enabled(model, state).contains(action))
                return unknown(recipe, "enabled action", action);
            state = model.apply(state, action);
        }
        var result = model.observe(state);
        if (!result.rule().equals(recipe.rule()) || !result.object().equals(recipe.object())
                || !result.effect().equals(recipe.effect()))
            return unknown(recipe, "same rule, object and effect", result.rule() + "/" + result.object() + "/" + result.effect());
        return result;
    }

    private static ValueModel.Check unknown(ModelRecipe recipe, String expected, String actual) {
        return new ValueModel.Check(recipe.rule(), recipe.object(), recipe.effect(), UNKNOWN, expected, actual);
    }
}
