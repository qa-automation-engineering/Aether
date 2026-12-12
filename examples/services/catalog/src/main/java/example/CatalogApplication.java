package example;

import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Configuration
@EnableAutoConfiguration
@RestController
public class CatalogApplication {
    private static String schema;
    private Connection open() throws SQLException {
        var properties=new Properties();
        properties.setProperty("user",System.getenv().getOrDefault("AETHER_PG_USER","aether"));
        properties.setProperty("password",System.getenv().getOrDefault("AETHER_PG_PASSWORD",""));
        properties.setProperty("currentSchema",schema);
        var url=System.getenv("AETHER_CHILD_JDBC");
        return url.startsWith("jdbc:sqlite:") ? DriverManager.getConnection(url) : DriverManager.getConnection(url,properties);
    }
    public static void main(String[] args) throws Exception {
        var owner=ProcessHandle.of(Long.parseLong(System.getenv("AETHER_OWNER_PID"))).orElseThrow();
        if (!owner.info().startInstant().orElseThrow().toString().equals(System.getenv("AETHER_OWNER_START")))
            throw new IllegalStateException("Owner identity differs");
        owner.onExit().thenRun(() -> System.exit(0));
        schema=args[0];
        try(var c=new CatalogApplication().open();var s=c.createStatement()) {
            s.execute("create table if not exists catalog_title (id varchar(36) primary key,title varchar(200) not null)");
        }
        var app=new SpringApplication(CatalogApplication.class);
        app.setDefaultProperties(Map.of("server.address","127.0.0.1","server.port","0","spring.main.banner-mode","off","logging.level.root","ERROR"));
        var ctx=(ServletWebServerApplicationContext)app.run();
        Path marker=Path.of(args[2]),stage=marker.resolveSibling("catalog-port.tmp");
        Files.writeString(stage,Integer.toString(ctx.getWebServer().getPort()));
        Files.move(stage,marker,StandardCopyOption.ATOMIC_MOVE);
    }
    public record Title(String title) {}
    @PostMapping("/titles")
    public ResponseEntity<Map<String,String>> create(@RequestBody Title body) throws Exception {
        String id=UUID.randomUUID().toString();
        try(var c=open();var s=c.prepareStatement("insert into catalog_title values(?,?)")) {
            s.setString(1,id);s.setString(2,Objects.requireNonNull(body.title()));s.executeUpdate();
        }
        return ResponseEntity.status(201).body(Map.of("id",id));
    }
    @GetMapping("/titles/{id}")
    public ResponseEntity<Title> get(@PathVariable("id") String id) throws Exception {
        try(var c=open();var s=c.prepareStatement("select title from catalog_title where id=?")) {
            s.setString(1,id);
            try(var row=s.executeQuery()){
                if(!row.next())return ResponseEntity.notFound().build();
                return ResponseEntity.ok(new Title(Revision.render(row.getString(1))));
            }
        }
    }
}
