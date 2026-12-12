package io.aether;

import net.jqwik.api.Arbitraries;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** A real jqwik generator and the two shipping strategies use the same application adapter. */
public class ServiceComparison {
    private static String[] experimentArgs;
    public static class GeneratorExperiment {
        @net.jqwik.api.Example void sampledSequences() throws Exception {measure(experimentArgs);}
    }
    public static void main(String[] args)throws Exception {
        if(!args[3].equals("jqwik")){measure(args);return;}
        experimentArgs=args;
        var request=org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request()
            .selectors(org.junit.platform.engine.discovery.DiscoverySelectors.selectClass(GeneratorExperiment.class))
            .filters(org.junit.platform.launcher.EngineFilter.includeEngines("jqwik")).build();
        var listener=new org.junit.platform.launcher.listeners.SummaryGeneratingListener();
        org.junit.platform.launcher.core.LauncherFactory.create().execute(request,listener);
        var result=listener.getSummary();
        if(result.getTestsSucceededCount()!=1 || !result.getFailures().isEmpty()){
            result.printFailuresTo(new java.io.PrintWriter(System.err,true));
            throw new IllegalStateException("jqwik engine control failed");
        }
    }
    static void measure(String[] args)throws Exception {
        Path config=Path.of(args[0]), dir=Path.of(args[1]);Files.createDirectories(dir);
        int seed=Integer.parseInt(args[2]);String strategy=args[3];
        long start=System.nanoTime(),deadline=start+TimeUnit.MINUTES.toNanos(10);
        int steps=0,attempts=0,length=0,exit=0;
        long first=0;
        if(strategy.equals("jqwik")){
            var choices=Arbitraries.integers().between(0,5).list().ofSize(12).generator(12);
            var random=new Random(seed);
            try(var project=new ServiceProject(config)){
                while(attempts<12 && System.nanoTime()<deadline){
                    var values=choices.next(random).value();
                    var r=ServiceRun.run(project,"baseline",deadline,12,(enabled,h)->enabled.isEmpty()?null:
                            enabled.get(values.get(h.size())%enabled.size()));
                    attempts++;steps+=r.events().size();
                    Bundle.JSON.writeValue(dir.resolve("trial-"+attempts+".json").toFile(),r);
                    if(r.code()==30 || r.code()==130)throw new IllegalStateException(r.detail());
                    if(r.code()==10){
                        var again=ServiceRun.replay(project,"baseline",deadline,r.actions());
                        Bundle.JSON.writeValue(dir.resolve("confirmation.json").toFile(),again);
                        if(again.code()!=10 || !r.signature().equals(again.signature()))throw new IllegalStateException("Unstable control");
                        first=System.nanoTime()-start;length=r.actions().size();exit=10;break;
                    }
                }
            }
        } else {
            Path out=dir.resolve("search");
            exit=ServiceCommands.execute("explore",config,Map.of("--seed",""+seed,"--strategy",strategy,
                    "--max","12","--budget","10m","--out",out.toString()));
            if(exit!=0 && exit!=10 && exit!=40)throw new IllegalStateException("Unexpected search exit "+exit);
            attempts=Bundle.JSON.readTree(out.resolve("search.json").toFile()).get("executed").asInt();
            for(int i=1;i<=attempts;i++)steps+=Bundle.JSON.readTree(out.resolve("trial-"+i+".json").toFile()).get("events").size();
            if(exit==10){first=System.nanoTime()-start;length=Bundle.JSON.readTree(out.resolve("finding/recipe.json").toFile()).get("actions").size();}
        }
        var row=new LinkedHashMap<String,Object>();
        row.put("fixture",config.getParent().getFileName().toString());row.put("seed",seed);row.put("strategy",strategy);
        row.put("exit",exit);row.put("trials",attempts);row.put("transitions",steps);row.put("length",length);
        row.put("secondsToConfirmation",exit==10?first/1e9:null);row.put("wallSeconds",(System.nanoTime()-start)/1e9);
        Bundle.JSON.writeValue(dir.resolve("metrics.json").toFile(),row);
    }
}
