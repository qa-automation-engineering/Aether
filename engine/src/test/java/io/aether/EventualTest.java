package io.aether;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;
class EventualTest {
    @Test void healthyLateAndBrokenObserversAreDistinct(){
        var clock=new AtomicLong();
        assertEquals(Eventual.Verdict.SATISFIED,Eventual.check(Duration.ofNanos(10),clock::get,()->true,()->clock.get()==3,clock::incrementAndGet));
        assertEquals(Eventual.Verdict.VIOLATED,Eventual.check(Duration.ofNanos(10),clock::get,()->true,()->false,clock::incrementAndGet));
        assertEquals(Eventual.Verdict.UNKNOWN,Eventual.check(Duration.ofNanos(10),clock::get,()->false,()->true,clock::incrementAndGet));
    }
}
