package io.aether;

import io.aether.sdk.ServiceAdapter;
import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.util.*;

/** Loads trusted adapters from an explicitly supplied local distribution. */
final class ServiceProject implements AutoCloseable {
    record Settings(int schemaVersion, String fixture, String adapter, String baseline, String durable,
                    String id, int version, String rule) {}
    final Settings settings;
    final Path config, adapterJar, baseline, durable;
    private final ServiceLoader.Provider<ServiceAdapter> provider;
    private final URLClassLoader loader;

    ServiceProject(Path config) throws Exception {
        this.config=config.toAbsolutePath().normalize();
        settings=Bundle.JSON.readValue(config.toFile(),Settings.class);
        if(settings.schemaVersion()!=2 || !"service".equals(settings.fixture()) || settings.version()<1)
            throw new IllegalArgumentException("Unsupported service configuration");
        adapterJar=artifact(settings.adapter());baseline=artifact(settings.baseline());durable=artifact(settings.durable());
        loader=new URLClassLoader(new java.net.URL[]{adapterJar.toUri().toURL()},ServiceAdapter.class.getClassLoader());
        try {
            var providers=ServiceLoader.load(ServiceAdapter.class,loader).stream().toList();
            if(providers.size()!=1) throw new IllegalArgumentException("Expected one service adapter");
            provider=providers.getFirst();
            check(provider.get());
        } catch(Exception|ServiceConfigurationError e){loader.close();throw e;}
    }
    private void check(ServiceAdapter adapter){
            var c=adapter.contract();
            if(!settings.id().equals(c.id()) || settings.version()!=c.version() || !settings.rule().equals(c.rule())
                    || !Set.of("http","jdbc","replace").containsAll(c.capabilities()))
                throw new IllegalArgumentException("Adapter contract differs from configuration");
    }
    ServiceAdapter newAdapter(){var adapter=provider.get();check(adapter);return adapter;}
    private Path artifact(String relative) throws IOException {
        if(relative==null || Path.of(relative).isAbsolute())throw new IllegalArgumentException("Artifact must be relative");
        var root=config.getParent().toRealPath();var path=root.resolve(relative).normalize();
        if(!path.startsWith(root) || !Files.isRegularFile(path) || !path.toRealPath().startsWith(root))
            throw new IllegalArgumentException("Missing or external service artifact");
        return path.toRealPath();
    }
    Path revision(String mode) {
        return switch(mode){case "baseline" -> baseline;case "durable" -> durable;default -> throw new IllegalArgumentException("Invalid mode");};
    }
    public void close() throws IOException {loader.close();}
}
