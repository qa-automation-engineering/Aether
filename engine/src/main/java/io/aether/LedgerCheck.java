package io.aether;

import java.math.BigInteger;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Evaluates an independently read ledger snapshot in minor currency units. */
public final class LedgerCheck {
    private LedgerCheck() {}
    public record Entry(String id, String requestKey, String account, long cents) {}
    public record Snapshot(String requestKey, String source, String destination, long requestedCents,
                           boolean accepted, boolean complete, List<Entry> entries) {}
    public record Result(ObservedRule.Outcome outcome, String reason, int debits, int credits) {}

    public static Result evaluate(Snapshot snapshot) {
        if (snapshot == null || !snapshot.complete() || snapshot.entries() == null)
            return unknown("Incomplete ledger observation");
        if (blank(snapshot.requestKey()) || blank(snapshot.source()) || blank(snapshot.destination())
                || snapshot.source().equals(snapshot.destination()) || snapshot.requestedCents() <= 0)
            return unknown("Invalid request contract");

        Set<String> ids = new HashSet<>();
        int debits = 0;
        int credits = 0;
        boolean invalidEffect = false;
        BigInteger debitTotal = BigInteger.ZERO;
        BigInteger creditTotal = BigInteger.ZERO;
        for (Entry entry : snapshot.entries()) {
            if (entry == null || blank(entry.id()) || blank(entry.account()) || blank(entry.requestKey())
                    || !ids.add(entry.id())) return unknown("Invalid or duplicated observation identity");
            if (!snapshot.requestKey().equals(entry.requestKey())) continue;
            BigInteger amount = BigInteger.valueOf(entry.cents());
            if (snapshot.source().equals(entry.account()) && amount.signum() < 0) {
                debits++;
                debitTotal = debitTotal.subtract(amount);
            } else if (snapshot.destination().equals(entry.account()) && amount.signum() > 0) {
                credits++;
                creditTotal = creditTotal.add(amount);
            } else invalidEffect = true;
        }
        var expected = BigInteger.valueOf(snapshot.requestedCents());
        if (invalidEffect || debits > 1 || credits > 1 || !debitTotal.equals(creditTotal)
                || (debits == 1 && !debitTotal.equals(expected)) || (snapshot.accepted() && debits != 1))
            return new Result(ObservedRule.Outcome.VIOLATED, "Posted effects disagree with the transfer contract", debits, credits);
        return new Result(ObservedRule.Outcome.SATISFIED, "Complete consistent snapshot", debits, credits);
    }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private static Result unknown(String reason) { return new Result(ObservedRule.Outcome.UNKNOWN, reason, 0, 0); }
}
