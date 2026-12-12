package io.aether;

import java.nio.file.*;
import java.util.*;
import com.fasterxml.jackson.databind.SerializationFeature;

final class ServiceCase {
    static final List<String> FILES=List.of("recipe.json","result.json","evidence.json","events.jsonl");
    record Recipe(int schemaVersion,String adapter,int adapterVersion,String rule,List<String> actions,
                  String signature,String adapterSha256,String baselineSha256,String durableSha256) {}
    record Manifest(int schemaVersion,String caseId,long seed,String engineVersion,String javaVersion,String database,String adapter,int adapterVersion,String rule,String applicationSha256,Map<String,String> files) {}
    static Recipe recipe(ServiceProject p,ServiceRun.Result r) throws Exception {
        return new Recipe(2,p.settings.id(),p.settings.version(),p.settings.rule(),r.actions(),r.signature(),
                Bundle.digest(p.adapterJar),Bundle.digest(p.baseline),Bundle.digest(p.durable));
    }
    static void write(Path dest,Recipe recipe,ServiceRun.Result result,long seed,String mode) throws Exception {
        Path stage=stage(dest);
        try {
            Bundle.JSON.writeValue(stage.resolve("recipe.json").toFile(),recipe);
            Bundle.JSON.writeValue(stage.resolve("result.json").toFile(),result);
            Bundle.JSON.writeValue(stage.resolve("evidence.json").toFile(),result.events());
            var compact=Bundle.JSON.writer().without(SerializationFeature.INDENT_OUTPUT);
            try(var out=Files.newBufferedWriter(stage.resolve("events.jsonl"))){
                for(var ev:result.events()){
                    out.write(compact.writeValueAsString(Map.of("runId",result.runId(),"event",ev)));out.newLine();
                }
            }
            var hashes=new TreeMap<String,String>();for(var name:FILES)hashes.put(name,Bundle.digest(stage.resolve(name)));
            Bundle.JSON.writeValue(stage.resolve("manifest.json").toFile(),new Manifest(2,result.runId(),seed,"0.3.0",System.getProperty("java.version"),
                    System.getenv("AETHER_PG_URL")==null?"SQLite":"PostgreSQL",recipe.adapter(),recipe.adapterVersion(),recipe.rule(),
                    "baseline".equals(mode)?recipe.baselineSha256():recipe.durableSha256(),hashes));
            Files.move(stage,dest.toAbsolutePath());
        } finally {remove(stage);}
    }
    static Recipe read(Path dir,ServiceProject project) throws Exception {
        Path manifest=dir.resolve("manifest.json");
        if(!Files.isRegularFile(manifest,LinkOption.NOFOLLOW_LINKS))throw new IllegalArgumentException("Missing manifest.json");
        var m=Bundle.JSON.readValue(manifest.toFile(),Manifest.class);
        if(m.schemaVersion()!=2 || m.caseId()==null || !project.settings.rule().equals(m.rule()) || !project.settings.id().equals(m.adapter())
                || project.settings.version()!=m.adapterVersion() || m.files()==null || !m.files().keySet().equals(Set.copyOf(FILES)))
            throw new IllegalArgumentException("Invalid manifest");
        for(var n:FILES){
            Path file=dir.resolve(n);
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||!Bundle.digest(file).equals(m.files().get(n)))
                throw new IllegalArgumentException("Digest mismatch: "+n);
        }
        var r=Bundle.JSON.readValue(dir.resolve("recipe.json").toFile(),Recipe.class);
        if(r.schemaVersion()!=2 || !project.settings.id().equals(r.adapter()) || r.adapterVersion()!=project.settings.version()
                || !project.settings.rule().equals(r.rule()) || r.actions()==null || r.actions().size()>128 || r.actions().isEmpty()
                || r.signature()==null || !Bundle.digest(project.adapterJar).equals(r.adapterSha256())
                || !Bundle.digest(project.baseline).equals(r.baselineSha256()) || !Bundle.digest(project.durable).equals(r.durableSha256()))
            throw new IllegalArgumentException("Service identity, version or binary digest differs");
        var observed=Bundle.JSON.readTree(dir.resolve("result.json").toFile());
        if(!m.caseId().equals(observed.path("runId").asText()) || !m.rule().equals(observed.path("rule").asText()))
            throw new IllegalArgumentException("Result identity differs from manifest");
        return r;
    }
    static Path stage(Path dest)throws Exception {
        dest=dest.toAbsolutePath();Files.createDirectories(dest.getParent());
        if(Files.exists(dest,LinkOption.NOFOLLOW_LINKS))throw new FileAlreadyExistsException(dest.toString());
        return Files.createTempDirectory(dest.getParent(),".aether-service-");
    }
    static void remove(Path path)throws Exception {
        if(Files.exists(path))try(var tree=Files.walk(path)){for(var p:tree.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}
    }
}
