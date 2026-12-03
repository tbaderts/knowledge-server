# Semantic Layer for RCA: Retrieval, Schema and Ontology Options

29 Oct 2026 · @Toni

> Background material for KS-0001, pasted by the requester on 2026-12-03 from an earlier analysis
> session. It was written for root cause analysis (RCA). The ticket itself is **not** RCA-specific
> and does **not** aim at a full ontology or object graph; see `ticket.md` → Goal. Tables were
> re-laid-out as markdown; the wording is unchanged.

## Executive summary

Recommendation: reuse the knowledge server for RCA, and add a lightweight typed entity model with
schema validation. Do not start with a formal OWL ontology. Hybrid retrieval (BM25 + vectors + rank
fusion) handles runbooks, postmortems and error codes well. It fails on the questions RCA asks most
under pressure: what depends on what, who owns it, what changed nearby, and which runbook applies to
this alert.

The missing piece is not a smarter search but a shared entity identity: one canonical ID per
service, datastore, queue and team that appears both in telemetry labels and in the knowledge
documents' frontmatter. With that, an agent can go from an alert's labels to the right entity, walk
its dependencies, and retrieve only the knowledge attached to the entities in the blast radius.

Schema and constraints (JSON Schema or SHACL on frontmatter, enforced in CI) deliver most of the
benefit of an ontology at a fraction of the cost. A property graph emerges from the links you
already have. RDFS/OWL reasoning is worth adding later only if you need inference that simple rules
and graph traversal can't express. Live topology should come from telemetry (Tempo service graphs,
or Grafana Cloud's knowledge graph if you are on Cloud), not be hand-maintained.

## What RCA asks of a knowledge layer

RCA needs three kinds of knowledge, and each wants a different store. Treating them all as text to
search is the root of most gaps.

| Kind | Examples | Changes | Best represented as |
|---|---|---|---|
| Know-how | Runbooks, postmortems, design docs, error-code explanations, tribal knowledge | Weeks to months | Documents + hybrid retrieval (what you have) |
| Structural facts | Service catalog, ownership, dependencies, SLOs, datastores, queues, environments | Hours (topology) to months (ownership) | Typed entities and relations |
| Causal and procedural rules | "Pool exhaustion in X causes latency in its callers", runbook preconditions, valid versions | Months | Constraints and rules attached to entity types |

### How RCA differs from serving coding agents

- **Entry point is telemetry, not a question.** The agent starts from an alert with labels
  (`service.name=chk-api`, `k8s.namespace=prod`), not a natural-language prompt. Retrieval must
  resolve labels to entities first.
- **Freshness matters in hours.** Coding knowledge is stable between releases; topology and recent
  changes shift during the incident itself.
- **Mixed live and static context.** Every useful answer joins curated knowledge with live data from
  Mimir, Loki and Tempo.
- **Wrong answers cost more.** A stale runbook step run in production is worse than a stale code
  example. Validity, applicable versions and provenance must be explicit.
- **Latency budget is tight.** Multi-step retrieval is fine if each step is a precise lookup, not a
  broad search.

## Gap analysis: hybrid retrieval for RCA

Hybrid retrieval answers "find text like this" well; it cannot answer "follow this relationship" or
"filter by this fact". About half of typical RCA questions are of the second kind.

| RCA question | Hybrid retrieval | Why | What closes the gap |
|---|---|---|---|
| What does error ORA-01555 or E4021 mean? | Good | BM25 matches exact tokens | Nothing |
| Runbook for Kafka consumer lag? | Good | Semantic match on symptom | Structured runbook template |
| Has this happened before? | Partial | Finds similar prose, misses same entity with different wording | Entity and failure-mode tags on postmortems |
| svc=chk-api is alerting: which docs apply? | Poor | Label names rarely match document names | Canonical entity IDs + alias table |
| What depends on payments-db? | Fails | Multi-hop traversal, not similarity | Entity graph |
| Who owns checkout, what is its SLO, who is on call? | Poor | Scattered facts, needs exact lookup | Typed entity record |
| What changed in the blast radius in the last 2 h? | Fails | Temporal and topological, partly live data | Graph + change events from telemetry |
| Is this runbook valid for v4.2 on the new cluster? | Fails | Needs validity metadata and constraint check | Schema fields: applies-to, version range, review date |
| Which of 12 candidate causes is most likely? | Poor | Needs causal rules, not text | Failure-mode catalogue linked to entity types |

### Failure modes to expect if nothing is added

- **Entity confusion.** "Checkout", "chk-api", "checkout-svc" and "order frontend" retrieved as
  different things, or unrelated docs mentioning "checkout" outranking the right one.
- **Stale authority.** An outdated wiki runbook ranks highly because it is long and well written.
- **Confident hallucinated topology.** The agent infers dependencies from prose and presents them as
  fact.
- **Context flooding.** Without entity filtering, top-k fills with loosely related chunks and the
  useful one drops out.

## Options

The options are layers, not alternatives: each builds on the one before. The question is how far up
the stack to go, and when.

### Option 1: Enrich the existing retrieval

Keep the knowledge server as is and improve what goes in and how it is queried.

- Structured templates for runbooks (symptoms, preconditions, steps, verification, rollback,
  applies-to, owner, last reviewed) and postmortems (entities, failure mode, trigger, fix).
- Frontmatter tags for entities and failure modes, used as pre-filters before rank fusion.
- Query construction from alert labels plus symptom text, instead of free text only.
- Freshness and authority signals in ranking: review date, source (code vs wiki), status.

Pros: cheap, no new components, immediate gain on runbook and postmortem retrieval.
Cons: tags are free text unless enforced; no traversal; dependency and ownership questions stay
unanswered.

### Option 2: Typed entity model with schema and constraints

Define a small set of entity types and relations, give each entity a canonical ID, and validate all
knowledge against it.

- Types such as Service, Datastore, Queue, ExternalDependency, Team, SLO, Runbook, FailureMode,
  Incident, Change.
- Relations such as dependsOn, ownedBy, runsOn, mitigatedBy, exhibits, causedBy.
- Canonical IDs aligned with OpenTelemetry semantic conventions (`service.name`,
  `service.namespace`, `deployment.environment`), plus an alias table for legacy names.
- Constraints enforced in CI: JSON Schema on frontmatter, or SHACL if you want an RDF path open.
  Examples: every Runbook must reference at least one existing entity; every Service must have an
  owner; applies-to version ranges must parse.
- New MCP tools beside search: `resolve_entity(labels)`, `get_entity(id)`,
  `neighbors(id, relation, depth)`, `knowledge_for(entity, symptom)`.

Pros: fixes entity confusion, makes ownership and validity exact, keeps documents as the source of
truth, fits a markdown + frontmatter + links format naturally.
Cons: needs a schema owner and governance; legacy content must be tagged (agents can draft tags,
humans approve).

### Option 3: Knowledge graph (property graph)

Materialise entities and relations into a graph and merge in live topology from telemetry.

- Curated edges come from Option 2 frontmatter; runtime edges come from Tempo service graphs or, on
  Grafana Cloud, the knowledge graph (formerly Asserts), which discovers services, pods and their
  relationships from existing telemetry and offers an RCA workbench.
- Graph-augmented retrieval: traverse from the alerting entity to its blast radius, then run hybrid
  search restricted to those entities. Research on graph-augmented LLM agents for RCA (e.g. GALA,
  PRAXIS) uses exactly this pattern of service-dependency traversal plus evidence retrieval.
- Store: a graph database (Neo4j, Memgraph), Postgres with Apache AGE, or simply an in-memory graph
  rebuilt from the documents if it stays small.

Pros: answers dependency, blast-radius and "what changed nearby" questions; enables ranking of
candidate causes by topology.
Cons: another store to run and keep in sync; reconciling curated and discovered edges is real work;
LLM-extracted graphs from prose tend to be noisy and should not be trusted as topology.

### Option 4: Formal ontology (RDFS/OWL) with a reasoner

Model the domain in RDF, define classes and properties in OWL, and use a reasoner plus SPARQL.

- Gains: inferred facts (transitive dependsOn, subclass reasoning such as "a PostgresCluster is a
  Datastore"), interoperability with standard vocabularies, a path toward expert-system style rules.
- Caveat: OWL uses an open-world assumption, so a missing owner is "unknown", not a violation.
  Operational validation needs closed-world checks, which is SHACL's job, not OWL's.

Pros: most expressive; formal semantics; strong for cross-organisation or regulated knowledge
sharing.
Cons: steep skills curve, slow iteration, reasoner performance at scale, and most RCA inference
(transitivity, type hierarchy) is a few lines of graph query anyway.

### Option 5: Buy the operational graph

On Grafana Cloud, the knowledge graph covers live entities, relationships, SLO-linked RCA and
Assistant-driven hypotheses with little setup. It does not hold your proprietary domain knowledge,
so it complements the knowledge server rather than replacing it. Not available on self-hosted LGTM.

## Comparison

Options 1 and 2 cover most RCA questions at low cost; Option 3 adds blast-radius reasoning; Option 4
adds expressiveness few RCA use cases need. Ratings are qualitative.

| Criterion | 1 Enrich retrieval | 2 Typed schema | 3 Property graph | 4 OWL ontology | 5 Grafana KG |
|---|---|---|---|---|---|
| Runbook / postmortem retrieval | Strong | Strong | Strong | Strong | None |
| Alert label to knowledge | Weak | Strong | Strong | Strong | Strong (live entities only) |
| Ownership, SLO, validity lookups | Weak | Strong | Strong | Strong | Partial |
| Dependencies and blast radius | None | Static, 1 hop | Strong | Strong | Strong (live) |
| Causal rules and inference | None | Simple rules | Queries | Strongest | Built-in patterns |
| Data quality enforcement | None | Strong (closed-world) | Inherits from 2 | Needs SHACL too | Vendor-managed |
| New infrastructure | None | Validator + MCP tools | Graph store + sync | Triple store + reasoner | SaaS (Cloud only) |
| Skills needed | Existing team | Existing team | Graph modelling | Ontology engineering | Existing team |
| Time to value | Weeks | 1 to 2 months | 2 to 4 months | 6 months+ | Weeks |
| Reversibility | High | High | Medium | Low | Medium (lock-in) |

## Recommended target architecture

Go with Options 1 and 2 now and grow into Option 3; keep Option 4 as a later, evidence-based
decision. The new component is small: an entity registry that the knowledge server and telemetry
both point to.

The agent resolves alert labels to an entity, walks its neighbours in the registry, searches the
knowledge server only for those entities, and checks live telemetry for what changed.

### Design choices

- **Documents stay the source of truth.** Entities and relations are declared in frontmatter and
  links, validated in CI, and compiled into the registry. No hand-edited graph database.
- **Two edge sources, labelled by provenance.** Curated edges (intent) from documents; observed
  edges (reality) from Tempo or Grafana's knowledge graph.
- **Closed-world validation first.** JSON Schema or SHACL catches missing owners and dangling
  references; OWL inference only if a concrete question needs it.
- **Retrieval order: resolve, traverse, then search.** Entity filtering before rank fusion is the
  single biggest precision gain for RCA.
- **Same MCP interface for coding and ops agents.** One knowledge server, with RCA-specific tools
  added rather than a second system.

## Roadmap

Each step is useful on its own, so the work can stop at any point without waste. Durations are
indicative and can run in parallel with the anomaly-detection roadmap.

1. **Entity vocabulary (weeks 0 to 4).** Agree on 8 to 12 entity types and their relations; adopt
   OTel resource attributes as canonical IDs; build the alias table from existing labels. This is
   shared with the anomaly-detection project's labelling work, so do it once.
2. **Schema and validation (weeks 2 to 8).** JSON Schema (or SHACL) for frontmatter; CI fails on
   unknown entities or missing owners; runbook and postmortem templates. Use agents to propose tags
   for legacy content, humans to approve.
3. **RCA tools on the knowledge server (weeks 6 to 10).** `resolve_entity`, `get_entity`,
   `knowledge_for(entity, symptom)` with entity pre-filtering before rank fusion.
4. **Graph and live topology (months 3 to 5).** Materialise the curated graph; merge runtime edges
   from Tempo service graphs or Grafana's knowledge graph; add neighbors and blast-radius tools.
5. **Evaluate, then decide on ontology (month 6).** Replay past incidents; measure whether the right
   runbook and root-cause entity were retrieved. Add RDFS/OWL only for inference the graph cannot
   express.

## Risks

- **Schema sprawl.** Too many types too early stalls adoption. Start small; add types only when a
  real question needs them.
- **Two truths for topology.** Curated dependsOn edges will disagree with observed traffic. Treat
  observed edges as authoritative for runtime, curated ones for intent, and surface the diff as a
  finding.
- **Tag rot.** Entity renames break links silently unless the validator runs on every change and the
  alias table is maintained.
- **Over-trusting extracted graphs.** LLM-built relations from prose are hypotheses, not facts; keep
  them labelled by provenance.

## Open questions

- [ ] Is there an existing service catalog (e.g. Backstage, CMDB) to seed entities from, or does it
      start from telemetry labels?
- [ ] Self-hosted LGTM or Grafana Cloud? Decides whether Grafana's knowledge graph can supply live
      topology.
- [ ] Should runbooks stay advisory, or will agents execute steps? Execution raises the bar for
      preconditions and constraints considerably.
- [ ] Who owns the entity schema: platform team, SRE, or architecture?
- [ ] Is there a corpus of past incidents with known root causes to evaluate retrieval against?
- [ ] Is RDF interoperability needed with other systems, or only internal agent use?

## Sources

- Grafana Cloud knowledge graph: introduction
- Grafana knowledge graph data source
- Knowledge graph SLOs and RCA workbench (Terraform docs)
- GALA: graph-augmented LLM agentic workflows for RCA (arXiv)
- PRAXIS: agentic structured graph traversal for RCA (arXiv)
- GraphRAG for production engineer agents
- Turning incident data into a knowledge graph (Rootly)
