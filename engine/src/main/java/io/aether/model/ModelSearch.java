package io.aether.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.SplittableRandom;
import static io.aether.model.ModelReplay.enabled;
import static io.aether.model.ValueModel.Verdict.*;

/** Finite exploration of immutable local models. State-key collisions only affect priority. */
public final class ModelSearch {
    private ModelSearch() {}

    public enum Strategy { COVERAGE, RANDOM }
    public enum Stop { FOUND, EXHAUSTED, BUDGET, UNSTABLE }

    public record Limits(int steps, int depth, int frontier) {
        public Limits {
            if (steps < 1 || steps > 1_000_000 || depth < 1 || depth > 512 || frontier < 1 || frontier > 100_000)
                throw new IllegalArgumentException("Invalid model search budget");
        }
    }

    public record Report(Stop stop, int executions, int checked, int unknown, int distinctStates,
                         int pending, boolean truncated, ModelRecipe recipe, ValueModel.Check observation) {
        public int exitCode() {
            if (stop == Stop.FOUND) return 10;
            return stop == Stop.UNSTABLE || checked == 0 ? 40 : 0;
        }
    }

    private record Branch<S>(S state, List<String> path, String action, double rank, long sequence) {}

    public static <S> Report find(ValueModel<S> model, Limits limits, Strategy strategy, long seed) {
        S initial = model.initial();
        var random = new SplittableRandom(seed);
        var order = Comparator.comparingDouble(Branch<S>::rank).thenComparingLong(Branch::sequence);
        var queue = new PriorityQueue<>(order);
        var visits = new HashMap<String, Integer>();
        visits.put(Objects.requireNonNull(model.stateKey(initial)), 1);

        long sequence = 0;
        int count = 0;
        boolean truncated = false;
        var check = model.observe(initial);
        int checked = check.verdict() == UNKNOWN ? 0 : 1;
        int unknown = 1 - checked;
        if (check.verdict() == FAIL)
            return finding(model, check, List.of(), 0, checked, unknown, 1, 0, false);
        for (var action : enabled(model, initial)) {
            if (queue.size() >= limits.frontier()) {
                truncated = true;
                break;
            }
            queue.add(new Branch<>(initial, List.of(), action, random.nextDouble(), sequence++));
        }

        while (!queue.isEmpty() && count < limits.steps()) {
            var next = queue.remove();
            S state = model.apply(next.state(), next.action());
            var extended = new ArrayList<>(next.path());
            extended.add(next.action());
            var path = List.copyOf(extended);
            count++;
            int frequency = visits.merge(Objects.requireNonNull(model.stateKey(state)), 1, Integer::sum);
            check = model.observe(state);
            if (check.verdict() == UNKNOWN) unknown++;
            else checked++;
            if (check.verdict() == FAIL)
                return finding(model, check, path, count, checked, unknown, visits.size(), queue.size(), truncated);

            var actions = enabled(model, state);
            if (path.size() == limits.depth()) {
                if (!actions.isEmpty()) truncated = true;
                continue;
            }
            for (var action : actions) {
                if (queue.size() >= limits.frontier()) {
                    truncated = true;
                    break;
                }
                double rank = random.nextDouble();
                if (strategy == Strategy.COVERAGE) rank += Math.log(frequency) + 0.055 * path.size();
                queue.add(new Branch<>(state, path, action, rank, sequence++));
            }
        }
        var stop = queue.isEmpty() && !truncated ? Stop.EXHAUSTED : Stop.BUDGET;
        return new Report(stop, count, checked, unknown, visits.size(), queue.size(), truncated, null, null);
    }

    private static <S> Report finding(ValueModel<S> model, ValueModel.Check first, List<String> actions,
                                      int count, int checked, int unknown, int distinct, int pending, boolean truncated) {
        var recipe = recipe(model, first, actions);
        var verified = ModelReplay.confirm(model, recipe, first);
        var status = verified.verdict() == FAIL ? Stop.FOUND : Stop.UNSTABLE;
        return new Report(status, count, checked, unknown, distinct, pending, truncated, recipe, verified);
    }

    private static ModelRecipe recipe(ValueModel<?> model, ValueModel.Check check, List<String> actions) {
        return new ModelRecipe(model.id(), model.version(), check.rule(), check.object(), check.effect(), actions);
    }

    public static <S> ValueModel.Check replay(ValueModel<S> model, ModelRecipe recipe) {
        return ModelReplay.verified(model, recipe);
    }

    public record Attempt(int sizeBefore, int fromInclusive, int toExclusive, ValueModel.Verdict verdict) {}
    public record Reduction(ModelRecipe recipe, int trials, boolean complete, List<Attempt> attempts) {}

    public static <S> Reduction shrink(ValueModel<S> model, ModelRecipe original, int budget) {
        if (budget < 1 || budget > 100_000) throw new IllegalArgumentException("Reduction budget must be 1..100000");
        if (replay(model, original).verdict() != FAIL)
            throw new IllegalArgumentException("Input does not reproduce a violation");

        var current = original;
        var attempts = new ArrayList<Attempt>();
        int parts = 2;
        while (!current.actions().isEmpty()) {
            int size = current.actions().size();
            int width = (size + parts - 1) / parts;
            boolean removed = false;
            for (int start = 0; start < size; start += width) {
                if (attempts.size() >= budget)
                    return new Reduction(current, attempts.size(), false, List.copyOf(attempts));
                int end = Math.min(start + width, size);
                var subset = new ArrayList<>(current.actions());
                subset.subList(start, end).clear();
                var candidate = current.withActions(subset);
                var verdict = replay(model, candidate).verdict();
                attempts.add(new Attempt(size, start, end, verdict));
                if (verdict == FAIL) {
                    current = candidate;
                    parts = Math.max(2, parts - 1);
                    removed = true;
                    break;
                }
            }
            if (!removed) {
                if (width == 1) break;
                parts = Math.min(size, parts * 2);
            }
        }
        return new Reduction(current, attempts.size(), true, List.copyOf(attempts));
    }
}
