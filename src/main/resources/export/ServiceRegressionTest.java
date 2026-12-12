import io.aether.ServiceRegression;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.nio.file.*;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.util.stream.*;
import static org.junit.jupiter.api.Assertions.*;

class ServiceRegressionTest {
    static void verify(Path file,String expected) throws Exception {
        var sha=MessageDigest.getInstance("SHA-256");
        try(var in=new java.security.DigestInputStream(Files.newInputStream(file),sha)){in.transferTo(java.io.OutputStream.nullOutputStream());}
        if(!HexFormat.of().formatHex(sha.digest()).equals(expected))throw new IllegalStateException("Changed artifact: "+file);
    }
    @TestFactory Stream<DynamicTest> serviceContract() {
        int repetitions=Integer.getInteger("aether.repeats",1);
        if(repetitions<1 || repetitions>100)throw new IllegalArgumentException("repetitions must be 1..100");
        return IntStream.rangeClosed(1,repetitions).mapToObj(i->DynamicTest.dynamicTest("fresh application and database "+i,()->{
            verify(Path.of("case/manifest.json"),"PINNED_MANIFEST");
            verify(Path.of("lib/aether.jar"),"PINNED_RUNTIME");
            var evidence=ServiceRegression.replay(Path.of("fixture/service.json"),Path.of("case"),
                    System.getProperty("aether.mode","durable"),Path.of("target/runs"));
            assertEquals(evidence.expected(),evidence.actual(),evidence.rule());
            assertTrue(evidence.satisfied(),evidence.rule());
        }));
    }
}
