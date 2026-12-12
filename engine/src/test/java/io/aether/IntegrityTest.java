package io.aether;

import org.junit.jupiter.api.Test;
import java.net.http.*;
import java.net.URI;
import java.time.Duration;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class IntegrityTest {
    private static String post(HttpClient client, URI endpoint)throws Exception{
        var r=client.send(HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(8))
            .POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,r.statusCode());return r.body();
    }
    private static int scalar(Connection c,String query)throws Exception{
        try(var s=c.createStatement();var r=s.executeQuery(query)){assertTrue(r.next());return r.getInt(1);}
    }
    @Test void acceptedTransferSurvivesRestartAndRepeatedSubmission()throws Exception{
        try(var fixture=new Fixture(true);var http=HttpClient.newHttpClient()){
            assertEquals("ACCEPTED",post(http,fixture.ownedEndpoint("/transfers")));
            fixture.restartOwnedProcess();
            assertEquals("ACCEPTED",post(http,fixture.ownedEndpoint("/transfers")));
            try(var c=fixture.observationConnection()){
                assertEquals(1,scalar(c,"select count(*) from transfers"));
                assertEquals(90000,scalar(c,"select cents from accounts where id=1"));
                assertEquals(10000,scalar(c,"select cents from accounts where id=2"));
            }
        }
    }
    @Test void twoCustomersCompeteForOneItem()throws Exception{
        try(var fixture=new Fixture(true);var http=HttpClient.newHttpClient();var exec=Executors.newVirtualThreadPerTaskExecutor()){
            var barrier=new CyclicBarrier(2);
            List<Future<String>> futures=new ArrayList<>();
            for(var client:List.of("red","blue"))futures.add(exec.submit(()->{
                barrier.await(5,TimeUnit.SECONDS);
                return post(http,fixture.ownedEndpoint("/reservations/"+client));
            }));
            List<String> replies=new ArrayList<>();for(var f:futures)replies.add(f.get(15,TimeUnit.SECONDS));
            assertEquals(List.of("RESERVED","SOLD_OUT"),replies.stream().sorted().toList());
            try(var c=fixture.observationConnection()){
                assertEquals(1,scalar(c,"select count(*) from reservations"));
                assertEquals(0,scalar(c,"select units from stock where id=1"));
            }
        }
    }
}
