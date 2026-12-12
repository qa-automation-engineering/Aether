package io.aether.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.aether.model.ValueModel.Verdict.*;

class AlgorithmOracleTest {
    private static class Words implements ValueModel<String> {
        final Set<String> violations;
        Words(Set<String> violations) { this.violations=violations; }
        public String id() { return "words"; }
        public int version() { return 1; }
        public String initial() { return ""; }
        public List<String> enabled(String s) { return s.length()<4 ? List.of("a","b") : List.of(); }
        public String apply(String s,String a) { return s+a; }
        public String stateKey(String s) { return "deliberate collision"; }
        public Check observe(String s) {
            return new Check("value",violations.contains(s)? FAIL : PASS,"valid",s);
        }
    }

    @Test void boundedSearchAgreesWithIndependentEnumeration() {
        var queue=new ArrayDeque<String>();
        var words=new ArrayList<String>();
        queue.add("");
        while(!queue.isEmpty()){
            String s=queue.removeFirst();
            words.add(s);
            if(s.length()<4){queue.add(s+"a");queue.add(s+"b");}
        }
        assertEquals(31,words.size());
        for(String target:words) for(var strategy:ModelSearch.Strategy.values()){
            var report=ModelSearch.find(new Words(Set.of(target)),new ModelSearch.Limits(31,4,32),strategy,17);
            assertEquals(ModelSearch.Stop.FOUND,report.stop(),target);
            assertEquals(target,String.join("",report.recipe().actions()));
        }
        var empty=ModelSearch.find(new Words(Set.of()),new ModelSearch.Limits(31,4,32),ModelSearch.Strategy.COVERAGE,0);
        assertEquals(ModelSearch.Stop.EXHAUSTED,empty.stop());
        assertEquals(31,empty.checked());
        assertFalse(empty.truncated());
    }

    private static void permutations(List<String> values,int start,List<List<String>> result) {
        if(start==values.size()) {result.add(List.copyOf(values));return;}
        for(int i=start;i<values.size();i++){
            Collections.swap(values,i,start);
            permutations(values,start+1,result);
            Collections.swap(values,i,start);
        }
    }

    @Test void allPermittedSchedulesPreserveFailureEvenWhenBudgetRunsOut() {
        var actions=List.of("a","b","c","d");
        var orders=new ArrayList<List<String>>();
        permutations(new ArrayList<>(actions),0,orders);
        assertEquals(24,orders.size());
        for(int seed=0;seed<32;seed++){
            Set<String> failing=new HashSet<>(Set.of("abcd"));
            var random=new java.util.Random(seed);
            for(var order:orders) if(random.nextBoolean()) failing.add(String.join("",order));
            var model=new Words(failing){
                public List<String> enabled(String s){return actions.stream().filter(a->!s.contains(a)).toList();}
            };
            var recipe=new ModelRecipe("words",1,"value","model","value",actions);
            for(int budget:List.of(1,3,7,23,1000)){
                var result=OrderAnalysis.analyze(model,recipe,budget);
                int permitted=0;
                for(var order:orders) {
                    boolean allowed=result.constraints().stream().allMatch(edge ->
                            order.indexOf(actions.get(edge.before()))<order.indexOf(actions.get(edge.after())));
                    if(allowed){permitted++; assertTrue(failing.contains(String.join("",order)));}
                }
                assertEquals(permitted,result.verifiedSchedules());
                assertTrue(result.schedulesExamined()<=budget);
            }
        }
    }

    @Test void everyCompletedReductionIsOneMinimalInAnIndependentPredicate() {
        var model=new Words(Set.of()){
            public List<String> enabled(String s){return List.of("a","b");}
            public Check observe(String s){return new Check("value",s.contains("aa")&&s.endsWith("b")?FAIL:PASS,"valid",s);}
        };
        for(int seed=0;seed<64;seed++){
            var rnd=new java.util.Random(seed);
            var list=new ArrayList<String>();
            for(int i=0;i<12;i++) list.add(rnd.nextBoolean()?"a":"b");
            list.addAll(List.of("a","a","b"));
            var recipe=new ModelRecipe("words",1,"value","model","value",list);
            var result=ModelSearch.shrink(model,recipe,500);
            assertTrue(result.complete());
            var kept=result.recipe().actions();
            assertEquals(FAIL,model.observe(String.join("",kept)).verdict());
            for(int i=0;i<kept.size();i++){
                var smaller=new ArrayList<>(kept);smaller.remove(i);
                assertEquals(PASS,model.observe(String.join("",smaller)).verdict());
            }
        }
    }
}
