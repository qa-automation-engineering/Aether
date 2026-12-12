package io.aether;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class FixtureOwnershipTest {
    @TempDir Path root;
    private String id() { return "ae_"+UUID.randomUUID().toString().replace("-",""); }

    @Test void activeOwnerIsProtectedAndReceiptContainsNoConnectionString() throws Exception {
        String id=id(), database="jdbc:postgresql://127.0.0.1:5432/test";
        var owner=FixtureOwnership.create(root,id,database);
        try {
            assertEquals("ACTIVE",FixtureOwnership.inventory(root).getFirst().status());
            assertThrows(IllegalArgumentException.class,() -> FixtureOwnership.recover(root,id,database));
            assertFalse(Files.readString(root.resolve(id).resolve("receipt.json")).contains(database));
        } finally { owner.forget(); }
        assertTrue(FixtureOwnership.inventory(root).isEmpty());
    }

    @Test void wrongDatabaseOrInvalidIdCannotEnterRecovery() throws Exception {
        String id=id();
        try(var owner=FixtureOwnership.create(root,id,"database-a")) { assertEquals(id,owner.receipt.schema()); }
        assertEquals("RELEASED",FixtureOwnership.inventory(root).getFirst().status());
        assertThrows(IllegalArgumentException.class,() -> FixtureOwnership.recover(root,id,"database-b"));
        assertThrows(IllegalArgumentException.class,() -> FixtureOwnership.recover(root,"../unrelated","database-a"));
    }

    @Test void rejectsSecretsInTheConnectionStringBeforeStartingAFixture() {
        String marker="SYNTHETIC_SECRET";
        var error=assertThrows(IllegalArgumentException.class,
                () -> Db.validateUrl("jdbc:postgresql://127.0.0.1:5432/test?password="+marker));
        assertFalse(error.getMessage().contains(marker));
    }

    public static class CrashWorker {
        public static void main(String[] args) throws Exception {
            var database=new Db();
            Files.writeString(Path.of(args[0]),database.schema);
            Runtime.getRuntime().halt(0);
        }
    }

    @Test void sqliteRecoveryProtectsOtherOwnersAndCanBeRetried() throws Exception {
        var builder=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),
                "-cp",System.getProperty("surefire.test.class.path"),CrashWorker.class.getName(),root.resolve("crashed").toString());
        builder.environment().remove("AETHER_PG_URL");
        builder.environment().put("AETHER_STATE_DIR",root.toString());
        var child=builder.start();assertTrue(child.waitFor(20,TimeUnit.SECONDS));assertEquals(0,child.exitValue());
        String id=Files.readString(root.resolve("crashed"));
        Path file=root.resolve(id).resolve("receipt.json");
        String original=Files.readString(file);
        var receipt=Bundle.JSON.readValue(original,FixtureOwnership.Receipt.class);
        Bundle.JSON.writeValue(file.toFile(),new FixtureOwnership.Receipt(id,"wrong",receipt.databaseDigest()));
        assertThrows(IllegalStateException.class,()->FixtureOwnership.recover(root,id,null));
        assertTrue(Files.isRegularFile(root.resolve(id).resolve("fixture.sqlite")));
        Files.writeString(file,original);
        var neighbor=Files.writeString(root.resolve("unrelated.sqlite"),"owned elsewhere");
        FixtureOwnership.recover(root,id,null);FixtureOwnership.recover(root,id,null);
        assertEquals("owned elsewhere",Files.readString(neighbor));
        assertFalse(Files.exists(root.resolve(id)));
    }

    @Test void isolatedPostgresSchemaRecoveredAfterControllerTermination() throws Exception {
        String url=System.getenv("AETHER_PG_URL");
        assumeTrue(url!=null,"Requires a PostgreSQL fixture");
        var builder=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),
                "-cp",System.getProperty("surefire.test.class.path"),CrashWorker.class.getName(),root.resolve("id").toString());
        builder.environment().put("AETHER_STATE_DIR",root.toString());
        var worker=builder.inheritIO().start();
        try { assertTrue(worker.waitFor(30,TimeUnit.SECONDS)); assertEquals(0,worker.exitValue()); }
        finally { if(worker.isAlive()) worker.destroyForcibly(); }
        String schema=Files.readString(root.resolve("id"));
        try(var other=new Db()) {
            var receiptFile=root.resolve(schema).resolve("receipt.json");
            String actual=Files.readString(receiptFile);
            var receipt=Bundle.JSON.readValue(actual,FixtureOwnership.Receipt.class);
            Bundle.JSON.writeValue(receiptFile.toFile(),new FixtureOwnership.Receipt(schema,"incorrect",receipt.databaseDigest()));
            assertThrows(IllegalStateException.class,() -> FixtureOwnership.recover(root,schema,url));
            Files.writeString(receiptFile,actual);
            FixtureOwnership.recover(root,schema,url);
            assertTrue(FixtureOwnership.inventory(root).isEmpty());
            assertEquals("Draft",other.observed());
            try(var c=Db.connect(url);var q=c.prepareStatement("select count(*) from pg_namespace where nspname=?")){
                q.setString(1,schema);
                try(var rows=q.executeQuery()){rows.next();assertEquals(0,rows.getInt(1));}
            }
        }
    }
}
