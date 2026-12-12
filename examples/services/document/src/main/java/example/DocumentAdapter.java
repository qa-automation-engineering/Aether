package example;

import io.aether.sdk.ServiceAdapter;
import java.util.List;
import java.util.Set;

public final class DocumentAdapter implements ServiceAdapter {
    public Contract contract() {
        return new Contract("document", 1, "published-title-survives-restart",
                "example.DocumentApplication", Set.of("http", "jdbc", "replace"));
    }
    public Session prepare(Environment env) {
        return new Session() {
            boolean published, replaced, read;
            public List<String> enabled() {
                if (read) return List.of();
                if (replaced) return List.of("read");
                return published ? List.of("note", "replace") : List.of("note", "publish");
            }
            public Observation apply(String action) throws Exception {
                return switch (action) {
                    case "note" -> new Observation("note", "1", "", "", Outcome.PENDING);
                    case "publish" -> {
                        var reply = env.request("PUT", "/document/title", "");
                        if (reply.statusCode()!=200 || !reply.body().equals("Published"))
                            throw new IllegalStateException("Publication acknowledgement missing");
                        published=true;
                        yield new Observation("acknowledged", "1", "Published", reply.body(), Outcome.PENDING);
                    }
                    case "replace" -> {
                        long old = env.processId();
                        env.replaceProcess();
                        long current = env.processId();
                        replaced = current != old;
                        yield new Observation("process-replaced", "1", Long.toString(old), Long.toString(current),
                                replaced ? Outcome.PENDING : Outcome.UNKNOWN);
                    }
                    case "read" -> {
                        read=true;
                        var reply=env.request("GET","/document/title","");
                        try(var db=env.observeDatabase();var stmt=db.createStatement();
                            var row=stmt.executeQuery("select title from document where id=1")) {
                            var observed=reply.body();
                            var valid=published && replaced && reply.statusCode()==200 && row.next() && observed.equals(row.getString(1));
                            yield new Observation("read-back","1","Published",observed,
                                    !valid ? Outcome.UNKNOWN : "Published".equals(observed) ? Outcome.SATISFIED : Outcome.VIOLATED);
                        }
                    }
                    default -> throw new IllegalArgumentException("Unknown action");
                };
            }
        };
    }
}
