package io.aether.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static io.aether.model.ValueModel.Verdict.FAIL;

/** Attempts to remove precedence relations from a confirmed short immutable-model history. */
public final class OrderAnalysis {
    private OrderAnalysis() {}

    public record Edge(int before, int after) {}
    public record Result(List<String> actions, List<Edge> constraints, int schedulesExamined,
                         int verifiedSchedules, boolean complete) {}

    public static <S> Result analyze(ValueModel<S> model, ModelRecipe recipe, int budget) {
        if (budget < 1 || budget > 100_000) throw new IllegalArgumentException("Order budget must be 1..100000");
        if (ModelSearch.replay(model, recipe).verdict() != FAIL)
            throw new IllegalArgumentException("The input must reproduce the same violation");
        int n = recipe.actions().size();
        if (n > 10) throw new IllegalArgumentException("Order analysis supports at most ten retained actions");
        // All pairs represent the original total order. Removing a transitive edge alone
        // can leave the poset unchanged; every retained weakening is checked cumulatively.
        List<Edge> edges = new ArrayList<>();
        for (int i = 0; i < n; i++)
            for (int j = i + 1; j < n; j++)
                edges.add(new Edge(i, j));
        var search = new Verifier<>(model,recipe,budget);
        int verified = 1;
        for (var edge : List.copyOf(edges)) {
            edges.remove(edge);
            search.schedules = 0;
            if (search.enumerate(edges,new boolean[n],new ArrayList<>()))
                verified = search.schedules;
            else {
                edges.add(edge);
                if (search.outOfBudget) break;
            }
        }
        return new Result(recipe.actions(), List.copyOf(edges),search.schedulesExamined, verified,!search.outOfBudget);
    }

    private static final class Verifier<S> {
        final ValueModel<S> model;
        final ModelRecipe original;
        final int budget;
        final Set<List<String>> confirmed = new HashSet<>();
        int schedulesExamined;
        int schedules;
        boolean outOfBudget;

        Verifier(ValueModel<S> model, ModelRecipe original, int budget) {
            this.model = model;
            this.original = original;
            this.budget = budget;
        }

        boolean enumerate(List<Edge> edges, boolean[] used, List<String> path) {
            if (used.length == path.size()) {
                // Count every schedule, even equivalent paths, so the budget bounds enumeration.
                if (schedulesExamined >= budget) { outOfBudget = true; return false; }
                schedulesExamined++;
                schedules++;
                if (confirmed.contains(path)) return true;
                var candidate = original.withActions(path);
                if (ModelSearch.replay(model,candidate).verdict() != FAIL) return false;
                confirmed.add(candidate.actions());
                return true;
            }
            for (int i=0; i<used.length; i++) {
                if (used[i] || blocked(i,edges,used)) continue;
                used[i]=true;
                path.add(original.actions().get(i));
                boolean ok=enumerate(edges,used,path);
                path.removeLast();
                used[i]=false;
                if (!ok) return false;
            }
            return true;
        }

        private boolean blocked(int index,List<Edge> edges,boolean[] used) {
            for (var edge:edges)
                if (edge.after()==index && !used[edge.before()]) return true;
            return false;
        }
    }
}
