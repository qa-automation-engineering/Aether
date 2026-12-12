# Apache Commons Lang as a regression control

Apache documented LANG-1645 as a change to handling hexadecimal integers with an explicit plus sign. This is a historical functional regression control selected with knowledge of that issue. The adapter checks signed numeric values using an independent BigInteger oracle. The Aether search strategy contains no Apache-specific branches. See the [upstream release notes](https://github.com/apache/commons-lang/blob/rel/commons-lang-3.14.0/RELEASE-NOTES.txt).

The grammar has three sign choices (absent, plus, minus), three hexadecimal prefixes, and one or two digits from a four-digit alphabet. This gives 180 complete inputs and 12 incomplete prefixes including the initial state. An incomplete prefix yields UNKNOWN. The run compares published artifacts 3.12.0 and 3.14.0, compiles the adapter once, and verifies that every upstream class is byte-identical to its original. Complete inputs are checked against actual NumberUtils.createNumber calls. No service or database is required.

From the repository root with Java 21, Maven and Python available:

```sh
./mvnw -B -ntp verify
./mvnw -B -ntp dependency:get -Dartifact=org.apache.commons:commons-lang3:3.12.0
./mvnw -B -ntp dependency:get -Dartifact=org.apache.commons:commons-lang3:3.14.0
python3 benchmarks/commons-lang/run.py target/aether-0.2.1.jar target/upstream-control
```

The verifier requires the published SHA-256 digests in upstream-sha256.json. It records discoveries for ten fixed seeds, the reduced input, bounded search coverage on the later version, and the result of running the exported JUnit project against each library. The first Maven run must fail on the assertion and the second must pass. Summary data are written to summary.json.
