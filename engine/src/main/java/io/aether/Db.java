package io.aether;

import java.nio.file.*;
import java.sql.*;
import java.util.*;


/** Allocates only generated namespaces on a configured fixture database. */
final class Db implements AutoCloseable {
    final String url, schema;
    final Path file;
    private final FixtureOwnership owner;
    Db() throws Exception {
        String configured=System.getenv("AETHER_PG_URL");
        schema="ae_"+UUID.randomUUID().toString().replace("-","");
        var root=FixtureOwnership.root().toAbsolutePath();
        file=configured==null?root.resolve(schema).resolve("fixture.sqlite"):null;
        url=file!=null?"jdbc:sqlite:"+file:configured;
        if(file==null) validateUrl(url);
        owner=FixtureOwnership.create(root,schema,url);
        boolean committing=false;
        try(Connection c=raw(); Statement s=c.createStatement()) {
            c.setAutoCommit(false);
            if(file==null){s.execute("create schema "+schema);s.execute("set search_path to "+schema);}
            s.execute("create table fixture_owner(id varchar(64) primary key, token varchar(64) not null)");
            try(var insert=c.prepareStatement("insert into fixture_owner values (?,?)")){
                insert.setString(1,schema);insert.setString(2,owner.receipt.token());
                insert.executeUpdate();
            }
            s.execute("create table document(id integer primary key, title varchar(80) not null)");
            s.execute("insert into document values (1,'Draft')");
            s.execute("create table accounts(id integer primary key, cents integer not null check(cents>=0))");
            s.execute("insert into accounts values(1,100000),(2,0)");
            s.execute("create table transfers(request_key varchar(64) primary key, cents integer not null)");
            s.execute("create table stock(id integer primary key, units integer not null check(units>=0))");
            s.execute("insert into stock values(1,1)");
            s.execute("create table reservations(client varchar(64) primary key)");
            committing=true;
            c.commit();
        } catch(Exception failure) {
            // A failure during commit has an uncertain outcome. Retain the receipt for recovery.
            if (file!=null) {Files.deleteIfExists(file);owner.forget();}
            else if (committing) owner.close();
            else owner.forget();
            throw failure;
        }
    }
    Connection raw() throws SQLException {
        if(file!=null) return DriverManager.getConnection(url);
        return connect(url);
    }
    static void validateUrl(String url) {
        if (url == null || !url.matches("jdbc:postgresql://127[.]0[.]0[.]1:[0-9]{1,5}/[A-Za-z0-9_.-]+"))
            throw new IllegalArgumentException("Expected a loopback JDBC URL with port and database; supply credentials in environment variables");
    }
    static Connection connect(String url) throws SQLException {
        validateUrl(url);
        Properties p=new Properties();
        p.setProperty("user",System.getenv().getOrDefault("AETHER_PG_USER","aether"));
        p.setProperty("password",System.getenv().getOrDefault("AETHER_PG_PASSWORD",""));
        p.setProperty("connectTimeout","4"); p.setProperty("socketTimeout","5");
        return DriverManager.getConnection(url,p);
    }
    static Connection open(String url,String schema) throws SQLException {
        if(!schema.matches("ae_[0-9a-f]{32}"))throw new IllegalArgumentException("Invalid fixture schema");
        if(url.startsWith("jdbc:sqlite:"))return DriverManager.getConnection(url);
        var p=new Properties(); p.setProperty("user",System.getenv().getOrDefault("AETHER_PG_USER","aether"));
        p.setProperty("password",System.getenv().getOrDefault("AETHER_PG_PASSWORD",""));
        p.setProperty("currentSchema",schema); p.setProperty("connectTimeout","4");p.setProperty("socketTimeout","5");
        return DriverManager.getConnection(url,p);
    }
    String observed() throws SQLException {
        try(Connection c=open(url,schema); Statement s=c.createStatement();ResultSet rs=s.executeQuery("select title from document where id=1")){
            if(!rs.next())throw new SQLException("Missing document");return rs.getString(1);
        }
    }
    public void close() throws Exception {
        if(file!=null){
            try { FixtureOwnership.removeSqlite(file,owner.receipt); }
            catch(Exception failure){owner.close();throw failure;}
            owner.forget();return;
        }
        try(Connection c=raw()){
            c.setAutoCommit(false);
            FixtureOwnership.dropOwned(c,owner.receipt);
            c.commit();
        } catch(Exception failure) {
            owner.close();
            throw failure;
        }
        owner.forget();
    }
}
