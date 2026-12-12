package io.aether;

import java.nio.file.*;
import java.util.List;

final class ServiceExport {
    static void write(ServiceProject project,Path source,Path out)throws Exception{
        var recipe=ServiceCase.read(source,project);
        if(recipe.signature().isEmpty())throw new IllegalArgumentException("Confirmed service case required");
        var runtime=Path.of(Cli.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if(!Files.isRegularFile(runtime))throw new IllegalArgumentException("Export requires packaged JAR");
        Path stage=ServiceCase.stage(out);
        try {
            Path lib=Files.createDirectories(stage.resolve("lib")), fixture=Files.createDirectories(stage.resolve("fixture")),
                    cases=Files.createDirectories(stage.resolve("case")), tests=Files.createDirectories(stage.resolve("src/test/java"));
            Files.copy(runtime,lib.resolve("aether.jar"));
            Files.copy(project.adapterJar,fixture.resolve("adapter.jar"));
            Files.copy(project.baseline,fixture.resolve("baseline.jar"));Files.copy(project.durable,fixture.resolve("durable.jar"));
            Bundle.JSON.writeValue(fixture.resolve("service.json").toFile(),new ServiceProject.Settings(2,"service","adapter.jar",
                    "baseline.jar","durable.jar",project.settings.id(),project.settings.version(),project.settings.rule()));
            for(var n:ServiceCase.FILES)Files.copy(source.resolve(n),cases.resolve(n));
            Files.copy(source.resolve("manifest.json"),cases.resolve("manifest.json"));
            for(var name:List.of("pom.xml","mvnw","mvnw.cmd","maven-wrapper.properties","ServiceRegressionTest.java")){
                Path dest=switch(name){
                    case "maven-wrapper.properties" -> Files.createDirectories(stage.resolve(".mvn/wrapper")).resolve(name);
                    case "ServiceRegressionTest.java" -> tests.resolve(name);
                    default -> stage.resolve(name);
                };
                try(var in=ServiceExport.class.getResourceAsStream("/export/"+name)){Files.copy(in,dest);}
                if(name.equals("mvnw"))dest.toFile().setExecutable(true,false);
                if(name.endsWith(".java"))Files.writeString(dest,Files.readString(dest)
                        .replace("PINNED_MANIFEST",Bundle.digest(cases.resolve("manifest.json")))
                        .replace("PINNED_RUNTIME",Bundle.digest(lib.resolve("aether.jar"))));
            }
            Files.writeString(stage.resolve("README.md"),"# "+project.settings.rule()+"\n\nJava 21. Run ./mvnw verify -Daether.mode=durable. "
                    +"Run again with -Daether.mode=baseline to see the original assertion fail. "
                    +"Each execution writes the observed HTTP result to target/runs. Windows uses mvnw.cmd.\n");
            var sums=new StringBuilder();
            try(var tree=Files.walk(stage)){
                for(var f:tree.filter(Files::isRegularFile).sorted().toList())
                    sums.append(Bundle.digest(f)).append("  ").append(stage.relativize(f).toString().replace('\\','/')).append('\n');
            }
            Files.writeString(stage.resolve("SHA256SUMS"),sums);
            Files.move(stage,out.toAbsolutePath());
        } finally {ServiceCase.remove(stage);}
    }
}
