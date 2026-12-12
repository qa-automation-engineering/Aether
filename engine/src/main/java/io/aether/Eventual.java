package io.aether;

import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** A bounded contract: observation errors and interrupted waits never establish a violation. */
public final class Eventual {
    private Eventual() {}
    public enum Verdict { SATISFIED, VIOLATED, UNKNOWN }
    @FunctionalInterface public interface Pause { void await() throws InterruptedException; }
    public static Verdict check(Duration bound, LongSupplier clock, BooleanSupplier healthy, BooleanSupplier effect, Pause pause){
        if(bound.isNegative() || bound.isZero())throw new IllegalArgumentException("Positive bound required");
        long start=clock.getAsLong();
        try{
            while(true){
                if(!healthy.getAsBoolean())return Verdict.UNKNOWN;
                if(effect.getAsBoolean())return Verdict.SATISFIED;
                if(clock.getAsLong()-start>=bound.toNanos())return healthy.getAsBoolean()?Verdict.VIOLATED:Verdict.UNKNOWN;
                pause.await();
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();return Verdict.UNKNOWN;}
        catch(RuntimeException e){return Verdict.UNKNOWN;}
    }
}
