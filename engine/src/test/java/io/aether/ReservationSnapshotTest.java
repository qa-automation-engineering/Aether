package io.aether;

import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import static io.aether.ObservedRule.Outcome.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Read-only reconciliation over an already completed single-unit inventory snapshot. */
class ReservationSnapshotTest {
    record Snapshot(int initial, Integer available, List<String> reserved, boolean complete) {}
    static ObservedRule.Outcome evaluate(Snapshot snapshot) {
        if(!snapshot.complete() || snapshot.available()==null || snapshot.reserved()==null ||
                snapshot.reserved().stream().anyMatch(java.util.Objects::isNull) ||
                new HashSet<>(snapshot.reserved()).size()!=snapshot.reserved().size()) return UNKNOWN;
        return snapshot.available()>=0 && (long)snapshot.available()+snapshot.reserved().size()==snapshot.initial()
                ? SATISFIED : VIOLATED;
    }
    @Test void oneCompletedReservationConservesInventory(){
        assertEquals(SATISFIED,evaluate(new Snapshot(1,0,List.of("a"),true)));
    }
    @Test void historicalOverAllocationViolatesCapacity(){
        assertEquals(VIOLATED,evaluate(new Snapshot(1,0,List.of("a","b"),true)));
    }
    @Test void missingOrRepeatedObservationIsInconclusive(){
        assertEquals(UNKNOWN,evaluate(new Snapshot(1,null,List.of("a"),false)));
        assertEquals(UNKNOWN,evaluate(new Snapshot(1,0,List.of("a","a"),true)));
    }
}
