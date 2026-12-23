# RAG next step — multilingual retrieval calibration

**Status** Proposed for review against main at `5db6994`. All targets below are prospective.

## Decision to make

Can the local E5 Small profile recover more relevant Hungarian products while preserving rejection quality and deterministic search? Keep E5 Small as the default. Evaluate E5 Base separately. Keep MySQL 8, local inference, Qwen, the two-product limit and keyword fallback unchanged.

The [recorded German demo catalog results](../RAG.md#results-on-the-german-demo-catalog) give the baseline. Small placed the target in the first two results on 8/15 Hungarian semantic queries before filtering and 3/15 after hybrid retrieval. The corresponding negative rejection counts across languages were 3/15 and 15/15. The difference in aggregate hits does not identify which individual queries changed or why.

## 1. Reproduce and explain each decision

Start with a test-only change in `CatalogEvaluationTest`. Run the development split from MySQL with the existing model fingerprints and record the catalog content digest, commit, model, threshold and split. Reconcile any differences with the published baseline before tuning.

For each case record the case ID, expected labels, guard decision, rule that bypassed inference, eligible IDs, lexical rank, raw cosine rank and score, threshold decision, fused rank and final IDs. Track valid abstentions separately from missing models, stale vectors and timeouts. Fail a calibration run with incomplete vector coverage. Keep this trace local to the evaluator and exclude real chat messages, credentials and user history.

Replay the same vectors through these paths, applying the same guard to each.

| Path | Question |
|---|---|
| Raw top two | Did the encoder retrieve a relevant product at all? |
| Eligible top two | Did category or session restrictions remove it? |
| Thresholded eligible results | Did the cutoff reject a relevant product? |
| Fused results before selection | Did the keyword ranking displace it? |
| Final selection | Did category balancing or the final limit change the result? |

Report paired gains and losses by language and stage. Inspect ambiguous labels before attributing an error to retrieval. For example, a heating-cost request may reasonably have more than one relevant thermostat. Preserve the original demo-v1 labels.

## 2. Compare one change at a time

1. Reproduce Small at 0.81 and Base at 0.78 with the current 60/40 reciprocal rank fusion and rank constant 10.
2. Sweep a single cutoff per model on development data. Include the existing defaults. Choose by Hungarian hit rate subject to rejection and English/German constraints. Prefer the existing setting on a tie.
3. Only if cutoff losses dominate, compare a conservative second rule for borderline queries. Require both a minimum absolute score and a clear lead over the next eligible candidate. Disable the exception for fewer than two candidates and for close comparisons. Never relax price, category or session constraints.
4. If fusion dominates instead, hold the cutoff fixed and compare the current weights with equal weights. If the raw encoder misses the target, review catalog descriptions in a separate experiment. Document changes require a new preprocessing fingerprint and reindexing.

Use the same Java decision logic in evaluation and production. Never use the evaluation language label or expected answer as a runtime input. Avoid adding language detection until there is evidence it would help short and mixed-language queries.

## 3. Validate independently in MySQL

Keep the 185 demo-v1 cases as a regression set. Add a reviewed, versioned SQL import for demo-v2 in the existing evaluation tables. Use unique version-prefixed case IDs and parameterize the evaluator's dataset version. No schema change is expected. Preserve translations and close paraphrases of the same intent in a single split.

Proposed independent test set per language: 30 semantic requests and 20 negatives, including unrelated products, ambiguous fragments and requests using catalog vocabulary outside the product domain. Include Hungarian inflections and natural compound words. Freeze the labels and candidate settings before scoring. Compare the current and proposed policies on the same cases. Report counts alongside rates and identify false recommendations individually.

## 4. Proposed release criteria

| Check | Criterion |
|---|---|
| Small demo-v1 HU semantic hits | At least 6/15, up from 3/15 |
| Small demo-v1 EN and DE | At least 10/15 in each language |
| Small demo-v1 negative rejection | 15/15, with guard-only rejections reported separately |
| Price, comparison and follow-up | All 15, 9 and 6 held-out cases respectively pass |
| Independent demo-v2 | Improve HU hits, preserve EN and DE hits and do not increase false recommendations in any language |
| Operational checks | Existing tests pass, no extra model calls, unchanged offline behavior and no more than 10% p95 regression on matched warm runs |

Measure hit rate at two, MRR at two, false recommendations and abstentions. Compare latency across five warm runs under the same hardware and load. Report the median run p95 separately for inference and total retrieval. Exclude Qwen generation. Treat small-sample gains as preliminary.

## 5. Delivery and rollback

First PR: evaluation traces, versioned cases and a paired error report. Keep production behavior unchanged. Second PR: only the smallest policy change supported by the evidence, regression tests and updated results in RAG.md. Include missing model, corrupted vectors, stale content, 384/768 isolation and deterministic overrides. Run Maven verification, Docker-backed MySQL checks and both local profiles.

Keep the existing policy available during rollout. Restore the original threshold and weights if a gate fails. Threshold and rank changes reuse stored vectors. If no candidate satisfies the criteria, publish the findings and keep the current production behavior.
