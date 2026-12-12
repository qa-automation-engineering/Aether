package io.aether;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.*;

/** One-shot owned relay accepts exactly one synthetic title publication. */
class HttpBoundaryTest {
    record Delivery(boolean forwarded,int upstreamStatus){}
    static Delivery droppedResponse(Fixture fixture,boolean forward)throws Exception{
        try(var relay=new ServerSocket(0,1,InetAddress.getLoopbackAddress());var workers=Executors.newVirtualThreadPerTaskExecutor();
            var http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()){
            relay.setSoTimeout(5000);
            var delivered=workers.submit(()->{
                try(var peer=relay.accept()){
                    peer.setSoTimeout(5000);
                    var input=new BufferedReader(new InputStreamReader(peer.getInputStream(),StandardCharsets.US_ASCII));
                    if(!"PUT /document/title HTTP/1.1".equals(input.readLine()))throw new IOException("Unexpected relay request");
                    String header;while((header=input.readLine())!=null&&!header.isEmpty()){}
                    if(!forward)return new Delivery(false,0);
                    var reply=http.send(HttpRequest.newBuilder(fixture.ownedEndpoint("/document/title")).timeout(Duration.ofSeconds(5)).PUT(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
                    assertEquals("Published",reply.body());
                    return new Delivery(true,reply.statusCode());
                }
            });
            try(var client=new Socket(relay.getInetAddress(),relay.getLocalPort())){
                client.setSoTimeout(8000);
                client.getOutputStream().write("PUT /document/title HTTP/1.1\r\nHost: localhost\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                client.getOutputStream().flush();assertEquals(-1,client.getInputStream().read());
            }
            return delivered.get(10,TimeUnit.SECONDS);
        }
    }
    @Test void lossBeforeForwardAndLossAfterCommitAreObservable()throws Exception{
        try(var fixture=new Fixture(true)){
            assertEquals(new Delivery(false,0),droppedResponse(fixture,false));
            assertEquals("Draft",fixture.apply(Scenario.Step.READ).actual());
            assertEquals(new Delivery(true,200),droppedResponse(fixture,true));
            fixture.restartOwnedProcess();
            assertEquals("Published",fixture.apply(Scenario.Step.READ).actual());
        }
    }
}
