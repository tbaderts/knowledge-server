# Verification — KS-0004: Read configured front matter keys as relations

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

Test classes are under `kb-server/src/test/java/io/kbserver/`. All ran in the latest `spec verify`
(`evidence/kb-server-1.log`, `./gradlew check`, exit 0; reports in
`kb-server/build/test-results/test/`).

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | A configured key with one path is a relation, outgoing and incoming | `kb/RelationKeysTest#aConfiguredKeyIsARelation` (through `getRelatedKnowledge` and `readKnowledgeBase`) | PASS |
| AC-2 | A list value gives one relation per target, by path and by id | `kb/RelationKeysTest#aListValueGivesOneRelationPerTarget` | PASS |
| AC-3 | Without configuration the keys are not relations and the sample answers are unchanged | `kb/RelationKeysTest#withoutConfigurationTheKeysAreNotRelations`; `kb/RelationKeysTest#sampleAnswersAreUnchangedWithoutConfiguration`: three `getRelatedKnowledge` answers (depth 2) and three whole-document reads of the sample repository are equal, character for character, to texts recorded with `ConceptRelations` as committed before this ticket (`src/test/resources/relation-keys-baseline/`) | PASS |
| AC-4 | The same relation from a key and from `relations` is listed once; others kept | `docs/ConceptRelationsTest#configuredKeysMergeWithDeclaredRelations` | PASS |
| AC-5 | Unresolved value kept as unresolved; a mapping value gives no relation and no error | `docs/ConceptRelationsTest#configuredKeyWithUnusableValueIsSkippedAndUnresolvedIsKept`; `kb/RelationKeysTest#unresolvedAndUnusableValuesGiveNoError` | PASS |
| AC-6 | Scoped search and the REST endpoint see the relation | `kb/RelationKeysTest#scopedSearchAndRestSeeTheRelation` (scope of 2 documents, A cited; `GET /api/kb/documents/relations` over HTTP lists it both ways; without the key the scope is the group alone) | PASS |
| AC-7 | The property binds from a comma-separated value; blank and reserved entries are ignored and the server starts | `RelationKeysContextTest#configuredKeysAreInEffect` (Spring context with `capability,actors, ,relations,Names`); `RelationKeysUnsetContextTest#anEmptyValueMeansNoKeys` (the empty value Docker Compose passes when the variable is unset); `docs/RelationPropertiesTest` | PASS |

## Goal Assessment

The Goal: "Teach the server to read configured front matter keys as relations, with the key names
in configuration so the server stays repository-neutral. Existing content such as the capability
and actors keys of the OMS knowledge base then works with getRelatedKnowledge, scoped search and
the kb-explorer relations panel at once, without duplicating those facts into a relations block."

- **Met in the server:** `knowledge.relations.keys` names the keys; each becomes relations in the
  one graph that `getRelatedKnowledge`, `readKnowledgeBase`, scoped search and the REST relations
  endpoint read. No key name is in the code or the defaults.
- **The explorer panel** needs no change: it shows what `/documents/relations` returns, and the
  test proves the endpoint returns these relations. The panel itself was not opened in a browser.
- **The named repository was not run through the server in this ticket.** A count over its files
  (outside the test suite) shows what to expect once `KB_RELATION_KEYS=capability,actors` is set:
  89 `capability` values and 36 `actors` values, all root-relative paths to existing documents,
  so about 125 relations. That setting is the operator's step (`.env`), not part of this change.
- **Not included** (approved): renaming a key to another relation name, keys per repository.

## Policy Review

Reviewed against `git diff` from `4a11369`, KS-0004 files only (the tree also holds KS-0002 and
KS-0003).

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | Key names only come from configuration; the default is empty; examples in code comments and docs use `partOf`/`owner`; `RepositoryNeutralityTest` passes. Tests use `capability`/`actors` as invented keys on invented documents. |
| P-02 | Knowledge repositories are read-only and confined | PASS | Same front matter reading as before; targets resolve against known documents only. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | No signature or shape change; outputs differ only when the property is set (AC-3). |
| P-04 | Retrieval changes are measured | PASS | Not applicable: no search, ranking, chunking or indexing code changed; `RetrievalEvalTest` passes in the run. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Each AC maps to a test above; the tests were written first and failed to compile until `RelationProperties` existed. The baseline test for AC-3 was added after the review; its expected texts come from the old code, not from the new. |
| P-06 | Simplicity and dependencies | PASS | One record, one constructor, about twenty lines in `build()`; no dependency. |
| P-07 | Observability and errors | PASS | The graph build log line reports the number of configured keys; a dropped reserved entry is logged at debug; nothing new can throw to a client; `spec check` passes. |
| P-08 | Documentation follows behaviour | PASS | `README.md`, `kb-server/README.md`, `kb-server/docs/ARCHITECTURE.md`, `.env.example`, comment in `application.yml`. |

## Independent Review

The spec-reviewer agent reviewed the KS-0004 change with fresh context. Its verdict: goal met, six
ACs proven and AC-3 "weak", all policies pass, one major and five minor findings. It compared the
old and new graph building line by line and found no behaviour difference without keys. The
ticket was reopened to implement for the findings (T-7).

| # | Severity | Finding | Resolution |
|---|---|---|---|
| 1 | major | No test asserted that the sample answers are identical to before; the tests the design named for it use other repositories or loose `contains` checks | Fixed: `RelationKeysTest#sampleAnswersAreUnchangedWithoutConfiguration`. The six expected texts were recorded by running the test against `ConceptRelations` from commit `4a11369` (with only a pass-through constructor added so the tests compile), then the new code was restored and the test passes against it |
| 2 | minor | The empty value Docker Compose passes when the variable is unset was not bound in a context test | Fixed: `RelationKeysUnsetContextTest#anEmptyValueMeansNoKeys` |
| 3 | minor | `KB_RELATION_KEYS` missing from the README's `.env` example | Fixed |
| 4 | minor | AC-6 called the controller method instead of the HTTP route | Fixed: the test uses `WebTestClient` |
| 5 | minor | The design promised a debug log for dropped reserved entries; there was none | Fixed: logged at debug |
| 6 | minor | Reserved keys are compared ignoring case, which the READMEs did not say | Fixed: `kb-server/README.md` says so |

`spec verify` was run again after these changes (see below).

## Automated Evidence

`evidence/last-run.json`, run at 2026-12-03T12:23:18.113Z, after the last code change: result pass; module kb-server;
policy check (changes since main (merge-base e562e205)) with 0 errors and 0 warnings; `./gradlew check` exit 0 after 33 s on a clean
test run, log `evidence/kb-server-1.log`. Test reports: 225 tests, 0 failures, 0 skipped.

Outside the evidence: `docker compose config` shows `KNOWLEDGE_RELATIONS_KEYS: ""` when the variable
is unset, and a file count over the repository named in the Goal gave the figures in the Goal
Assessment.

## Follow-ups

- **Set `KB_RELATION_KEYS=capability,actors` in `.env`** for the repository the Goal names and look
  at the result in kb-explorer and through `getRelatedKnowledge`.
- **Renaming:** `key=relation name` entries, if "capability" reads badly as a relation name.
- **Keys per repository**, if two repositories use the same key differently.
- **Other candidate keys** in that repository hold names rather than paths or ids and would stay
  unresolved until the target documents declare matching `names` or `id`.

## Verdict

Verdict: GOAL MET
