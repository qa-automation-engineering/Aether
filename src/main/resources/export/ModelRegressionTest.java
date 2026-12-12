import com.fasterxml.jackson.databind.ObjectMapper;
import io.aether.model.*;
import java.nio.file.*;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ModelRegressionTest {
    @Test void savedHistorySatisfiesTheApplicationRule() throws Exception {
        var json=new ObjectMapper();
        byte[] bytes;
        try (var input = getClass().getResourceAsStream("/recipe.json")) {
            assertNotNull(input, "Missing exported recipe");
            bytes = input.readAllBytes();
        }
        var hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
        assertEquals("@RECIPE_SHA256@", java.util.HexFormat.of().formatHex(hash), "Exported recipe changed");
        var recipe=json.readValue(bytes, ModelRecipe.class);
        var providers=ServiceLoader.load(ValueModel.class).stream().toList();
        assertEquals(1,providers.size(),"One application model is required");
        var provider=providers.getFirst();
        var evidence=ModelReplay.reconcile(recipe,ModelReplay.verified(provider.get(),recipe),
                ModelReplay.verified(provider.get(),recipe));
        Files.createDirectories(Path.of("target"));
        json.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/model-result.json").toFile(),evidence);
        assertEquals(ValueModel.Verdict.PASS,evidence.verdict(),()->recipe.rule()+" expected="+evidence.expected()+" actual="+evidence.actual());
    }
}
