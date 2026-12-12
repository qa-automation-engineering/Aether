package io.aether;

import io.aether.sdk.ServiceAdapter;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Owns both the application and adapter session. Reset allocates a fresh database and process. */
final class ServiceSession implements AutoCloseable {
    private final ServiceProject project;
    private final String mode,runId;
    private final long deadline;
    private Fixture fixture;
    private ServiceAdapter.Session session;
    ServiceSession(ServiceProject project,String mode,long deadline,String runId) throws Exception {
        this.project=project;this.mode=mode;this.deadline=deadline;this.runId=runId;
        reset();
    }
    ServiceAdapter.Session session() {
        return Objects.requireNonNull(session,"Session has been closed");
    }
    void reset() throws Exception {
        close();
        if(System.nanoTime()>=deadline)throw new java.util.concurrent.TimeoutException("Reset deadline");
        var adapter=project.newAdapter();
        fixture=new Fixture(false,adapter.contract().mainClass(),project.revision(mode),deadline);
        try { session=Objects.requireNonNull(adapter.prepare(environment())); }
        catch(Exception e){close();throw e;}
    }
    ServiceAdapter.Environment environment() {
        final Fixture owned=Objects.requireNonNull(fixture,"Closed session");
        return new ServiceAdapter.Environment(){
                public String runId(){return runId;}
                public long remainingMillis(){return Math.max(0,TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime()));}
                public java.net.http.HttpResponse<String> request(String m,String p,String b)throws Exception{return owned.serviceRequest(m,p,b);}
                public Map<String,String> jsonObject(String body)throws Exception{
                    var node=Bundle.JSON.readTree(body);
                    if(!node.isObject())throw new IllegalArgumentException("HTTP response must be an object");
                    Map<String,String> fields=new HashMap<>();
                    for(var field:node.properties())if(field.getValue().isTextual())fields.put(field.getKey(),field.getValue().textValue());
                    return Map.copyOf(fields);
                }
                public java.sql.Connection observeDatabase()throws Exception{return owned.observationConnection();}
                public long processId(){return owned.processId();}
                public void replaceProcess()throws Exception{owned.restartOwnedProcess();}
            };

    }
    public void close() throws Exception {
        try { if(session!=null) session.close(); }
        finally {session=null;if(fixture!=null){var current=fixture;fixture=null;current.close();}}
    }
}
