package io.aether;

import java.nio.file.*;
import java.sql.*;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.web.bind.annotation.*;

/** Owned synthetic fixture. Baseline deliberately keeps a published title in process memory. */
@Configuration
@EnableAutoConfiguration
@RestController
public class DocumentServer {
    private volatile String cached;
    private static String jdbc,namespace;
    private static boolean durable;
    public static void main(String[] args) throws Exception {
        var controller=ProcessHandle.of(Long.parseLong(System.getenv("AETHER_OWNER_PID"))).orElseThrow();
        if (!controller.info().startInstant().orElseThrow().toString().equals(System.getenv("AETHER_OWNER_START")))
            throw new IllegalStateException("Fixture controller identity changed");
        controller.onExit().thenRun(() -> System.exit(0));
        jdbc=java.util.Objects.requireNonNull(System.getenv("AETHER_CHILD_JDBC"));
        namespace=args[0];durable=Boolean.parseBoolean(args[1]);
        SpringApplication app=new SpringApplication(DocumentServer.class);
        app.setDefaultProperties(Map.of("server.address","127.0.0.1","server.port","0","spring.main.banner-mode","off","logging.level.root","ERROR","spring.jmx.enabled","false"));
        var ctx=(ServletWebServerApplicationContext)app.run();
        Path marker=Path.of(args[2]);
        Path temp=marker.resolveSibling("ready.tmp");
        Files.writeString(temp,Integer.toString(ctx.getWebServer().getPort()));
        Files.move(temp,marker,StandardCopyOption.ATOMIC_MOVE);
    }
    @PostMapping("/transfers")
    public String transfer() throws SQLException {
        try(var c=Db.open(jdbc,namespace)){
            c.setAutoCommit(false);
            try(var s=c.createStatement()){
                if(s.executeUpdate("insert into transfers values ('K',10000) on conflict(request_key) do nothing")==1){
                    if(s.executeUpdate("update accounts set cents=cents-10000 where id=1 and cents>=10000")!=1)
                        throw new SQLException("Insufficient balance");
                    if(s.executeUpdate("update accounts set cents=cents+10000 where id=2")!=1)
                        throw new SQLException("Missing destination");
                }
                c.commit();return "ACCEPTED";
            }
        }
    }
    @PostMapping("/reservations/{client}")
    public String reserve(@PathVariable("client") String client) throws SQLException {
        if(!java.util.Set.of("red","blue").contains(client))throw new IllegalArgumentException("Fixture client");
        try(var c=Db.open(jdbc,namespace)){
            c.setAutoCommit(false);
            try(var s=c.createStatement();var insert=c.prepareStatement("insert into reservations values (?)")){
                if(s.executeUpdate("update stock set units=units-1 where id=1 and units>0")!=1){
                    c.rollback();return "SOLD_OUT";
                }
                insert.setString(1,client);insert.executeUpdate();c.commit();return "RESERVED";
            }
        }
    }
    @PutMapping("/document/title")
    public String publish() throws Exception {
        if(durable)try(var c=Db.open(jdbc,namespace);var s=c.prepareStatement("update document set title=? where id=1")){
            s.setString(1,"Published");if(s.executeUpdate()!=1)throw new SQLException("Missing fixture");
        }
        cached="Published";return cached;
    }
    @GetMapping("/document/title")
    public String read() throws Exception {
        String v=cached;if(v!=null)return v;
        try(var c=Db.open(jdbc,namespace);var s=c.createStatement();var r=s.executeQuery("select title from document where id=1")){
            if(!r.next())throw new SQLException("Missing fixture");return r.getString(1);
        }
    }
}
