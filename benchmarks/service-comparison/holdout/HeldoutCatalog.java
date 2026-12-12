package holdout;

import io.aether.sdk.ServiceAdapter;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Separate adapter built after the engine and the primary seed plan were frozen. */
public final class HeldoutCatalog implements ServiceAdapter {
    public Contract contract() {
        return new Contract("catalog-holdout",1,"holdout-canonical-title","example.CatalogApplication",Set.of("http","jdbc"));
    }
    private static String points(String text) {
        return text.codePoints().mapToObj(i->"U+%04X".formatted(i)).collect(Collectors.joining(" "));
    }
    public Session prepare(Environment env) {
        return new Session(){
            String id,input,expected;
            public List<String> enabled(){return id==null?List.of("hangul","greek"):List.of("read");}
            public Observation apply(String action)throws Exception {
                if (action.equals("read")){
                    var got=env.request("GET","/titles/"+id,"");
                    String text=env.jsonObject(got.body()).get("title");
                    try(var c=env.observeDatabase();var q=c.prepareStatement("select title from catalog_title where id=?")){
                        q.setString(1,id);
                        try(var r=q.executeQuery()){
                            if(got.statusCode()!=200 || text==null || !r.next() || !input.equals(r.getString(1)))
                                return new Observation("read-back",id,"entry",points(expected),"",Outcome.UNKNOWN);
                        }
                    }
                    return new Observation("read-back",id,"entry",points(expected),points(text),text.equals(expected)?Outcome.SATISFIED:Outcome.VIOLATED);
                }
                if(action.equals("hangul")){input="\u1100\u1161";expected="\uac00";}
                else if(action.equals("greek")){input="\u03c9\u0301";expected="\u03ce";}
                else throw new IllegalArgumentException("Unknown fixture input");
                var post=env.request("POST","/titles","{\"title\":\""+input+"\"}");
                if(post.statusCode()!=201)throw new IllegalStateException("Create failed");
                id=env.jsonObject(post.body()).get("id");
                java.util.UUID.fromString(id);
                return new Observation("created",id,"entry",points(input),points(input),Outcome.PENDING);
            }
        };
    }
}
