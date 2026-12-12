package io.aether;

import java.sql.Connection;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.aether.ObservedRule.Outcome.*;

/** Independent reconciliation of previously materialized historical rows. */
class LedgerSnapshotIntegrationTest {
    @Test void validHistoricalPostingsPass() throws Exception { historicalSnapshot(1); }
    @Test void duplicateHistoricalPostingsFail() throws Exception { historicalSnapshot(2); }

    private void historicalSnapshot(int pairs) throws Exception {
        try (var db = new Db()) {
            try (Connection writer = Db.open(db.url, db.schema);
                 var ddl = writer.createStatement()) {
                writer.setAutoCommit(false);
                ddl.execute("create table historical_postings(id integer primary key, request_key varchar(32), account varchar(32), cents bigint)");
                try (var insert = writer.prepareStatement("insert into historical_postings values(?,?,?,?)")) {
                    for (int i = 0; i < pairs * 2; i++) {
                        insert.setInt(1, i + 1);
                        insert.setString(2, "K");
                        insert.setString(3, (i % 2 == 0) ? "sender" : "recipient");
                        insert.setLong(4, (i % 2 == 0) ? -10000L : 10000L);
                        insert.addBatch();
                    }
                    insert.executeBatch();
                }
                writer.commit();
            }
            var rows = new ArrayList<LedgerCheck.Entry>();
            try (Connection reader = Db.open(db.url, db.schema);
                 var query = reader.createStatement();
                 var rs = query.executeQuery("select id,request_key,account,cents from historical_postings order by id")) {
                while (rs.next())
                    rows.add(new LedgerCheck.Entry(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)));
            }
            var snapshot = new LedgerCheck.Snapshot("K", "sender", "recipient", 10000, true, true, rows);
            var result = LedgerCheck.evaluate(snapshot);
            assertEquals(pairs, result.debits());
            assertEquals(pairs, result.credits());
            assertEquals(pairs == 1 ? SATISFIED : VIOLATED, result.outcome());
        }
    }
}
