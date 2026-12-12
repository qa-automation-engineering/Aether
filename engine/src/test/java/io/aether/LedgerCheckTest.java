package io.aether;

import org.junit.jupiter.api.Test;
import java.util.List;
import static io.aether.LedgerCheck.*;
import static io.aether.ObservedRule.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

class LedgerCheckTest {
    private Snapshot observed(boolean complete, Entry... entries) {
        return new Snapshot("K", "from", "to", 10000, true, complete, List.of(entries));
    }
    private final Entry debit = new Entry("1", "K", "from", -10000);
    private final Entry credit = new Entry("2", "K", "to", 10000);

    @Test void oneBalancedTransferIsValid() {
        assertEquals(SATISFIED, evaluate(observed(true, debit, credit)).outcome());
    }
    @Test void twoBalancedOperationsForOneKeyStillViolateTheContract() {
        var result = evaluate(observed(true, debit, credit, new Entry("3","K","from",-10000),new Entry("4","K","to",10000)));
        assertEquals(VIOLATED, result.outcome());
        assertEquals(2, result.debits());
    }
    @Test void repeatedObservationOfOneRowIsNotEvidenceOfTwoEffects() {
        assertEquals(UNKNOWN, evaluate(observed(true, debit, debit, credit)).outcome());
    }
    @Test void incompleteObservationIsIndeterminate() {
        assertEquals(UNKNOWN, evaluate(observed(false, debit)).outcome());
    }
    @Test void postedAmountIsCheckedIndependentlyOfBalance() {
        assertEquals(VIOLATED,evaluate(observed(true,new Entry("1","K","from",-300),new Entry("2","K","to",300))).outcome());
    }
}
