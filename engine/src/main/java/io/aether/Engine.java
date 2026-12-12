package io.aether;

import java.util.*;
import java.io.IOException;
import static io.aether.Scenario.*;

public final class Engine {
    @FunctionalInterface public interface Factory { Scenario open() throws Exception; }
    public static Factory documents(boolean durable){return () -> new Fixture(durable);}
    public static Run replay(Recipe recipe, Factory factory) {
        return evaluate(recipe.steps(),factory,Engine::publicationOutcome);
    }
    public static Run evaluate(List<Step> steps,Factory factory, ObservedRule rule) {
        return evaluate(steps, factory, rule, observation -> {}, () -> false);
    }
    @FunctionalInterface
    interface Recorder { void append(Observation observation) throws IOException; }

    static Run replay(Recipe recipe, Factory factory, Recorder recorder) {
        return replay(recipe,factory,recorder,() -> false);
    }

    static Run replay(Recipe recipe, Factory factory, Recorder recorder,java.util.function.BooleanSupplier stopping) {
        return evaluate(recipe.steps(), factory, Engine::publicationOutcome, recorder,stopping);
    }

    private static Run evaluate(List<Step> steps, Factory factory, ObservedRule rule, Recorder recorder,java.util.function.BooleanSupplier stopping) {
        String id=UUID.randomUUID().toString();
        List<Observation> evidence=new ArrayList<>();
        try (var fixture=factory.open()){
            for(var step:List.copyOf(steps)){
                if(stopping.getAsBoolean()) throw new InterruptedException("Search cancelled");
                var observation=fixture.apply(step);
                if(observation.step()!=step)throw new IllegalStateException("Observation belongs to a different step");
                recorder.append(observation);
                evidence.add(observation);
            }
            if(stopping.getAsBoolean()) throw new InterruptedException("Search cancelled");
            var verdict=rule.evaluate(List.copyOf(evidence));
            return new Run(id,verdict==ObservedRule.Outcome.UNKNOWN?"INVALID_REPLAY":"COMPLETED",
                verdict.name(),evidence,verdict==ObservedRule.Outcome.UNKNOWN?"Required observations absent":"");
        } catch(Exception e){
            boolean interrupted=e instanceof InterruptedException || e instanceof java.nio.channels.ClosedByInterruptException
                    || Thread.currentThread().isInterrupted();
            if(interrupted)Thread.currentThread().interrupt();
            return new Run(id,interrupted?"INTERRUPTED":"ENV_ERROR","UNKNOWN",evidence,e.getClass().getSimpleName()+": "+e.getMessage());
        }
    }
    private static ObservedRule.Outcome publicationOutcome(List<Observation> evidence){
        boolean published=false,restarted=false,checked=false;
        for(var obs:evidence){
            switch(obs.step()){
                case PUBLISH -> {published=obs.phase().equals("acknowledged");restarted=false;}
                case RESTART -> restarted=published && obs.phase().equals("process-replaced") && !obs.expected().equals(obs.actual());
                case READ -> {
                    if(published && restarted && obs.phase().equals("read-back")){
                        checked=true;
                        if(!obs.expected().equals(obs.actual()))return ObservedRule.Outcome.VIOLATED;
                    }
                }
                default -> {}
            }
        }
        return checked?ObservedRule.Outcome.SATISFIED:ObservedRule.Outcome.UNKNOWN;
    }
    /** Enumerate operation permutations with a seeded tie break. No expected defect outcome is passed to the strategy. */
    public static List<Recipe> plans(long seed,boolean guided){
        List<List<Step>> sequences=new ArrayList<>(); permutations(new ArrayList<>(),new ArrayList<>(List.of(Step.values())),sequences);
        Collections.shuffle(sequences,new Random(seed));
        if(guided) sequences.sort(Comparator.comparingInt(Engine::observationPriority));
        return sequences.stream().map(Engine::recipe).toList();
    }
    private static int observationPriority(List<Step> seq){
        // Prefer histories where the observer can see all state changes.
        return -seq.indexOf(Step.READ);
    }
    private static void permutations(List<Step> prefix,List<Step> left,List<List<Step>> out){
        if(left.isEmpty()){out.add(List.copyOf(prefix));return;}
        for(var s:List.copyOf(left)){
            prefix.add(s);left.remove(s);permutations(prefix,left,out);prefix.removeLast();left.add(s);
        }
    }
    static Recipe recipe(List<Step> steps){return new Recipe(1,"published-title-survives-restart",steps);}
    public static Recipe minimize(Recipe original, Factory fixture){
        if(!replay(original,fixture).violation())throw new IllegalArgumentException("Input violation was not reproduced");
        List<Step> steps=new ArrayList<>(original.steps());
        for(int i=0;i<steps.size();){
            List<Step> candidate=new ArrayList<>(steps);candidate.remove(i);
            // Losing the only witness of a required event cannot preserve the same rule.
            if(candidate.containsAll(List.of(Step.PUBLISH,Step.RESTART,Step.READ)) &&
                    replay(recipe(candidate),fixture).violation())steps=candidate;
            else i++;
        }
        return recipe(steps);
    }
}
