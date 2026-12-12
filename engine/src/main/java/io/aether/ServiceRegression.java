package io.aether;

import java.nio.file.*;
import java.util.concurrent.TimeUnit;

/** Entry point for independently exported JUnit tests. */
public final class ServiceRegression {
    private ServiceRegression(){}
    public record Observation(String runId,String rule,String expected,String actual,boolean satisfied) {}
    public static Observation replay(Path config,Path source,String mode,Path evidence)throws Exception{
        try(var project=new ServiceProject(config)){
            var recipe=ServiceCase.read(source,project);
            Files.createDirectories(evidence);
            Path work=Files.createTempDirectory(evidence,".replay-");
            ServiceRun.Result result;
            try {
                Path out=work.resolve("result");
                String[] command={"replay","--config",config.toAbsolutePath().toString(),"--case",source.toAbsolutePath().toString(),
                        "--mode",mode,"--budget","90s","--out",out.toString()};
                int code=io.aether.model.ModelProcess.runService(command,120);
                if(code!=0 && code!=10)throw new IllegalStateException("Service replay returned "+code);
                result=Bundle.JSON.readValue(out.resolve("result.json").toFile(),ServiceRun.Result.class);
                Bundle.JSON.writeValue(evidence.resolve(result.runId()+".json").toFile(),result);
            } finally {ServiceCase.remove(work);}
            if(result.code()!=0 && result.code()!=10)throw new IllegalStateException("Replay "+result.execution()+": "+result.detail());
            if(result.code()==10 && !recipe.signature().equals(result.signature()))throw new IllegalStateException("Different violation");
            var observation=result.events().getLast().observed();
            return new Observation(result.runId(),result.rule(),observation.expected(),observation.actual(),result.code()==0);
        }
    }
}
