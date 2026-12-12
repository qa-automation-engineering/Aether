package io.aether;

import com.fasterxml.jackson.databind.*;
import java.nio.file.*;
import java.io.*;
import java.security.*;
import java.util.*;
import static io.aether.Scenario.*;

final class Bundle {
    static final ObjectMapper JSON=new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    record Manifest(int schemaVersion,String caseId,String rule,Map<String,String> files) {}
    static final List<String> NAMES=List.of("recipe.json","events.jsonl","result.json","evidence.json","fixture.json");
    static String digest(Path path) throws IOException, NoSuchAlgorithmException {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (var source = Files.newInputStream(path); var input = new DigestInputStream(source, hash)) {
            input.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(hash.digest());
    }
    static void save(Path dest,Recipe recipe,Run run)throws Exception {
        dest=dest.toAbsolutePath();Files.createDirectories(dest.getParent());
        if(Files.exists(dest))throw new FileAlreadyExistsException(dest.toString());
        Path stage=Files.createTempDirectory(dest.getParent(),".partial-");
        JSON.writeValue(stage.resolve("recipe.json").toFile(),recipe);
        JSON.writeValue(stage.resolve("result.json").toFile(),run);
        JSON.writeValue(stage.resolve("evidence.json").toFile(),run.evidence());
        JSON.writeValue(stage.resolve("fixture.json").toFile(),Map.of("ruleVersion",1,"initialTitle","Draft","java",System.getProperty("java.version"),"engine","0.2.0","database",System.getenv("AETHER_PG_URL")==null?"sqlite":"postgresql"));
        var compact=JSON.writer().without(SerializationFeature.INDENT_OUTPUT);
        List<History.Event> history=new ArrayList<>();
        try(var out=Files.newBufferedWriter(stage.resolve("events.jsonl"))){
            int seq=0;
            for(var event:run.evidence()){
                String id="e"+(++seq);
                var identity=new History.Event(id,"publish-document","fixture",1,seq==1?List.of():List.of("e"+(seq-1)));
                history.add(identity);
                out.write(compact.writeValueAsString(Map.of("ordinal",seq,"run",run.runId(),"identity",identity,"event",event)));
                out.newLine();
            }
        }
        new History(history);
        Map<String,String>sums=new TreeMap<>();for(var n:NAMES)sums.put(n,digest(stage.resolve(n)));
        JSON.writeValue(stage.resolve("manifest.json").toFile(),new Manifest(1,run.runId(),recipe.rule(),sums));
        load(stage);Files.move(stage,dest,StandardCopyOption.ATOMIC_MOVE);
    }
    static Recipe load(Path dir)throws Exception {
        Path mp=dir.resolve("manifest.json");if(Files.isSymbolicLink(mp))throw new IllegalArgumentException("Manifest link");
        var m=JSON.readValue(mp.toFile(),Manifest.class);
        if(m == null || m.schemaVersion()!=1 || m.files()==null || m.caseId()==null || m.rule()==null || !new HashSet<>(NAMES).equals(m.files().keySet()))throw new IllegalArgumentException("Invalid manifest file set or version");
        for(var n:NAMES){Path p=dir.resolve(n);if(Files.isSymbolicLink(p)||!digest(p).equals(m.files().get(n)))throw new IllegalArgumentException("Digest mismatch: "+n);}
        var r=JSON.readValue(dir.resolve("recipe.json").toFile(),Recipe.class);
        if(!r.rule().equals(m.rule()))throw new IllegalArgumentException("Rule mismatch");return r;
    }
}
