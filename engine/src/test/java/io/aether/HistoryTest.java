package io.aether;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class HistoryTest {
    History.Event event(String id,String...parents){return new History.Event(id,"document","client",1,List.of(parents));}
    @Test void invalidParentAndCycleFail(){
        assertThrows(IllegalArgumentException.class,()->new History(List.of(event("read","ack"))));
        assertThrows(IllegalArgumentException.class,()->new History(List.of(event("one","two"),event("two","one"))));
    }
    @Test void requiredParentsAreScheduledFirst(){
        var h=new History(List.of(event("publish"),event("restart","publish"),event("read","restart"),event("noise")));
        for(int seed=0;seed<30;seed++){
            var ids=h.order(seed).stream().map(History.Event::id).toList();
            assertTrue(ids.indexOf("publish")<ids.indexOf("restart"));
            assertTrue(ids.indexOf("restart")<ids.indexOf("read"));
        }
    }
}
