package io.aether;

import io.aether.model.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static io.aether.model.ValueModel.Verdict.*;
import static org.junit.jupiter.api.Assertions.*;

class OrderAnalysisTest {
    static class History implements ValueModel<String> {
        public String id() { return "history"; }
        public int version() { return 1; }
        public String initial() { return ""; }
        public List<String> enabled(String s) { return List.of("a","b","c"); }
        public String apply(String s,String action) { return s+action; }
        public String stateKey(String s) { return s; }
        public Check observe(String s) {
            boolean ordered = s.indexOf("a")>=0 && s.indexOf("c")>s.indexOf("a");
            return new Check("order",ordered ? FAIL : PASS,"c before a",s);
        }
    }
    final History model = new History();
    final ModelRecipe input = new ModelRecipe("history",1,"order","model","value",List.of("a","b","c"));

    @Test void keepsRequiredPrecedenceAndEnumeratesThreeConfirmedOrders() {
        var verified = OrderAnalysis.analyze(model,input,100);
        assertEquals(List.of(new OrderAnalysis.Edge(0,2)),verified.constraints());
        assertEquals(3,verified.verifiedSchedules());
        assertTrue(verified.complete());
    }

    @Test void revertsLastUnverifiedRelaxationAtTheBudget() {
        var partial = OrderAnalysis.analyze(model,input,1);
        assertFalse(partial.complete());
        assertEquals(1,partial.verifiedSchedules());
        assertEquals(3,partial.constraints().size());
    }
}
