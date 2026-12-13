"""Verify the deadline and owned-resource cleanup against an isolated PostgreSQL server."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import time
from urllib.parse import urlparse


def verify(runtime, config, pg_bin, output):
    endpoint = urlparse(os.environ["AETHER_PG_URL"].removeprefix("jdbc:"))
    if endpoint.hostname != "127.0.0.1" or not endpoint.port:
        raise ValueError("An isolated loopback PostgreSQL cluster is required")
    output.mkdir(parents=True, exist_ok=False)
    cli = ["java", "-jar", str(runtime)]
    started = time.monotonic()
    command = [*cli, "explore", "--config", str(config), "--mode", "durable",
               "--strategy", "guided", "--seed", "17", "--max", "10000",
               "--budget", "10m", "--out", str(output / "search")]
    with (output / "explore.log").open("w") as log:
        subprocess.run(command, stdout=log, stderr=subprocess.STDOUT, timeout=635, check=True)
    search = json.loads((output / "search/search.json").read_text())
    owners = json.loads(subprocess.check_output([*cli, "fixtures"], text=True, timeout=15))
    for owner in owners:
        if owner["status"] != "RELEASED":
            raise ValueError("A live fixture remains after the search")
        subprocess.run([*cli, "cleanup-fixture", "--id", owner["schema"]], check=True, timeout=15)
    remaining = json.loads(subprocess.check_output([*cli, "fixtures"], text=True, timeout=15))
    query = "select count(*) from pg_namespace where nspname ~ '^ae_[0-9a-f]{32}$'"
    schema_count = int(subprocess.check_output(
        [str(pg_bin / ("psql.exe" if os.name == "nt" else "psql")), "-XAt",
         "-h", endpoint.hostname, "-p", str(endpoint.port), "-U", os.environ["AETHER_PG_USER"],
         "-d", endpoint.path.lstrip("/"), "-c", query], text=True, timeout=10))
    elapsed = time.monotonic() - started
    receipt = dict(runtime=hashlib.sha256(runtime.read_bytes()).hexdigest(),
                   searchAndCleanupSeconds=round(elapsed, 3), recovered=len(owners),
                   remaining=remaining, remainingSchemas=schema_count, database="PostgreSQL")
    (output / "cleanup.json").write_text(json.dumps(receipt, indent=2) + "\n")
    if not (search["stop"] == "deadline" and search["checked"] > 0 and
            595000 <= search["budgetMillis"] <= 600000 and
            search["lastStartMillis"] <= search["budgetMillis"] <= search["elapsedMillis"] <= 630000 and
            elapsed <= 630 and not remaining and schema_count == 0):
        raise ValueError("Search deadline or fixture cleanup did not meet the budget")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("runtime", "config", "pg_bin", "output"):
        parser.add_argument(name, type=Path)
    args = parser.parse_args()
    verify(args.runtime.resolve(), args.config.resolve(), args.pg_bin.resolve(), args.output.resolve())
