package io.aether;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import static java.nio.file.StandardOpenOption.*;
import static io.aether.Scenario.Observation;

/** Each completed observation is forced to disk before the next step starts. */
final class ProgressLog implements AutoCloseable {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_LINE_BYTES = 1 << 20;
    record Entry(int index, Observation observation) {}
    record Recovery(List<Entry> completed, int incompleteTailBytes) {}
    record JournalRecovery(List<com.fasterxml.jackson.databind.JsonNode> completed,int incompleteTailBytes) {}

    private final FileChannel channel;
    private int count;

    ProgressLog(Path path) throws IOException {
        channel = FileChannel.open(path, CREATE_NEW, WRITE);
    }

    void append(Observation observation) throws IOException {
        byte[] bytes = JSON.writeValueAsBytes(new Entry(count + 1, observation));
        if (bytes.length > MAX_LINE_BYTES) throw new IOException("Observation exceeds journal limit");
        ByteBuffer buffer = ByteBuffer.allocate(bytes.length + 1);
        buffer.put(bytes).put((byte) '\n').flip();
        while (buffer.hasRemaining()) channel.write(buffer);
        channel.force(true);
        count++;
    }

    public void close() throws IOException { channel.close(); }

    static Recovery read(Path path) throws IOException {
        var parsed=readAny(path);
        var records=new ArrayList<Entry>();
        for(var row:parsed.completed())records.add(JSON.treeToValue(row,Entry.class));
        return new Recovery(List.copyOf(records),parsed.incompleteTailBytes());
    }

    static JournalRecovery readAny(Path path) throws IOException {
        var records = new ArrayList<com.fasterxml.jackson.databind.JsonNode>();
        Boolean serviceFormat=null;
        var line = new ByteArrayOutputStream();
        try (var input = new BufferedInputStream(Files.newInputStream(path))) {
            for (int value; (value = input.read()) >= 0;) {
                if (value != '\n') {
                    if (line.size() >= MAX_LINE_BYTES) throw new IOException("Journal record exceeds limit");
                    line.write(value);
                    continue;
                }
                var node=JSON.readTree(line.toByteArray());
                if(node==null || !node.isObject())throw new IOException("Invalid journal object");
                boolean service=node.has("ordinal");
                if(serviceFormat!=null && serviceFormat!=service)throw new IOException("Mixed journal formats");
                serviceFormat=service;
                boolean valid;
                if(service){
                    var event=JSON.treeToValue(node,ServiceRun.Event.class);
                    valid=event.ordinal()==records.size()+1 && event.action()!=null && event.observed()!=null
                            && event.observed().phase()!=null && event.observed().outcome()!=null;
                }else{
                    Entry entry=JSON.treeToValue(node,Entry.class);
                    valid=entry.index()==records.size()+1 && entry.observation()!=null;
                }
                if(!valid)throw new IOException("Invalid journal entry at position "+(records.size()+1));
                records.add(node);
                line.reset();
            }
        }
        return new JournalRecovery(List.copyOf(records),line.size());
    }
}
