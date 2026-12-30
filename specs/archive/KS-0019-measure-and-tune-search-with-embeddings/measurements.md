# Measurements

## Setup

- Repository: `oms-knowledge-base` at oms commit `6c0fe7c8`, folder `storyboards` left out: 276 documents.
- Embeddings: `baai/bge-m3` through OpenRouter, `data_collection: deny`.
- Queries: [oms-queries.yaml](oms-queries.yaml), 52 golden and 30 everyday, written and fixed before the
  first run. SHA-256 `6fea9fb02fa69807b614ea10d981fae6dc2ae828f9297503dc13deab2c846dc9`.
- 20 sections per query; a document ranks by its best section; recall and MRR look at the first five
  documents.
- Command, from `kb-server/`:

  ```bash
  ./gradlew test --tests '*RetrievalEvalTest' \
    -Pkb.eval.repository=oms-knowledge-base=<oms>/oms-knowledge-base \
    -Pkb.eval.golden=<this folder>/oms-queries.yaml \
    -Pkb.eval.search-exclude=storyboards -Pkb.eval.embeddings=openrouter
  ```

## Baseline

1470 sections, all with a vector.

| Set | Mode | recall@5 | MRR |
|---|---|---|---|
| golden | keyword | 1.000 | 0.897 |
| golden | semantic | 0.962 | 0.797 |
| golden | hybrid | 1.000 | 0.899 |
| everyday | keyword | 0.333 | 0.212 |
| everyday | semantic | 0.700 | 0.471 |
| everyday | hybrid | 0.700 | 0.476 |

## Experiment (a): page title and heading path in the embedded text

The titles above a section's own heading were put in front of the text sent to the provider, for example
`<page title> > <parent heading>`; titles the text already starts with were not repeated. 918 of 1470 sections
got another vector. Keyword search does not use this text and did not change.

| Set | Mode | recall@5 | MRR | MRR change |
|---|---|---|---|---|
| golden | keyword | 1.000 | 0.897 | 0 |
| golden | semantic | 0.942 | 0.825 | +0.028 |
| golden | hybrid | 1.000 | 0.873 | **−0.026** |
| everyday | keyword | 0.333 | 0.212 | 0 |
| everyday | semantic | 0.733 | 0.498 | +0.028 |
| everyday | hybrid | 0.767 | 0.510 | +0.034 |

| Rule | Result |
|---|---|
| 1. Hybrid MRR, everyday: at least +0.02 | +0.034, met |
| 2. Hybrid recall@5 does not fall on either set | 1.000 → 1.000 and 0.700 → 0.767, met |
| 2. Hybrid MRR, golden: falls by at most 0.01 | −0.026, **not met** |
| 3. Keyword recall@5 does not fall, sample floors hold | met |

Decision: **removed**. It helps everyday questions and costs more on the golden queries than allowed.

Changed queries (rank of the first expected document):

| Set | Mode | Query | Baseline | (a) |
|---|---|---|---|---|
| golden | semantic | execution bust workflow | 3 | 1 |
| golden | semantic | which rules does the knowledge base checker enforce | 1 | 2 |
| golden | semantic | what happens when the same command is delivered twice | 2 | 1 |
| golden | semantic | in which order are rows locked when a market order changes its client order | 2 | 1 |
| golden | semantic | which exceptions are retried and which go to the dead letter topic | 5 | miss |
| golden | semantic | limits on order size and exposure of an account | 2 | 1 |
| golden | hybrid | order state transitions and lifecycle | 1 | 2 |
| golden | hybrid | retry with backoff and circuit breaker | 2 | 3 |
| golden | hybrid | which exceptions are retried and which go to the dead letter topic | 1 | 3 |
| everyday | semantic | how much is still left to buy after part of it went through | miss | 5 |
| everyday | semantic | I want to pay a different price for something I already sent | 3 | 2 |
| everyday | semantic | the price feed is down, can we still trade | 1 | 2 |
| everyday | semantic | the same request arrives twice because the network hiccuped | 3 | 2 |
| everyday | semantic | buy a big lot once and split it fairly over several customers | 4 | 3 |
| everyday | semantic | break a large purchase into smaller bites | 5 | 4 |
| everyday | semantic | what do all these abbreviations mean | 3 | 1 |
| everyday | hybrid | how do people log on and what are they allowed to do | miss | 3 |
| everyday | hybrid | break a large purchase into smaller bites | 2 | 1 |
| everyday | hybrid | tell the accounting department about finished deals | miss | 5 |

## Experiment (b): names and id in the indexed metadata

A line `Names: …` and a line `Id: …` were added to each page's metadata section, on top of the baseline,
since (a) was removed. 172 sections got another text and vector.

| Set | Mode | recall@5 | MRR | MRR change |
|---|---|---|---|---|
| golden | keyword | 1.000 | 0.897 | 0 |
| golden | semantic | 0.962 | 0.797 | 0 |
| golden | hybrid | 1.000 | 0.896 | −0.003 |
| everyday | keyword | 0.333 | 0.212 | 0 |
| everyday | semantic | 0.667 | 0.464 | −0.007 |
| everyday | hybrid | 0.700 | 0.476 | 0 |

| Rule | Result |
|---|---|
| 1. Hybrid MRR, everyday: at least +0.02 | 0, **not met** |
| 2. Hybrid recall@5 does not fall on either set | unchanged, met |
| 2. Hybrid MRR, golden: falls by at most 0.01 | −0.003, met |
| 3. Keyword recall@5 does not fall, sample floors hold | met |

Decision: **removed**.

Limit of this result: no page of this repository has a `names` key, so only the id was measured. Neither
query set asks for a page by its id. `relatedTo` finds a page by its names and id as before.

Changed queries (rank of the first expected document):

| Set | Mode | Query | Baseline | (b) |
|---|---|---|---|---|
| golden | hybrid | retry with backoff and circuit breaker | 2 | 3 |
| everyday | semantic | break a large purchase into smaller bites | 5 | miss |

## Result

Both experiments were removed, so the search of this version ranks as in the baseline. Hybrid search
finds an expected page for 70 % of the everyday questions, keyword search for 33 %.

Repeated with the final code after the reviews: all 246 ranks (82 queries, three modes) are the same as in
the baseline.
