import com.fasterxml.jackson.databind.ObjectMapper;
import io.aether.model.*;
import java.nio.file.*;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ModelRegressionTest {
    @Test void savedHistorySatisfiesTheApplicationRule() throws Exception {
        var json=new ObjectMapper();
        var recipe=json.readValue(getClass().getResource("/recipe.json"), ModelRecipe.class);
        var providers=ServiceLoader.load(ValueModel.class).stream().toList();
        assertEquals(1,providers.size(),"One application model is required");
        var evidence=ModelReplay.replay(providers.getFirst().get(),recipe);
        Files.createDirectories(Path.of("target"));
        json.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/model-result.json").toFile(),evidence);
        assertEquals(ValueModel.Verdict.PASS,evidence.verdict(),()->recipe.rule()+" expected="+evidence.expected()+" actual="+evidence.actual());
    }
}
