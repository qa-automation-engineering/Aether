package io.aether;

import io.aether.model.ModelSearch;
import io.aether.model.ModelRecipe;
import io.aether.model.ValueModel;
import org.junit.jupiter.api.Test;
import java.util.List;
import static io.aether.model.ModelSearch.*;
import static io.aether.model.ValueModel.Verdict.*;
import static org.junit.jupiter.api.Assertions.*;

class ModelSearchTest {
    static class Counter implements ValueModel<Integer> {
        public String id() { return "counter"; }
        public int version() { return 2; }
        public Integer initial() { return 0; }
        public List<String> enabled(Integer state) { return state < 4 ? List.of("advance","wait") : List.of(); }
        public Integer apply(Integer state,String action) { return action.equals("advance") ? state + 1 : state; }
        public String stateKey(Integer state) { return "same key"; }
        public Check observe(Integer state) {
            return new Check("counter.value", "counter-A", "display", state == 4 ? FAIL : PASS, "below four", state.toString());
        }
    }
    private final Counter model = new Counter();
    private final Limits limits = new Limits(500,6,200);

    @Test void repeatedActionsAndCollidingStateKeysStillFindTheFailure() {
        var result = ModelSearch.find(model, limits, Strategy.COVERAGE, 42);
        assertEquals(result,ModelSearch.find(model,limits, Strategy.COVERAGE,42));
        assertEquals(Stop.FOUND,result.stop());
        assertEquals(1,result.distinctStates());
        assertEquals(result.observation(),ModelSearch.replay(model,result.recipe()));
    }

    private ModelRecipe recipe(List<String> actions) {
        return new ModelRecipe(model.id(),2,"counter.value","counter-A","display",actions);
    }

    @Test void reductionDropsNoiseButPreservesRepeatedRequiredActions() {
        var original = recipe(List.of("wait","advance","wait","advance","advance","wait","advance"));
        assertFalse(ModelSearch.shrink(model,original,1).complete());
        var reduced = ModelSearch.shrink(model,original,100);
        assertTrue(reduced.complete());
        assertEquals(List.of("advance","advance","advance","advance"),reduced.recipe().actions());
    }

    @Test void foreignIdentityAndDisabledActionCannotConfirmARecipe() {
        assertEquals(UNKNOWN,ModelSearch.replay(model,recipe(List.of("missing"))).verdict());
        assertEquals(UNKNOWN,ModelSearch.replay(model,new ModelRecipe("counter",2,"counter.value","counter-B","display",List.of())).verdict());
        assertThrows(IllegalArgumentException.class,() -> ModelSearch.replay(model,new ModelRecipe("counter",1,"counter.value","counter-A","display",List.of())));
    }

    @Test void checksBudgetExhaustionAndUnobservedOutcomes() {
        var result = ModelSearch.find(model,new Limits(1,2,1),Strategy.RANDOM,1);
        assertEquals(Stop.BUDGET,result.stop());
        assertEquals(1,result.executions());
        assertTrue(result.truncated());
        assertEquals(0,result.exitCode());
        var silent = new Counter() {
            public Check observe(Integer state) { return new Check("value",UNKNOWN,"observation","absent"); }
            public List<String> enabled(Integer state) { return List.of(); }
        };
        var empty = ModelSearch.find(silent,limits,Strategy.COVERAGE,1);
        assertEquals(40,empty.exitCode());
        assertEquals(0,empty.checked());
        assertEquals(Stop.EXHAUSTED,empty.stop());
    }

    @Test void invalidAdapterActionsAreRejected() {
        var ambiguous = new Counter() {
            public List<String> enabled(Integer state) { return List.of("advance","advance"); }
        };
        assertThrows(IllegalArgumentException.class,() -> ModelSearch.find(ambiguous,limits,Strategy.COVERAGE,1));
    }

    @Test void initialViolationHasAnEmptyReproducibleHistory() {
        var broken = new Counter() {
            public Check observe(Integer state) { return new Check("initial",FAIL,"zero","one"); }
        };
        var first = ModelSearch.find(broken,limits,Strategy.COVERAGE,21);
        assertEquals(List.of(),first.recipe().actions());
        assertEquals(10,first.exitCode());
        var reduced = ModelSearch.shrink(broken,first.recipe(),1);
        assertTrue(reduced.complete());
        assertEquals(0,reduced.trials());
    }
}
