package io.aether;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static io.aether.Scenario.*;
class ProgressLogTest {
    @TempDir Path dir;
    private final Observation record = new Observation(Step.NOTE, "observed", "", "данные");

    @Test void completePrefixIsRecoverableWithoutAcceptingTornTail() throws Exception {
        Path file = dir.resolve("history");
        try (var log = new ProgressLog(file)) { log.append(record); log.append(record); }
        byte[] tail = "{\"index\":3".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Files.write(file, tail, StandardOpenOption.APPEND);
        var recovered = ProgressLog.read(file);
        assertEquals(2, recovered.completed().size());
        assertEquals(record, recovered.completed().get(1).observation());
        assertEquals(tail.length, recovered.incompleteTailBytes());
        assertThrows(FileAlreadyExistsException.class, () -> new ProgressLog(file));
    }
    @Test void completeCorruptLineIsReported() throws Exception {
        Path file=dir.resolve("bad");
        Files.writeString(file,"foo\n");
        assertThrows(java.io.IOException.class,()->ProgressLog.read(file));
    }
}
