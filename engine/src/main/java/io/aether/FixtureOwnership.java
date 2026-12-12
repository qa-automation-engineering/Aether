package io.aether;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Local receipts for PostgreSQL namespaces created by this process. An OS lock marks a live owner. */
final class FixtureOwnership implements AutoCloseable {
    record Receipt(String schema, String token, String databaseDigest) {}
    record Item(String schema, String status) {}

    private static final java.util.Set<Path> HELD=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Path directory;
    private final FileChannel channel;
    private final FileLock lock;
    final Receipt receipt;

    private FixtureOwnership(Path directory, FileChannel channel, FileLock lock, Receipt receipt) {
        this.directory = directory;
        this.channel = channel;
        this.lock = lock;
        this.receipt = receipt;
    }

    static Path root() {
        String configured = System.getenv("AETHER_STATE_DIR");
        return configured == null ? Path.of(System.getProperty("user.home"),".aether","fixtures") : Path.of(configured);
    }

    static FixtureOwnership create(Path root, String schema, String database) throws Exception {
        requireSchema(schema);
        Files.createDirectories(root);
        Path dir = Files.createDirectory(root.resolve(schema)).toRealPath();
        var channel = FileChannel.open(dir.resolve("owner.lock"),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
        try {
            var lock = channel.lock();
            var receipt = new Receipt(schema,UUID.randomUUID().toString(),databaseDigest(database));
            Bundle.JSON.writeValue(dir.resolve("receipt.json").toFile(),receipt);
            HELD.add(dir);
            return new FixtureOwnership(dir,channel,lock,receipt);
        } catch (Exception e) {
            channel.close();
            throw e;
        }
    }

    public void close() throws IOException {
        try { lock.release(); } finally { channel.close(); HELD.remove(directory); }
    }

    void forget() throws IOException {
        // Removing the receipt while still locked prevents a second claimant on Windows.
        try { Files.deleteIfExists(directory.resolve("receipt.json")); } finally { close(); }
        Files.deleteIfExists(directory.resolve("owner.lock"));
        Files.deleteIfExists(directory);
    }

    private static String databaseDigest(String database) throws Exception {
        var sha = java.security.MessageDigest.getInstance("SHA-256");
        return java.util.HexFormat.of().formatHex(sha.digest(database.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static void requireSchema(String schema) {
        if (schema == null || !schema.matches("ae_[0-9a-f]{32}")) throw new IllegalArgumentException("Invalid fixture ID");
    }

    private static boolean ordinary(Path path) {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
    }

    static List<Item> inventory(Path root) throws IOException {
        var items = new ArrayList<Item>();
        if (!Files.isDirectory(root)) return List.of();
        try (var dirs = Files.list(root)) {
            for (Path dir : dirs.sorted().toList()) {
                String name = dir.getFileName().toString();
                if (!name.matches("ae_[0-9a-f]{32}") || !Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS)) continue;
                if (HELD.contains(dir.toRealPath())) {
                    items.add(new Item(name,"ACTIVE"));
                    continue;
                }
                Path marker = dir.resolve("owner.lock");
                if (!ordinary(marker) || !ordinary(dir.resolve("receipt.json"))) {
                    items.add(new Item(name,"INCOMPLETE"));
                    continue;
                }
                try (var ch = FileChannel.open(marker,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
                     var handle = ch.tryLock()) {
                    items.add(new Item(name,handle == null ? "ACTIVE" : "RELEASED"));
                } catch (OverlappingFileLockException e) {
                    items.add(new Item(name,"ACTIVE"));
                } catch (java.nio.file.NoSuchFileException e) {
                    // Normal completion raced an inventory scan.
                }
            }
        }
        return List.copyOf(items);
    }

    static void recover(Path root,String schema,String database) throws Exception {
        requireSchema(schema);

        Path dir=root.resolve(schema);
        if(!Files.exists(dir,LinkOption.NOFOLLOW_LINKS))return;
        Path marker=dir.resolve("owner.lock"), file=dir.resolve("receipt.json");
        if (!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS) || !ordinary(marker) || !ordinary(file))
            throw new IllegalArgumentException("Incomplete ownership receipt");
        if (HELD.contains(dir.toRealPath())) throw new IllegalArgumentException("Fixture is active");
        try (var channel=FileChannel.open(marker,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
             var lock=channel.tryLock()) {
            if(lock==null) throw new IllegalArgumentException("Fixture is active");
            var receipt=Bundle.JSON.readValue(file.toFile(),Receipt.class);
            Path sqlite=dir.toAbsolutePath().resolve("fixture.sqlite");
            boolean local=databaseDigest("jdbc:sqlite:"+sqlite).equals(receipt.databaseDigest());
            if(!schema.equals(receipt.schema()) || (!local && (database==null || !databaseDigest(database).equals(receipt.databaseDigest()))))
                throw new IllegalArgumentException("Fixture database or schema differs from receipt");
            if(local){removeSqlite(sqlite,receipt);} else try (Connection c=Db.connect(database)) {
                c.setAutoCommit(false);
                boolean exists;
                try (var query=c.prepareStatement("select exists(select 1 from pg_namespace where nspname=?)")) {
                    query.setString(1,schema);
                    try (var rows=query.executeQuery()) { rows.next(); exists=rows.getBoolean(1); }
                }
                if (exists) dropOwned(c,receipt);
                c.commit();
            }
            removeChildDirectory(dir.resolve("child"));
            Files.delete(file);
        } catch (OverlappingFileLockException e) {
            throw new IllegalArgumentException("Fixture is active");
        }
        Files.deleteIfExists(marker);
        Files.deleteIfExists(dir);
    }

    static void removeChildDirectory(Path dir)throws IOException {
        if(!Files.exists(dir,LinkOption.NOFOLLOW_LINKS))return;
        if(!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid child directory");
        try(var paths=Files.list(dir)){
            for(var entry:paths.toList()){
                if(!java.util.Set.of("port","ready.tmp","catalog-port.tmp").contains(entry.getFileName().toString())
                        || !ordinary(entry))throw new IOException("Unexpected child artifact");
            }
        }
        for(String name:List.of("port","ready.tmp","catalog-port.tmp"))Files.deleteIfExists(dir.resolve(name));
        Files.deleteIfExists(dir);
    }

    static void removeSqlite(Path path,Receipt receipt) throws Exception {
        if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS))return;
        if(!ordinary(path))throw new IllegalArgumentException("SQLite ownership file differs");
        try(var c=java.sql.DriverManager.getConnection("jdbc:sqlite:"+path);var stmt=c.createStatement();
            var rows=stmt.executeQuery("select id,token from fixture_owner")){
            if(!rows.next() || !receipt.schema().equals(rows.getString(1)) || !receipt.token().equals(rows.getString(2)) || rows.next())
                throw new IllegalStateException("Fixture ownership mismatch");
        }
        for(String suffix:List.of("-wal","-shm","-journal","")){
            Path part=path.resolveSibling(path.getFileName()+suffix);
            if(Files.exists(part,LinkOption.NOFOLLOW_LINKS) && !ordinary(part))
                throw new IllegalArgumentException("Unexpected SQLite resource");
        }
        for(String suffix:List.of("-wal","-shm","-journal",""))
            Files.deleteIfExists(path.resolveSibling(path.getFileName()+suffix));
    }

    static void dropOwned(Connection c,Receipt receipt) throws Exception {
        String schema=receipt.schema();
        requireSchema(schema);
        try (var statement=c.createStatement()) {
            // Keep ownership verification and schema deletion in the same transaction.
            statement.execute("lock table "+schema+".fixture_owner in access exclusive mode");
            try (var rows=statement.executeQuery("select id,token from "+schema+".fixture_owner")) {
                if(!rows.next() || !schema.equals(rows.getString(1)) || !receipt.token().equals(rows.getString(2)) || rows.next())
                    throw new IllegalStateException("Fixture ownership mismatch");
            }
            statement.execute("drop schema "+schema+" cascade");
        }
    }
}
