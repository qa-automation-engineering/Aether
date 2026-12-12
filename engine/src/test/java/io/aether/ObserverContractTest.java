package io.aether;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ObserverContractTest {
    static Scenario noAction(){return new Scenario(){
        public Scenario.Observation apply(Scenario.Step s){return new Scenario.Observation(s,"unit","","");}
        public void close(){}
    };}
    @Test void throwingOrUndecidedCustomRuleCannotPass(){
        assertEquals("ENV_ERROR",Engine.evaluate(List.of(),ObserverContractTest::noAction,e->{throw new IllegalStateException("stale observer");}).execution());
        assertEquals("UNKNOWN",Engine.evaluate(List.of(),ObserverContractTest::noAction,e->ObservedRule.Outcome.UNKNOWN).verdict());
    }
}
