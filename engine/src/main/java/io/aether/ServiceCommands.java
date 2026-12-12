package io.aether;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Shared command path for the shipped document and catalog contracts. */
final class ServiceCommands {
    static int execute(String command,Path config,Map<String,String> opts)throws Exception {
        try(var p=new ServiceProject(config)){
            String mode=opts.getOrDefault("--mode","baseline");
            p.revision(mode);
            long seconds=budget(opts.getOrDefault("--budget","10m"));
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds);
            if(command.equals("doctor")){
                try(var db=new Db()) {System.out.println("Database OK; adapter="+p.settings.id()+" version="+p.settings.version());}
                return 0;
            }
            if(command.equals("contract")){ServiceContractCheck.verify(p,mode,path(opts,"--out"));return 0;}
            if(command.equals("explore"))return explore(p,mode,opts,deadline);
            Path source=path(opts,"--case");
            var recipe=ServiceCase.read(source,p);
            return switch(command){
                case "export-junit" -> {ServiceExport.write(p,source,path(opts,"--out"));yield 0;}
                case "replay" -> {
                    var result=ServiceRun.replay(p,mode,deadline,recipe.actions());
                    System.out.println(Bundle.JSON.writeValueAsString(result));
                    if(opts.containsKey("--out"))ServiceCase.write(path(opts,"--out"),recipe,result,0,mode);
                    yield result.code()==10 && !recipe.signature().equals(result.signature()) ? 40 : result.code();
                }
                case "minimize" -> minimize(p,mode,deadline,recipe,path(opts,"--out"),
                        Integer.parseInt(opts.getOrDefault("--order-budget","64")));
                default -> throw new IllegalArgumentException("Unsupported service command");
            };
        }
    }
    static Path path(Map<String,String> opts,String key){
        if(!opts.containsKey(key))throw new IllegalArgumentException("Missing "+key);
        return Path.of(opts.get(key));
    }
    static long budget(String input){
        if(!input.matches("[1-9][0-9]{0,3}[sm]"))throw new IllegalArgumentException("Invalid budget");
        return Long.parseLong(input.substring(0,input.length()-1))*(input.endsWith("m")?60:1);
    }
    private static int explore(ServiceProject p,String mode,Map<String,String> opts,long deadline)throws Exception{
        String strategy=opts.getOrDefault("--strategy","guided");
        if(!Set.of("random","guided").contains(strategy))throw new IllegalArgumentException("Unknown strategy");
        int max=Integer.parseInt(opts.getOrDefault("--max","12"));
        if(max<1 || max>10000)throw new IllegalArgumentException("max must be 1..10000");
        long seed=Long.parseLong(opts.getOrDefault("--seed","17"));
        var random=new Random(seed);var seen=new HashMap<String,Integer>();
        Path dest=path(opts,"--out");Files.createDirectories(dest.toAbsolutePath().getParent());Files.createDirectory(dest);
        int checked=0,unknown=0,trials=0,status=0;
        long started=System.nanoTime(),lastStart=started,workEnd=started;
        boolean expired=false;
        while(trials<max && System.nanoTime()<deadline){
            lastStart=System.nanoTime();
            ServiceRun.Result result;
            var compact=Bundle.JSON.writer().without(com.fasterxml.jackson.databind.SerializationFeature.INDENT_OUTPUT);
            try(var log=java.nio.channels.FileChannel.open(dest.resolve("trial-"+(trials+1)+".progress.jsonl"),
                    StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){
                result=ServiceRun.run(p,mode,deadline,12,(enabled,history)->{
                if(enabled.isEmpty())return null;
                var choices=new ArrayList<>(enabled);Collections.shuffle(choices,random);
                if(strategy.equals("guided"))choices.sort(Comparator.comparingInt(a->seen.getOrDefault(a,0)));
                String chosen=choices.getFirst();seen.merge(chosen,1,Integer::sum);return chosen;
                },event->{
                    var bytes=java.nio.ByteBuffer.wrap((compact.writeValueAsString(event)+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    while(bytes.hasRemaining())log.write(bytes);
                    log.force(true);
                });
            }
            workEnd=System.nanoTime();
            trials++;
            Bundle.JSON.writeValue(dest.resolve("trial-"+trials+".json").toFile(),result);
            if(result.code()==30 && workEnd>=deadline){expired=true;unknown++;break;}
            if(result.code()==0)checked++;
            else if(result.code()==40)unknown++;
            else if(result.code()==10){
                var confirmation=ServiceRun.replay(p,mode,deadline,result.actions());
                Bundle.JSON.writeValue(dest.resolve("confirmation.json").toFile(),confirmation);
                if(confirmation.code()==10 && confirmation.signature().equals(result.signature())){
                    ServiceCase.write(dest.resolve("finding"),ServiceCase.recipe(p,result),result,seed,mode);status=10;checked++;
                } else {status=confirmation.code()==30 || confirmation.code()==130 ? confirmation.code() : 40;unknown++;}
                break;
            } else {status=result.code();break;}
        }
        if(status==0 && checked==0)status=40;
        var reason=expired?"deadline":status==10?"finding":status!=0?"inconclusive-or-failure":trials==max?"trial-limit":"deadline";
        Bundle.JSON.writeValue(dest.resolve("search.json").toFile(),Map.of("seed",seed,"strategy",strategy,"executed",trials,
                "checked",checked,"inconclusive",unknown,"stop",reason,"exit",status,"lastStartMillis",(lastStart-started)/1000000,
                "elapsedMillis",(System.nanoTime()-started)/1000000,"budgetMillis",(deadline-started)/1000000));
        return status;
    }
    private static int minimize(ServiceProject p,String mode,long deadline,ServiceCase.Recipe recipe,Path out,int orderBudget)throws Exception {
        if(orderBudget<0 || orderBudget>100000)throw new IllegalArgumentException("order-budget must be 0..100000");
        var confirmed=ServiceRun.replay(p,mode,deadline,recipe.actions());
        if(confirmed.code()!=10 || !confirmed.signature().equals(recipe.signature()))return confirmed.code()==30?30:40;
        List<String> actions=new ArrayList<>(recipe.actions());
        var attempts=new ArrayList<Map<String,Object>>();
        boolean partial=false;
        outer: for(int size=Math.max(1,actions.size()/2);size>=1;size/=2){
            int i=0;
            while(i+size<=actions.size()){
                if(System.nanoTime()>=deadline){partial=true;break outer;}
                var candidate=new ArrayList<>(actions);
                candidate.subList(i,i+size).clear();
                if(candidate.isEmpty()){i++;continue;}
                var result=ServiceRun.replay(p,mode,deadline,candidate);
                boolean keep=result.code()==10 && recipe.signature().equals(result.signature());
                attempts.add(Map.of("candidate",candidate,"accepted",keep,"execution",result.execution(),"verdict",result.verdict()));
                if(result.code()==30 || result.code()==130){if(System.nanoTime()<deadline)return result.code();partial=true;break outer;}
                if(keep){actions=candidate;confirmed=result;}else i++;
            }
        }
        var proof=new LinkedHashMap<String,Object>();
        proof.put("attempts",attempts);
        if(!partial && orderBudget>0 && actions.size()<=10) {
            var witness=confirmed;
            var schedules=new ArrayList<ServiceRun.Result>();
            try {
                var order=io.aether.model.OrderAnalysis.analyze(actions,orderBudget,plan->{
                    if(System.nanoTime()>=deadline)throw new java.util.concurrent.CancellationException();
                    if(plan.equals(witness.actions()))return true;
                    var trial=ServiceRun.replay(p,mode,deadline,plan);
                    schedules.add(trial);
                    if(trial.code()==30 || trial.code()==130)throw new java.util.concurrent.CancellationException();
                    return trial.code()==10 && trial.signature().equals(recipe.signature());
                });
                partial=!order.complete(); proof.put("order",order);
            } catch(java.util.concurrent.CancellationException limit){partial=true;}
            proof.put("schedules",schedules);
        } else if(orderBudget>0){partial=true;}
        proof.put("status",partial?"PARTIAL_MINIMIZATION":orderBudget==0?"ACTIONS_MINIMIZED":"MINIMIZED");
        ServiceCase.write(out,ServiceCase.recipe(p,confirmed),confirmed,0,mode);
        Bundle.JSON.writeValue(out.resolve("minimization.json").toFile(),proof);
        return 0;
    }
}
