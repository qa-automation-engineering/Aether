package io.aether;

import java.nio.file.*;
import java.util.*;
import static io.aether.Scenario.*;

public class Cli {
    public static void main(String[] args){int code;try{code=execute(args);}catch(IllegalArgumentException|java.io.IOException e){System.err.println(e.getMessage());code=20;}catch(Exception e){System.err.println(e);code=30;} System.exit(code);}
    static int execute(String[] args)throws Exception {
        if(args.length==0)throw new IllegalArgumentException("doctor | explore | replay | minimize | export-junit");
        Map<String,String> opts=new HashMap<>();for(int i=1;i<args.length;i+=2){
            if(i+1>=args.length||!Set.of("--out","--case","--seed","--mode","--max","--strategy","--budget","--config","--journal","--snapshot").contains(args[i])||opts.put(args[i],args[i+1])!=null)throw new IllegalArgumentException("Invalid arguments");
        }
        if(opts.containsKey("--config")){
            var config=Bundle.JSON.readTree(Path.of(opts.get("--config")).toFile());
            if(!config.isObject() || config.path("schemaVersion").asInt()!=1 ||
                    !"document".equals(config.path("fixture").asText()))throw new IllegalArgumentException("Invalid fixture configuration");
            if(config.has("mode"))opts.putIfAbsent("--mode",config.get("mode").asText());
        }
        String mode=opts.getOrDefault("--mode","baseline");
        if(!Set.of("baseline","durable").contains(mode))throw new IllegalArgumentException("Invalid mode");
        var f=Engine.documents(mode.equals("durable"));
        return switch(args[0]){
            case "doctor" -> {try(var db=new Db()){System.out.println("Database OK: "+(db.file==null?"PostgreSQL":"SQLite")+" initial="+db.observed());}yield 0;}
            case "explore" -> {
                int max=Integer.parseInt(opts.getOrDefault("--max","24"));if(max<1||max>24)throw new IllegalArgumentException("max must be 1..24");
                String duration=opts.getOrDefault("--budget","10m");
                if(!duration.matches("[1-9][0-9]{0,4}[sm]"))throw new IllegalArgumentException("budget example: 10m or 30s");
                long seconds=Long.parseLong(duration.substring(0,duration.length()-1))*(duration.endsWith("m")?60:1);
                long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(seconds);
                Path dest=Path.of(required(opts,"--out"));Files.createDirectory(dest);
                long seed=Long.parseLong(opts.getOrDefault("--seed","17"));String strategy=opts.getOrDefault("--strategy","guided");if(!Set.of("guided","random").contains(strategy))throw new IllegalArgumentException("Invalid strategy");
                int i=0,status=0;for(var plan:Engine.plans(seed,"guided".equals(strategy))){
                    if(i>=max||System.nanoTime()>=deadline)break; i++;
                    Run run;
                    try (var journal = new ProgressLog(dest.resolve("trial-" + i + ".progress.jsonl"))) {
                        run = Engine.replay(plan, f, journal::append);
                    }
                    Bundle.save(dest.resolve("trial-"+i),plan,run);
                    if(run.violation()){Bundle.save(dest.resolve("finding"),plan,run);status=10;break;}
                    if(run.execution().equals("INTERRUPTED")){status=130;break;}
                    if(run.execution().equals("ENV_ERROR")){System.err.println(run.detail());status=30;break;}
                }
                Bundle.JSON.writeValue(dest.resolve("search.json").toFile(),Map.of("seed",seed,"strategy",strategy,"executed",i,"max",max,"budgetSeconds",seconds,"exit",status));
                yield status;
            }
            case "replay" -> {
                var recipe=Bundle.load(Path.of(required(opts,"--case")));var run=Engine.replay(recipe,f);
                System.out.println(Bundle.JSON.writeValueAsString(run));
                if(opts.containsKey("--out"))Bundle.save(Path.of(opts.get("--out")),recipe,run);
                yield switch(run.execution()){case "COMPLETED" -> run.violation()?10:0;case "INTERRUPTED"->130;case "ENV_ERROR"->30;default->40;};
            }
            case "minimize" -> {
                var r=Engine.minimize(Bundle.load(Path.of(required(opts,"--case"))),f);
                var run=Engine.replay(r,f);if(!run.violation())yield 40;
                Bundle.save(Path.of(required(opts,"--out")),r,run);yield 0;
            }
            case "check-ledger" -> {
                var observation = Bundle.JSON.readValue(Path.of(required(opts,"--snapshot")).toFile(), LedgerCheck.Snapshot.class);
                var result = LedgerCheck.evaluate(observation);
                System.out.println(Bundle.JSON.writeValueAsString(result));
                yield switch(result.outcome()){case SATISFIED -> 0; case VIOLATED -> 10; case UNKNOWN -> 40;};
            }
            case "recover" -> {
                var history = ProgressLog.read(Path.of(required(opts,"--journal")));
                System.out.println(Bundle.JSON.writeValueAsString(history));
                yield 0;
            }
            case "export-junit" -> {Export.write(Path.of(required(opts,"--case")),Path.of(required(opts,"--out")));yield 0;}
            default -> throw new IllegalArgumentException("Unknown command");
        };
    }
    private static String required(Map<String,String> opts,String key){return Objects.requireNonNullElseGet(opts.get(key),()->{throw new IllegalArgumentException("Missing "+key);});}
}
