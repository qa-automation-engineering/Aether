package io.aether.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.security.MessageDigest;
import java.security.DigestInputStream;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.util.*;
import static io.aether.model.ValueModel.Verdict.*;

public final class ModelTool {
    private static final ObjectMapper JSON = new ObjectMapper();
    private ModelTool() {}

    public static int execute(String[] args) throws Exception {
        if(args.length<2) throw new IllegalArgumentException("model find | replay | shrink | order | export");
        Map<String,String> options=new HashMap<>();
        Set<String> allowed=switch(args[1]){
            case "find" -> Set.of("--plugin","--out","--steps","--depth","--frontier","--seed","--strategy");
            case "replay" -> Set.of("--plugin","--recipe");
            case "shrink","order" -> Set.of("--plugin","--recipe","--out","--steps");
            case "export" -> Set.of("--plugin","--recipe","--out");
            default -> throw new IllegalArgumentException("Unknown model command");
        };
        for(int i=2;i<args.length;i+=2){
            if(i+1==args.length || !allowed.contains(args[i]) || options.put(args[i],args[i+1])!=null)
                throw new IllegalArgumentException("Invalid model command arguments");
        }
        Path plugin=path(options,"--plugin").toRealPath();
        if(!Files.isRegularFile(plugin))throw new IllegalArgumentException("Plugin must be a local JAR");
        try(var loader=new URLClassLoader(new java.net.URL[]{plugin.toUri().toURL()},ValueModel.class.getClassLoader())){
            List<ServiceLoader.Provider<ValueModel>> providers=ServiceLoader.load(ValueModel.class,loader).stream().toList();
            if(providers.size()!=1)throw new IllegalArgumentException("Expected one ValueModel provider");
            var provider = providers.getFirst();
            return dispatch(provider.get(),provider::get,args[1],options,plugin);
        } catch (java.util.ServiceConfigurationError error) {
            throw new IllegalArgumentException("Cannot load the configured local provider", error);
        }
    }

    private static ValueModel.Check freshObservation(java.util.function.Supplier<ValueModel<?>> provider,
                                                     ModelRecipe recipe,ValueModel.Check original) {
        return ModelReplay.reconcile(recipe,original,ModelReplay.verified(provider.get(),recipe));
    }

    private static <S> int dispatch(ValueModel<S> model,java.util.function.Supplier<ValueModel<?>> provider,String command,Map<String,String> o,Path plugin)throws Exception{
        if(command.equals("find")){
            var limits=new ModelSearch.Limits(number(o,"--steps",1000),number(o,"--depth",12),number(o,"--frontier",4096));
            var strategy=ModelSearch.Strategy.valueOf(o.getOrDefault("--strategy","coverage").toUpperCase(Locale.ROOT));
            long seed=Long.parseLong(o.getOrDefault("--seed","17"));
            var initial=ModelSearch.find(model,limits,strategy,seed);
            final ModelSearch.Report report;
            if (initial.stop() == ModelSearch.Stop.FOUND) {
                var check = freshObservation(provider,initial.recipe(),initial.observation());
                report = check.verdict() == FAIL ? initial : new ModelSearch.Report(ModelSearch.Stop.UNSTABLE,
                        initial.executions(),initial.checked(),initial.unknown(),initial.distinctStates(),initial.pending(),
                        initial.truncated(),initial.recipe(),check);
            } else {
                report = initial;
            }
            Path out=path(o,"--out");
            publishDirectory(out,dir->{
                write(dir.resolve("report.json"),report);
                write(dir.resolve("parameters.json"),Map.of("model",model.id(),"version",model.version(),
                        "seed",seed,"limits",limits,"strategy",strategy.name(),"pluginSha256",digest(plugin),
                        "java",System.getProperty("java.version")));
                if (report.observation() != null) write(dir.resolve("evidence.json"),report.observation());
                if (report.recipe() != null) {
                    String name = report.stop() == ModelSearch.Stop.FOUND ? "recipe.json" : "unconfirmed-recipe.json";
                    write(dir.resolve(name),report.recipe());
                }
            });
            System.out.println(JSON.writeValueAsString(report));return report.exitCode();
        }
        var recipe=RecipeInput.read(path(o,"--recipe"));
        var observation=freshObservation(provider,recipe,ModelSearch.replay(model,recipe));
        if(command.equals("replay")){
            System.out.println(JSON.writeValueAsString(observation));
            return switch(observation.verdict()){case FAIL -> 10;case UNKNOWN -> 40;case PASS -> 0;};
        }
        if (observation.verdict() == UNKNOWN) {
            System.out.println(JSON.writeValueAsString(observation));
            return 40;
        }
        if(observation.verdict()!=FAIL)throw new IllegalArgumentException("Recipe must reproduce the named violation");
        if (command.equals("order")) {
            var order = OrderAnalysis.analyze(model,recipe,number(o,"--steps",1000));
            publishDirectory(path(o,"--out"),dir -> {
                write(dir.resolve("order.json"),order);
                write(dir.resolve("recipe.json"),recipe);
            });
            return 0;
        }
        if(command.equals("shrink")){
            var result=ModelSearch.shrink(model,recipe,number(o,"--steps",300));
            if (freshObservation(provider,result.recipe(),ModelSearch.replay(model,result.recipe())).verdict() != FAIL) return 40;
            publishDirectory(path(o,"--out"),dir->{
                write(dir.resolve("reduction.json"),result);
                write(dir.resolve("recipe.json"),result.recipe());
            });return 0;
        }
        publishDirectory(path(o,"--out"),dir->writeJUnit(dir,recipe,plugin,observation));
        return 0;
    }
    private static void writeJUnit(Path dir,ModelRecipe recipe,Path plugin,ValueModel.Check evidence)throws Exception{
        var lib = Files.createDirectories(dir.resolve("lib"));
        writeRuntime(lib.resolve("model-runtime.jar"));
        Files.copy(plugin,lib.resolve("model.jar"));
        var src=Files.createDirectories(dir.resolve("src/test/java"));
        var resources=Files.createDirectories(dir.resolve("src/test/resources"));
        write(resources.resolve("recipe.json"),recipe);
        write(dir.resolve("original-observation.json"),evidence);
        Files.writeString(dir.resolve("pom.xml"),resource("model-pom.xml"));
        Files.writeString(src.resolve("ModelRegressionTest.java"),resource("ModelRegressionTest.java")
                .replace("@RECIPE_SHA256@",digest(resources.resolve("recipe.json"))));
        Files.writeString(dir.resolve("mvnw"),resource("mvnw"));
        dir.resolve("mvnw").toFile().setExecutable(true,false);
        Files.writeString(dir.resolve("mvnw.cmd"),resource("mvnw.cmd"));
        Files.writeString(Files.createDirectories(dir.resolve(".mvn/wrapper")).resolve("maven-wrapper.properties"),resource("maven-wrapper.properties"));
        var guide = new StringBuilder("# Saved model regression\n\n");
        guide.append("Model: ").append(recipe.model()).append(" (contract ").append(recipe.version()).append(")\n\n");
        guide.append("Rule: ").append(recipe.rule()).append("\n\n");
        guide.append("## Replayed actions\n\n");
        for (int i = 0; i < recipe.actions().size(); i++)
            guide.append(i + 1).append(". ").append(JSON.writeValueAsString(recipe.actions().get(i))).append('\n');
        guide.append("\nRun `./mvnw verify` or `mvnw.cmd verify` with JDK 21. ")
             .append("The original failing observation is in original-observation.json. ")
             .append("Each run writes target/model-result.json before asserting the verdict. ")
             .append("To check a fix, replace lib/model.jar with the compatible corrected provider and run verify again. ")
             .append("SHA256SUMS identifies the original, unmodified export.\n");
        Files.writeString(dir.resolve("README.md"),guide);
    }

    private static void writeRuntime(Path destination) throws IOException {
        var types = List.of(ValueModel.class,ValueModel.Verdict.class,ValueModel.Check.class,
                ModelRecipe.class,ModelReplay.class);
        try (var jar = new java.util.jar.JarOutputStream(Files.newOutputStream(destination))) {
            for (var type : types) {
                String name = type.getName().replace('.','/') + ".class";
                var entry = new java.util.jar.JarEntry(name);
                entry.setTime(0);
                jar.putNextEntry(entry);
                try (var input = type.getResourceAsStream("/" + name)) {
                    if (input == null) throw new IOException("Missing replay class " + name);
                    input.transferTo(jar);
                }
                jar.closeEntry();
            }
        }
    }

    private static String digest(Path path) throws Exception {
        var hash = MessageDigest.getInstance("SHA-256");
        try (var stream = new DigestInputStream(Files.newInputStream(path),hash)) {
            stream.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(hash.digest());
    }

    private static void manifest(Path dir) throws Exception {
        var lines = new ArrayList<String>();
        try (var files = Files.walk(dir)) {
            for (var path : files.filter(Files::isRegularFile).sorted().toList()) {
                String relative = dir.relativize(path).toString().replace(File.separatorChar,'/');
                lines.add(digest(path) + "  " + relative);
            }
        }
        Files.write(dir.resolve("SHA256SUMS"),lines);
    }

    private static String resource(String name)throws IOException{
        try(var in=ModelTool.class.getResourceAsStream("/export/"+name)){
            if(in==null)throw new IOException("Missing export resource "+name);
            return new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }
    }
    @FunctionalInterface private interface Writer{void run(Path dir)throws Exception;}
    private static void publishDirectory(Path p,Writer writer)throws Exception{
        Path dest=p.toAbsolutePath();
        Files.createDirectories(dest.getParent());
        if(Files.exists(dest,LinkOption.NOFOLLOW_LINKS))throw new FileAlreadyExistsException(dest.toString());
        Path temp=Files.createTempDirectory(dest.getParent(),".aether-stage-");
        try{writer.run(temp);manifest(temp);Files.move(temp,dest);}
        finally{if(Files.exists(temp))try(var files=Files.walk(temp)){for(var f:files.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(f);}}
    }
    private static Path path(Map<String,String> o,String name){
        if(!o.containsKey(name))throw new IllegalArgumentException("Missing "+name);
        return Path.of(o.get(name));
    }
    private static int number(Map<String,String> o,String k,int d){return Integer.parseInt(o.getOrDefault(k,Integer.toString(d)));}
    private static void write(Path p,Object obj)throws IOException{JSON.writerWithDefaultPrettyPrinter().writeValue(p.toFile(),obj);}
}
