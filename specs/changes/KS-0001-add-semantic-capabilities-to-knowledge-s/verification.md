# Verification — KS-0001: Add semantic capabilities to knowledge server

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

Test classes are under `kb-server/src/test/java/io/kbserver/`. All of them ran in the latest
`spec verify` (`evidence/kb-server-1.log`, `./gradlew check`, exit 0; reports in
`kb-server/build/test-results/test/`): 188 tests, 0 failed, 0 skipped.

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | A relation by id is listed outgoing for A and incoming for B, with path, title, type, status | `kb/RelatedKnowledgeToolTest#listsOutgoingAndIncomingRelations` (full-text equality of A's answer; B's incoming block), `docs/ConceptRelationsTest#buildsOutgoingAndIncoming` | PASS |
| AC-2 | Targets by path, id and name (other case) resolve to the same document; the tool gives identical answers for the three forms | `docs/ConceptRelationsTest#resolvesTargetsByPathIdAndName`, `#aPathNextToTheDocumentWinsOverAnIdElsewhere`, `#looksEntitiesUpByPathIdAndName`, `kb/RelatedKnowledgeToolTest#entityByPathIdOrNameGivesSameAnswer` (string equality) | PASS |
| AC-3 | `relation`, `type` and `direction` filters; an empty result names the document's relations | `kb/RelatedKnowledgeToolTest#filtersByRelationTypeAndDirection`, `#filterMatchingNothingListsRelationNames` | PASS |
| AC-4 | Cycle A→B→C→A: depth 2 lists B (1) and C (2) once each; default lists B only; depth above the maximum answers as 3 and says so | `kb/RelatedKnowledgeToolTest#depthFollowsRelationsAndIsCapped`, `docs/ConceptRelationsTest#walkStopsOnCyclesAndListsEachDocumentOnce` | PASS |
| AC-5 | Unknown target listed as unresolved, other relations intact; a document with malformed `relations` is still read and found; the server starts | `kb/RelatedKnowledgeToolTest#unresolvedTargetIsListedAndOtherRelationsStay`, `docs/ConceptRelationsTest#keepsUnresolvedTargetsAndIgnoresMalformedRelations`, `kb/KnowledgeBaseToolsTest$Relations#documentWithMalformedRelationsIsStillServed`, `KbServerApplicationTests#relationToolIsRegisteredAndAnswers` (Spring context with the sample repository). The context test uses well-formed data only; the graph is built on first use, not at startup, so the unresolved and malformed cases cannot affect startup and are proven by the three tests before it | PASS |
| AC-6 | Unknown entity is a tool error naming it and the overview tool; a name shared by two repositories lists both candidates and no relations | `kb/RelatedKnowledgeToolTest#unknownEntityIsAToolError`, `#ambiguousNameListsCandidates` (both full-text equality), `docs/ConceptRelationsTest#lookupReportsUnknownAndAmbiguousReferences` | PASS |
| AC-7 | Whole-document read shows names and both relation groups; a document without them reads exactly as before | `kb/KnowledgeBaseToolsTest$Relations#wholeDocumentShowsNamesAndRelations`, `$Unchanged#readOfDocumentWithoutRelationsIsUnchanged` (text recorded from the code before the change, T-1) | PASS |
| AC-8 | Overview `type=guide` lists only guides; unknown type lists the known types; no type is unchanged | `kb/KnowledgeBaseToolsTest$Relations#overviewFiltersByType`, `#overviewWithUnknownTypeListsKnownTypes`, `$Unchanged#overviewWithoutTypeIsUnchanged` (texts recorded before the change, compact and detailed) | PASS |
| AC-9 | Retrieval eval not lower, floors unchanged | `index/RetrievalEvalTest#recallAt5AndMrrMeetBaseline`: before 13 queries, recall@5 1.000, MRR 0.885; after the same (tasks.md Notes). `RetrievalEvalTest.java` and the golden set are not in the diff | PASS |
| AC-10 | An arbitrary relation name is listed under that name; the neutrality test passes | `kb/RelatedKnowledgeToolTest#arbitraryRelationNameIsListed` (`zzRelates`), `RepositoryNeutralityTest#noOmsReferencesInRepository` (see the note under Policy Review, P-01) | PASS |

## Goal Assessment

The Goal reads "adding a semantic layer or semantic capabilities to knowledge server". The requester
narrowed it in the ticket log: cover how things relate to each other, which runbooks exist and how
they relate to common use cases; not specific to root cause analysis; not a full ontology or object
graph.

- **Met:** a knowledge repository can now state how its documents relate (typed relations, any
  vocabulary), a document can be found by id or by another name, and an agent can ask what a
  document relates to and what relates to it, filtered by relation, direction and type, up to
  three steps. "Which runbooks are there" is `getKnowledgeBaseOverview(type=…)`; "which runbooks
  apply to X" is `getRelatedKnowledge(X, direction=incoming, type=…)`.
- **By design not in the server:** the vocabulary itself. The server ships no types such as Service
  or Runbook and validates nothing. The capability is only as good as the front matter the
  repositories add; none of the requester's real repositories carries relations yet.
- **Left out on purpose (approved in the proposal):** searching only within what is related to an
  entity, the kb-explorer UI and a REST endpoint, live topology, inference. The first two are the
  natural next tickets.
- **Gap to name:** `ticket.md` still holds the one-line Goal. The approved proposal carries the
  scope, so the judgement above rests on the proposal and the ticket log.

## Policy Review

Reviewed against `git diff` from `a90968b` plus the untracked files.

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | No relation name, type or repository name in `ConceptRelations` or `RelatedKnowledgeTool`; tests use invented names; the sample repository is the lending library. `RepositoryNeutralityTest` was changed: it now skips the top-level `specs/` folder, by the requester's decision (ticket log, 2026-12-03), because it failed before this ticket on the installed spec workflow files. It still scans kb-server, kb-explorer, examples and the READMEs. |
| P-02 | Knowledge repositories are read-only and confined | PASS | Nothing is written. Relation targets are matched against the in-memory document list only; the tool's entity argument goes through `DocumentRepository.resolveAgainstBases`, which refuses paths outside a repository. Tests: `../../../etc/passwd` as a target stays unresolved; `../../etc/passwd` as entity is "no document". |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | New tool; new optional `type` parameter; read answers gain content only when names or relations exist. No rename or removal; REST and resources untouched. Unchanged answers pinned by `KnowledgeBaseToolsTest$Unchanged`. |
| P-04 | Retrieval changes are measured | PASS | No indexing, chunking or ranking change. Eval before and after: recall@5 1.000, MRR 0.885; floors untouched. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Every AC maps to tests above. The characterisation tests were written and green before any production change; graph and tool tests were written before their classes. |
| P-06 | Simplicity and dependencies | PASS | Two new classes, no library, no configuration key, no build change (`build.gradle` not in the diff). |
| P-07 | Observability and errors | PASS | SLF4J only (`spec check` rule R01 passes); the tool returns `Error: …` text and catches runtime exceptions. |
| P-08 | Documentation follows behaviour | PASS | Root `README.md`, `kb-server/README.md` and `kb-server/docs/ARCHITECTURE.md` describe the keys, the tool and the `type` filter. Consumer note under Follow-ups. |

## Independent Review

The spec-reviewer agent reviewed the uncommitted change with fresh context. Its verdict: goal met,
nine ACs proven and AC-5 "weak" on one clause, all policies pass, eight minor findings, no blocking
or major finding, no material goal gap.

| # | Finding | Resolution |
|---|---|---|
| 1 | The tool description said "each document is listed once", but a document is listed once per relation name | Fixed: description reworded in `RelatedKnowledgeTool` and in design.md |
| 2 | On Windows a path typed in another case finds the file but not the document in the graph, so names and relations would be missing silently | Fixed: `ConceptRelations.canonical` matches the document's path as written on disk; test `ConceptRelationsTest#pathInAnotherCaseFindsTheDocumentWhereTheFileSystemIgnoresCase` (ran on this machine, not skipped) |
| 3 | An ambiguous target was reported as "no document with this path, id or name" | Fixed: wording is now "no single document has this path, id or name"; tests updated |
| 4 | AC-5's "the server starts" is not exercised with broken data in a Spring context | Not changed: the graph is built on first use, so startup does not depend on it; stated in the AC-5 row |
| 5 | The policy text (P-01 Check) and `specs/project.md` do not mention that the neutrality test skips `specs/` | Follow-up for the requester: the policy file is protected from agent edits |
| 6 | verification.md was still the template | Outdated: the reviewer read it before it was written |
| 7 | A bare target matches a file next to the document before an id elsewhere; no test pinned that order | Test added: `ConceptRelationsTest#aPathNextToTheDocumentWinsOverAnIdElsewhere`. Behaviour unchanged, documented in the READMEs |
| 8 | An exception without a message would be answered as `Error: null` | Fixed: falls back to the exception's class name |

The reviewer also noted that test-first order and the "before" eval figure cannot be checked from
git because nothing is committed. Both rest on tasks.md (T-1, T-2 and its Notes).

`spec verify` was run again after these fixes (see below).

## Automated Evidence

`evidence/last-run.json`, run at 2026-12-03T11:16:08Z, after the last code change: result pass; module kb-server; policy check
(changes since main, merge-base `a90968b9`) with no errors and no warnings; `./gradlew check` exit 0
after 24 s, log `evidence/kb-server-1.log`. Test reports: 188 tests, 0 failures, 0 skipped. Retrieval eval in this run: 13 queries, recall@5 1.000, MRR 0.885
(before the change: the same).

## Follow-ups

- **Consumer repositories:** add `id`, `names` and `relations` to their documents, and allow the two
  new keys in any front matter schema check they run. Agree a small vocabulary per repository
  (types and relation names) and check it in that repository's CI.
- **New ticket: entity-restricted search.** A `relatedTo` filter on `searchKnowledgeBase` that
  limits hits to an entity and what it relates to (needs the retrieval eval, P-04).
- **New ticket: relations in kb-explorer**, with the REST endpoint it needs.
- **Spec workflow files name their source repository.** The neutrality test now skips `specs/`;
  rewording the engine files and templates at their source would let the skip be removed. Until
  then, add a sentence about the skip to P-01's Check line in
  `specs/policies/architecture-policies.md` and to `specs/project.md` (agents cannot edit the policy).
- **MCP clients** that cache the tool list need a reconnect to see `getRelatedKnowledge`.
- **Only documents are entities.** A thing without a document (a service nobody has written up)
  shows as an unresolved target. If that turns out to be common, consider a lightweight entity
  list in a later ticket.
- **Extend the Goal in `ticket.md`** with the scope limits from the log, if the archive should carry
  them in the Goal itself.

## Verdict

Verdict: GOAL MET
