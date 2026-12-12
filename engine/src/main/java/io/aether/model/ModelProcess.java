package io.aether.model;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** The CLI owns the worker lifetime and publishes its result only after normal completion. */
public final class ModelProcess {
    private ModelProcess() {}

    public static int run(String[] args) throws Exception {
        return run(args,false,120);
    }

    public static int runService(String[] args,int seconds) throws Exception {
        return run(args,true,seconds);
    }

    private static int run(String[] args,boolean service,int defaultTimeout) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("Missing model command");
        var command = new ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"),"bin","java").toString());
        String family=service?"service":"model";
        String cp=System.getProperty("surefire.test.class.path",System.getProperty("java.class.path"));
        command.addAll(List.of("-Xmx384m","-Daether."+family+".worker=true","-cp",cp,"io.aether.Cli",args[0]));
        if(!service)command.add(args[1]);
        Path destination = null;
        int outputIndex = -1;
        Integer seconds = null;
        for (int i=service?1:2; i<args.length; i+=2) {
            if (i+1>=args.length) throw new IllegalArgumentException("Missing option value");
            if (args[i].equals("--timeout-seconds")) {
                if (seconds != null) throw new IllegalArgumentException("Duplicate timeout");
                seconds = Integer.valueOf(args[i+1]);
                if (seconds<1 || seconds>3600) throw new IllegalArgumentException("Timeout must be 1..3600 seconds");
            } else {
                command.add(args[i]);
                if (args[i].equals("--out")) {
                    if (destination!=null) throw new IllegalArgumentException("Duplicate output");
                    destination=Path.of(args[i+1]).toAbsolutePath();
                    outputIndex=command.size();
                }
                command.add(args[i+1]);
            }
        }
        Path stage = null;
        try {
            if (destination != null) {
                if (Files.exists(destination,LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(destination.toString());
                Files.createDirectories(destination.getParent());
                stage=Files.createTempDirectory(destination.getParent(),".aether-worker-");
                command.set(outputIndex,stage.resolve("result").toString());
            } else {
                stage=Files.createTempDirectory("aether-model-");
            }
            Path receipt=stage.resolve("completed");
            command.add(1,"-Daether."+family+".receipt="+receipt);
            var process=new ProcessBuilder(command).inheritIO().start();
            try {
                if (!process.waitFor(seconds==null ? defaultTimeout : seconds,TimeUnit.SECONDS)) {
                    System.err.println(family+" exceeded its wall-clock deadline");
                    return 30;
                }
                int code=process.exitValue();
                boolean verdict = code==0 || code==10 || code==40;
                if (verdict && (!Files.isRegularFile(receipt,LinkOption.NOFOLLOW_LINKS)
                        || !Integer.toString(code).equals(Files.readString(receipt)))) {
                    System.err.println(family+" worker exited before recording its result");
                    return 30;
                }
                if (destination != null && verdict) {
                    var result=stage.resolve("result");
                    if (Files.isDirectory(result)) Files.move(result,destination);
                    else if (code!=40) throw new IOException("Missing completed model output");
                }
                if (code == 0 || code == 10 || code == 20 || code == 30 || code == 40 || code == 130) return code;
                System.err.println("Model worker terminated with unexpected exit " + code);
                return 30;
            } catch (InterruptedException interrupted) {
                return 130;
            } finally {
                if (process.isAlive()) {
                    var children=process.descendants().toList();
                    children.reversed().forEach(ProcessHandle::destroyForcibly);
                    process.destroyForcibly();
                    if (!process.waitFor(5,TimeUnit.SECONDS)) throw new IllegalStateException("Model worker did not exit");
                    var remaining=children.stream().filter(ProcessHandle::isAlive)
                            .map(ProcessHandle::onExit).toArray(java.util.concurrent.CompletableFuture[]::new);
                    try {
                        java.util.concurrent.CompletableFuture.allOf(remaining).get(3,TimeUnit.SECONDS);
                    } catch(java.util.concurrent.TimeoutException timeout) {
                        System.err.println("A descendant is still terminating. Check fixture ownership before cleanup.");
                    }
                }
            }
        } finally {
            if(stage!=null && destination!=null && service && Files.isDirectory(stage.resolve("result"))){
                Path partial=destination.resolveSibling(destination.getFileName()+".incomplete-"+java.util.UUID.randomUUID());
                Path retained=preservePartial(stage.resolve("result"),partial);
                System.err.println("Incomplete observations: "+retained);
                if (retained.startsWith(stage)) stage=null; // Keep the original journal when the OS holds a handle.
            }
            if(stage!=null) try(var paths=Files.walk(stage)){
                for(var path:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static Path preservePartial(Path source,Path destination) throws IOException {
        // NTFS may hold a directory handle briefly after terminating a process.
        for (int attempt=0;attempt<8;attempt++) {
            try {
                return Files.move(source,destination);
            } catch (AccessDeniedException busy) {
                if (attempt==7) break;
                java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(100));
            } catch (IOException unavailable) {
                if (!Files.isDirectory(source)) throw unavailable;
                break;
            }
        }
        return source;
    }
}
