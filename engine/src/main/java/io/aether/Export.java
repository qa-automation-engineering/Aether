package io.aether;
import java.io.*;
import java.nio.file.*;

final class Export {
    static void write(Path dir,Path out)throws Exception{
        var recipe=Bundle.load(dir);
        Path jar=Path.of(Cli.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if(!Files.isRegularFile(jar))throw new IllegalArgumentException("Run export from packaged CLI jar");
        if(Files.exists(out))throw new FileAlreadyExistsException(out.toString());
        Path stage=Files.createTempDirectory(out.toAbsolutePath().getParent(),".export-");
        Path lib=Files.createDirectories(stage.resolve("lib"));
        Files.copy(jar,lib.resolve("aether.jar"));
        var source=Files.createDirectories(stage.resolve("src/test/java"));
        var res=Files.createDirectories(stage.resolve("src/test/resources"));
        Bundle.JSON.writeValue(res.resolve("recipe.json").toFile(),recipe);
        for(String name:new String[]{"pom.xml","DocumentRegressionTest.java","mvnw","mvnw.cmd","maven-wrapper.properties","README.md"}){
            try(var in=Export.class.getResourceAsStream("/export/"+name)){
                if(in==null)throw new IOException("Missing export template "+name);
                Path p=switch(name){
                    case "DocumentRegressionTest.java" -> source.resolve(name);
                    case "maven-wrapper.properties" -> Files.createDirectories(stage.resolve(".mvn/wrapper")).resolve(name);
                    default ->stage.resolve(name);
                };Files.copy(in,p);if(name.equals("mvnw"))p.toFile().setExecutable(true,false);
            }
        }
        Files.move(stage,out.toAbsolutePath(),StandardCopyOption.ATOMIC_MOVE);
    }
}
