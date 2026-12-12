package io.aether.model;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

/** Validate the bytes consumed by replay, including receipts produced by earlier versions. */
final class RecipeInput {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .build();

    static ModelRecipe read(Path recipe) throws Exception {
        var file = recipe.toAbsolutePath();
        byte[] bytes = Files.readAllBytes(file);
        var dir = file.getParent();
        var manifest = dir.resolve("SHA256SUMS");
        if (Files.exists(manifest)) {
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            String name = file.getFileName().toString();
            List<String> entries = Files.readAllLines(manifest).stream()
                    .filter(line -> line.length() >= 66 && line.substring(64).equals("  " + name)).toList();
            if (!entries.equals(List.of(digest + "  " + name)))
                throw new IOException("Recipe checksum missing, ambiguous or incorrect");
        } else if (List.of("report.json","order.json","reduction.json").stream().anyMatch(n -> Files.exists(dir.resolve(n)))) {
            throw new IOException("Missing checksum manifest for model results");
        }
        var tree = JSON.readTree(bytes);
        if (tree == null || !tree.isObject() || !tree.path("version").isIntegralNumber() || !tree.path("actions").isArray())
            throw new IOException("Invalid recipe structure");
        for (var k : List.of("model","rule","object","effect"))
            if (!tree.path(k).isTextual()) throw new IOException("Invalid recipe identity field: " + k);
        for (var action : tree.get("actions"))
            if (!action.isTextual()) throw new IOException("Invalid action type");
        return JSON.treeToValue(tree,ModelRecipe.class);
    }

    private RecipeInput() {}
}
