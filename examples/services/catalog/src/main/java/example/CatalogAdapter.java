package example;

import io.aether.sdk.ServiceAdapter;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public final class CatalogAdapter implements ServiceAdapter {
    public Contract contract() {
        return new Contract("catalog",1,"read-title-in-nfc","example.CatalogApplication",Set.of("http","jdbc"));
    }
    private static String points(String s) {
        return s.codePoints().mapToObj(cp -> "U+%04X".formatted(cp)).collect(Collectors.joining(" "));
    }
    public Session prepare(Environment env) {
        return new Session() {
            String expected, written, id;
            boolean checked;
            public List<String> enabled() {
                if (checked) return List.of();
                return id==null ? List.of("ascii","decomposed","composed") : List.of("read");
            }
            public Observation apply(String action) throws Exception {
                if (!action.equals("read")) {
                    written=switch(action) {
                        case "ascii" -> "Cafe";
                        case "composed" -> "é";
                        case "decomposed" -> "e\u0301";
                        default -> throw new IllegalArgumentException("Unknown title fixture");
                    };
                    expected=action.equals("ascii") ? "Cafe" : "é";
                    var response=env.request("POST","/titles","{\"title\":\""+written+"\"}");
                    if (response.statusCode()!=201) throw new IllegalStateException("Create acknowledgement missing");
                    id=env.jsonObject(response.body()).get("id");
                    java.util.UUID.fromString(id);
                    return new Observation("created",id,"title-entry",points(written),points(written),Outcome.PENDING);
                }
                checked=true;
                var response=env.request("GET","/titles/"+id,"");
                boolean good=response.statusCode()==200;
                String actual=good ? env.jsonObject(response.body()).get("title") : null;
                good=good && actual!=null;
                try(var db=env.observeDatabase();var stmt=db.prepareStatement("select title from catalog_title where id=?")) {
                    stmt.setString(1,id);
                    try(var row=stmt.executeQuery()) {
                        good=good && row.next() && written.equals(row.getString(1)) && !row.next();
                    }
                }
                return new Observation("read-back",id,"title-entry",points(expected),actual==null ? "(missing)" : points(actual),
                        !good ? Outcome.UNKNOWN : expected.equals(actual) ? Outcome.SATISFIED : Outcome.VIOLATED);
            }
        };
    }
}
