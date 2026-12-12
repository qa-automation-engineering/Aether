package io.aether.sdk;

import java.net.http.HttpResponse;
import java.sql.Connection;
import java.util.List;
import java.util.Set;
import java.util.Map;

/** Regression contracts for an application-owned test fixture. All calls belong to one run. */
public interface ServiceAdapter {
    record Contract(String id, int version, String rule, String mainClass, Set<String> capabilities) {}
    record Observation(String phase, String object, String logicalObject, String expected, String actual, Outcome outcome) {
        public Observation(String phase,String object,String expected,String actual,Outcome outcome) {
            this(phase,object,object,expected,actual,outcome);
        }
    }
    enum Outcome { PENDING, SATISFIED, VIOLATED, UNKNOWN }

    interface Environment {
        String runId();
        long remainingMillis();
        HttpResponse<String> request(String method, String path, String body) throws Exception;
        Map<String,String> jsonObject(String body) throws Exception;
        Connection observeDatabase() throws Exception;
        long processId();
        void replaceProcess() throws Exception;
    }

    interface Session extends AutoCloseable {
        List<String> enabled() throws Exception;
        Observation apply(String action) throws Exception;
        @Override default void close() throws Exception {}
    }

    Contract contract();
    Session prepare(Environment env) throws Exception;
}
