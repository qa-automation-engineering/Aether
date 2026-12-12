import com.fasterxml.jackson.databind.ObjectMapper;
import io.aether.*;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.DynamicTest;
import java.util.stream.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class DocumentRegressionTest {
    @TestFactory Stream<DynamicTest> checkedRepetitions() {
        int n=Integer.getInteger("aether.repeats",1);
        if(n<1 || n>100) throw new IllegalArgumentException("repeats must be 1..100");
        return IntStream.rangeClosed(1,n).mapToObj(i -> DynamicTest.dynamicTest("fresh fixture "+i,this::acknowledgedTitleSurvivesProcessReplacement));
    }
    void acknowledgedTitleSurvivesProcessReplacement() throws Exception {
        var mapper=new ObjectMapper();
        var recipe=mapper.readValue(getClass().getResource("/recipe.json"),Scenario.Recipe.class);
        String mode=System.getProperty("aether.mode","durable");
        assertTrue(java.util.Set.of("baseline","durable").contains(mode),"Unknown fixture mode");
        var result=Engine.replay(recipe,Engine.documents(mode.equals("durable")));
        Path evidence=Path.of("target/runs",result.runId()+".json");
        Files.createDirectories(evidence.getParent());
        mapper.writerWithDefaultPrettyPrinter().writeValue(evidence.toFile(),result);
        assertEquals("COMPLETED",result.execution(),result.detail());
        var read=result.evidence().stream().filter(e->e.step()==Scenario.Step.READ).reduce((a,b)->b).orElseThrow();
        assertEquals("Published",read.actual(),"Committed title after restart");
        assertEquals("SATISFIED",result.verdict());
    }
}
