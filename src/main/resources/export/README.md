# Published document regression
Java 21. Run ./mvnw verify -Daether.mode=durable. Compare with -Daether.mode=baseline.
The bundled runtime starts its own local fixture twice. Each execution emits target/runs/<UUID>.json.
By default the fixture uses a temporary SQLite file. For PostgreSQL use AETHER_PG_URL (a dedicated instance on 127.0.0.1), AETHER_PG_USER and AETHER_PG_PASSWORD.
