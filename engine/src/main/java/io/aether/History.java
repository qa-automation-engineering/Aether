package io.aether;

import java.util.*;

/** Immutable partial order over recorded observations. Validates identities before replay. */
public final class History {
    public record Event(String id,String operation,String actor,int attempt,List<String> after){
        public Event {
            if(id==null||id.isBlank()||operation==null||operation.isBlank()||actor==null||actor.isBlank()||attempt<1)
                throw new IllegalArgumentException("Missing event identity");
            after=List.copyOf(after);
        }
    }
    private final Map<String,Event> events=new LinkedHashMap<>();
    public History(List<Event> input){
        for(var e:input)if(events.putIfAbsent(e.id(),e)!=null)throw new IllegalArgumentException("Duplicate event "+e.id());
        for(var e:input)for(var dep:e.after())if(!events.containsKey(dep))throw new IllegalArgumentException("Missing parent "+dep);
        order(0);
    }
    public List<Event> order(long seed){
        var selected=new HashSet<String>();
        var result=new ArrayList<Event>();var random=new Random(seed);
        while(selected.size()<events.size()){
            var ready=events.values().stream().filter(e->!selected.contains(e.id()) && selected.containsAll(e.after())).toList();
            if(ready.isEmpty())throw new IllegalArgumentException("Cycle in history");
            var chosen=ready.get(random.nextInt(ready.size()));
            result.add(chosen);selected.add(chosen.id());
        }
        return List.copyOf(result);
    }
}
