package io.aether;

import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Restarts only the Java child created by this fixture; the database remains alive. */
final class Fixture implements Scenario {
    private final boolean durable;
    private final Db db;
    private final Path runDir;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private Process child;
    private URI uri;
    private String expected="Draft";
    private boolean restartedSincePublish;
    Fixture(boolean durable) throws Exception {
        this.durable=durable;
        runDir=Files.createTempDirectory("aether-child-");
        try { db=new Db(); } catch(Exception failure) { Files.deleteIfExists(runDir); throw failure; }
        try{start();}catch(Exception e){close();throw e;}
    }
    private void start() throws Exception {
        Path marker=runDir.resolve("port"); Files.deleteIfExists(marker);
        String cp=System.getProperty("surefire.test.class.path",System.getProperty("java.class.path"));
        var builder=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),
            "-Xmx192m","-XX:ActiveProcessorCount=2","-cp",cp,DocumentServer.class.getName(),db.schema,Boolean.toString(durable),marker.toString())
            .redirectErrorStream(true).redirectOutput(runDir.resolve("server.log").toFile());
        builder.environment().put("AETHER_CHILD_JDBC",db.url);
        var controller=ProcessHandle.current();
        builder.environment().put("AETHER_OWNER_PID",Long.toString(controller.pid()));
        builder.environment().put("AETHER_OWNER_START",controller.info().startInstant().orElseThrow().toString());
        child=builder.start();
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(40);
        while(!Files.exists(marker)){
            if(!child.isAlive())throw new IllegalStateException("Fixture startup failed; child exit "+child.exitValue());
            if(System.nanoTime()>end)throw new IllegalStateException("Fixture readiness timed out");
            Thread.sleep(25);
        }
        uri=URI.create("http://127.0.0.1:"+Files.readString(marker)+"/document/title");

    }
    private void stop() throws Exception {
        if(child!=null && child.isAlive()){
            child.destroyForcibly();
            if(!child.waitFor(6,TimeUnit.SECONDS))throw new IllegalStateException("Child did not stop");
        }
    }
    private String call(String method) throws Exception {
        var req=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).method(method,HttpRequest.BodyPublishers.noBody()).build();
        var r=http.send(req,HttpResponse.BodyHandlers.ofString());
        if(r.statusCode()!=200)throw new IllegalStateException("Fixture HTTP "+r.statusCode());
        return r.body();
    }
    URI ownedEndpoint(String path){return uri.resolve(path);}
    java.sql.Connection observationConnection() throws java.sql.SQLException{return Db.open(db.url,db.schema);}
    void restartOwnedProcess() throws Exception {stop();start();}
    public Observation apply(Step step) throws Exception {
        return switch(step){
            case NOTE -> new Observation(step,"independent-note","","");
            case PUBLISH -> {String got=call("PUT");if(!got.equals("Published"))throw new IllegalStateException("Missing publication acknowledgement"); expected=got;restartedSincePublish=false;yield new Observation(step,"acknowledged",expected,got);}
            case RESTART -> {long before=child.pid();stop();start();restartedSincePublish=true;yield new Observation(step,"process-replaced",Long.toString(before),Long.toString(child.pid()));}
            case READ -> {
                String got=call("GET"),stored=db.observed();
                if(restartedSincePublish && !got.equals(stored))throw new IllegalStateException("HTTP and SQL observations diverged");
                yield new Observation(step,"read-back",expected,got);
            }
        };
    }
    public void close() throws Exception {
        try{stop();}finally{try{db.close();}finally{
            http.close();
            try(var files=Files.list(runDir)){for(Path p:files.toList())Files.deleteIfExists(p);}
            Files.deleteIfExists(runDir);
        }}
    }
}
