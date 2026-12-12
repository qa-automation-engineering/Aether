An initial experiment read the SQL record after publishing a new title following an earlier restart. That observation was outside the publication-under-test interval. The runner returned ENV_ERROR. The fixture now tracks whether the most recent restart followed the publication being checked. The next exploration produced a confirmed finding (search-17).

An early comparative run used a JAR path overwritten by compilation. The partially completed attempt is preserved under benchmark-aborted. The subsequent run used an immutable JAR and a fresh output directory.

Restoration test: created a verified snapshot, replaced LATEST in the test directory with an intentionally incomplete archive, restored to a newly created directory, and ran Maven tests there. The surefire summaries from that restored tree are in restoration.
