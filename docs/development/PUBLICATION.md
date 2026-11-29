# Publication provenance and historical evidence

Public material is selected from sanitized private-repository history. Original
repository/migration records remain private; old branches, PRs, Actions runs,
artifacts and migration work directories are excluded.

## Application name

Current project/app name: FractalLens. Earlier commits/structured measurements
retain the original name; editorial renaming does not relabel earlier runs.
Numerical results, input hashes and original revision IDs are unchanged.

## Reading historical reports

Dates, decisions, measurements, counts and platform limits describe original
experiments; dated “current source” means that experiment's source. Migration
reran nothing, promoted no rejected candidates, removed no failures and extended
no platform support. Historical CI is not destination CI acceptance.

[Benchmark index](../../benchmarks/README.md) lists retained evidence. **Private
archive** is a plain-text historical artifact name, not a public link or a path
to search in this checkout.

Public selection: decisions, protocols, fixtures, policies, compact numerical
tables and selected final analyses. Raw logs/process records/source snapshots/
diagnostics/most exploratory data stay private. JSON input/marker/build names
record provenance, not inclusion of those inputs.

## Redaction and identity

Selected evidence replaces hostnames with `${HOST_NAME}`, machine-temp roots
with `${TEMP_DIR}`. Numbers/source/build checksums stay unchanged; redacted
derivatives are not byte-identical originals.

Approved public identity: `Shangin`, package/module use such as
`com.shangin.fractal`, contact `shangin.ro@gmail.com`; permitted in author metadata/
project content. No permission for login names, home paths, hostnames, serials, hardware UUIDs,
MAC/IPs or machine-workspace paths. [Rules](../../AGENTS.md).

## Commit and artifact identifiers

History cleanup changes affected/descendant commit IDs; full maps stay private.
Reports/commits/manifests retain measured revision IDs, possibly absent here.
A dirty experiment cannot be reconstructed from base commit alone.

Never substitute sanitized commit IDs for measured revisions/checksums or claim
new objects were measured. Source/build hashes identify original inputs; artifact
hashes identify original bytes, not guaranteed redacted checksums. Removed
signatures cannot authenticate rewritten commits; originals stay private.
New docs do not change measurement identities.

## Reproduction limits and new runs

Selected evidence explains conclusions, not complete replay. Excluded samples,
frozen candidates, launch records/diagnostics prevent some recomputation here.
Dated commands may require private revisions/inputs; they are not current
copy-and-paste instructions.

New measurements use current protocol, available revision and fresh output.
Record revision/hashes/dependencies/workload/power/thermal/exact-output checks;
keep raw evidence private. Never overwrite/continue historical campaigns with
new measurements.

Review selected public evidence for secrets/prohibited machine data. Keep logs/
dumps private; publish only necessary reviewed sanitized summaries/numbers and
state replay gaps. Secret scans do not prove all private data was found.

## Secret exposure response

For a live secret in any working tree/published location: revoke/rotate with its
issuer first, remove current copies, then arrange cleanup of every affected
published Git ref, Actions log/artifact, release, cache and retained copy.
Later file deletion neither removes history nor invalidates credentials.
Verify each destination; a current-tree scan does not prove cleanup.

Before publishing historical/generated evidence, scan included files and review
relevant published history and retained Actions logs/artifacts. Shared-history
rewrites and published log/artifact deletion require explicit owner authorization.

## Destination validation

Migration is separate from historical acceptance. Keep destination private until
selected refs, CI/logs/artifacts, real fork behavior and runner isolation pass.
This provenance document claims none of those checks passed.

## Prevention controls

[CI controls](CI.md): hosted runners, read-only permissions, secret-free Community,
checked Qodana artifact, explicit installer upload. Privacy guards/scans supplement
review; they certify no uninspected images/installers/future logs. The public-data
guard rejects every symlink except the listed `.claude/skills/<skill>` links with
the exact text `../../.agents/skills/<skill>`, through real directories to a
committed `SKILL.md`, which is scanned instead of the link; name and benchmark
rules apply to links too. Destination
fork/platform acceptance is still required before publication.
