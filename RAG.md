# Local multilingual retrieval

Chat supports optional retrieval-augmented generation over the product catalog.
The browser catalog filter stays local to the page. The employee directory,
accounts and session history never enter the embedding index. The configured
Qwen service still receives the question, recent turns and selected product facts.

```mermaid
flowchart LR
  DB[(MySQL products)] --> Rules[Categories, prices and references]
  Rules --> K[Keyword ranking]
  Rules --> S[Cosine search in Java]
  DB --> I[Local ONNX indexing]
  I --> V[(MySQL embeddings)]
  V --> S
  E[Local query embedding] --> S
  S --> F[Weighted rank fusion]
  K --> F
  F --> C[Balanced selection with current facts]
  C --> Q[Qwen via Spring AI]
```

When retrieval is enabled, the initial schema check and ONNX session creation
run during application startup. This can add startup latency. Catalog refresh
still runs in the background. If the schema or model is missing, keyword
search remains available and the worker retries after 60 seconds.

## Set up a local profile

Use the existing Java 25 setup and a MySQL 8.0.46 development schema with
`demo_products` already populated. Back up the schema first. Run each SQL file
once, in order, in that schema. The application never runs these scripts on boot.

1. [001-rag.sql](db/001-rag.sql) creates the index storage and evaluation schema.
2. [002-demo-evaluation.sql](db/002-demo-evaluation.sql) loads 185 demo cases.
3. [003-evaluation-products.sql](db/003-evaluation-products.sql) maps the shared
   demo image paths to stable labels for both the English and German catalogs.

The second and third scripts are only needed for evaluation. The runtime needs
SELECT on the embedding table and INSERT/UPDATE for the indexing instance.
The chat path needs no access to the evaluation tables. Use one writer when running replicas.

Download the two files from the pinned [E5 Small revision](https://huggingface.co/intfloat/multilingual-e5-small/tree/614241f622f53c4eeff9890bdc4f31cfecc418b3/onnx).
From the repository root on Linux run

```bash
mkdir -p models/e5
base=https://huggingface.co/intfloat/multilingual-e5-small/resolve/614241f622f53c4eeff9890bdc4f31cfecc418b3/onnx
curl -fL "$base/model.onnx" -o models/e5/model.onnx
curl -fL "$base/tokenizer.json" -o models/e5/tokenizer.json
sha256sum -c db/e5-small.sha256
```

Set these environment variables alongside the [Qwen configuration](AI_PRODUCTS.md)
and restart the application. Both flags default to false.

```bash
export RAG_ENABLED=true
export RAG_INDEXING_ENABLED=true
export EMBEDDING_MODEL=intfloat/multilingual-e5-small
export EMBEDDING_MODEL_PATH=models/e5
export EMBEDDING_DIMENSIONS=384
export RAG_THRESHOLD=0.81
```

Use a trusted local directory. No model is downloaded by the application.
On Java 25 the native libraries can emit a warning. Use
`--enable-native-access=ALL-UNNAMED` only with trusted dependencies.

## Model switch and rollback

Choose a local ONNX encoder with 64-bit input IDs and attention masks, optional
token type IDs, and a first float output shaped [batch, tokens, dimensions].
The adapter uses masked mean pooling, L2 normalization and up to 512 tokens.
The query and passage prefixes are configurable through `app.rag.query-prefix`
and `app.rag.passage-prefix`. Preserve trailing spaces in the E5 prefixes.
Models requiring CLS pooling, custom tokenization or different tensors need
a different adapter. The storage format supports 1 through 8192 dimensions.

The [E5 Base revision](https://huggingface.co/intfloat/multilingual-e5-base/tree/d128750597153bb5987e10b1c3493a34e5a4502a/onnx)
uses the same two filenames. Put them in models/e5-base and verify with
`sha256sum -c db/e5-base.sha256`. Set the following variables

```bash
export EMBEDDING_MODEL=intfloat/multilingual-e5-base
export EMBEDDING_MODEL_PATH=models/e5-base
export EMBEDDING_DIMENSIONS=768
export RAG_THRESHOLD=0.78
```

Calibrate the similarity threshold separately for each model and catalog.
Restart with indexing enabled. The model name, artifact and preprocessing
fingerprint, dimensions and product ID identify a vector. Old profiles remain
available for rollback. Restore the previous settings and restart to switch back.
Set `RAG_ENABLED=false` and restart to use keyword retrieval alone.

## Design decisions

* MySQL 8.0 lacks a native vector type. Store little-endian float32 BLOBs
  with a database length check. A 384-dimensional vector needs 1536 bytes.
  Spring JDBC keeps the optional schema separate from Hibernate schema updates.
* The Spring AI EmbeddingModel adapter runs locally. The refresh worker checks
  the catalog every 60 seconds after startup. A content digest covers name,
  category and description. Price and stock come from current product DTOs.
  Expired or invalid entries do not contribute scores.
* A bounded inference queue and a three-second deadline protect chat.
  Inference failures pause semantic requests for 30 seconds. Startup or refresh
  failures leave keyword retrieval available. Qwen availability is independent.
* By default, reciprocal rank fusion adds 0.60 / (10 + keyword rank) and
  0.40 / (10 + semantic rank), starting at rank one. Missing ranks contribute
  zero. The semantic list is limited to 20 candidates. Explicit prices, exact
  names and session references bypass inference. Category balancing happens
  before the final limit of two.
* Full catalog reads and exact vector scans cost O(products × dimensions)
  per semantic query. The refresh worker also loads a complete snapshot.
  Benchmark larger catalogs before increasing traffic or replica count.
  Push structured filters into SQL and page the refresh if memory becomes limiting.

## Reproduce the evaluation

The default `mvn verify` runs the offline regressions. GitHub Actions adds
`-Drag.mysql=true` for an isolated MySQL 8.0.46 Testcontainers migration,
dimension and cascade check. Run `mvn test -Dtest=LocalModelTest -Drag.smoke=true`
for a local three-language smoke test.

The optional evaluation runner reads the existing SPRING_DATASOURCE_URL,
SPRING_DATASOURCE_USERNAME and SPRING_DATASOURCE_PASSWORD environment variables.
Use the matching 15-product demo catalog. The default evaluation is read-only.
Add `-Drag.index=true` to populate or refresh only product_embeddings.
The runner uses Maven properties independently of the application settings.

```bash
mvn test -Dtest=CatalogEvaluationTest -Drag.evaluate=true -Drag.split=development
mvn test -Dtest=CatalogEvaluationTest -Drag.evaluate=true -Drag.split=test
mvn test -Dtest=CatalogEvaluationTest -Drag.evaluate=true -Drag.split=test \
  -Drag.model=intfloat/multilingual-e5-base -Drag.directory=models/e5-base \
  -Drag.dimensions=768 -Drag.threshold=0.78
```

The SQL seed is a reproducible import. At runtime evaluation reads the questions,
prior context and expected labels from MySQL. The evaluation tables never feed
the index or Qwen. Each demo-v1 semantic query has one target. Comparison and follow-up
cases require both labels. Price checks require first place or an empty result
as specified. Negative cases require no results after the guard. The runner
asserts the deterministic scenarios and reports semantic performance separately.

### Results on the German demo catalog

The development split contains 95 cases. The held-out split contains 90 cases,
30 per language. Thresholds were chosen on the development split. The table
reports held-out counts. The raw semantic baseline always takes the nearest
two products before applying the common guard. It has no similarity cutoff
or business rules. MRR@2 averages reciprocal rank over the 45 semantic queries,
assigning zero to misses.

| Method | EN hits / 15 | DE hits / 15 | HU hits / 15 | MRR@2 | Negatives rejected / 15 |
|---|---:|---:|---:|---:|---:|
| Keywords | 5 | 3 | 0 | 0.144 | 15 |
| Small raw semantic | 10 | 12 | 8 | 0.589 | 3 |
| Small hybrid (0.81) | 10 | 10 | 3 | 0.456 | 15 |
| Base raw semantic | 14 | 14 | 11 | 0.789 | 3 |
| Base hybrid (0.78) | 10 | 12 | 4 | 0.511 | 14 |

Both hybrids and the keyword baseline passed 15/15 price, 9/9 comparison
and 6/6 follow-up cases. Raw nearest-neighbor retrieval has higher recall
but accepts unrelated requests. The absolute cutoffs suppress many valid
Hungarian matches. Further calibration needs additional independent queries.
Results are specific to the local descriptions, labels and small sample.
The English seed catalog can produce different scores. These measurements
cover retrieval only. They make no claim about generated answer quality.

## Admin RAG Dashboard

Sign in as an ADMIN and choose **RAG Dashboard** from the product catalog,
or visit [/admin/rag](http://localhost:8080/admin/rag). The read-only view
shows the latest 50 saved evaluations. It works with chat and indexing disabled.
A USER receives HTTP 403. The page never loads an encoder or calls Qwen.

![Admin dashboard showing keyword, raw cosine and hybrid results by language](docs/rag-dashboard.png)

### Save a measurement

Apply [migration 004](db/004-rag-evaluation-runs.sql) once in the same MySQL
schema. Give the dashboard SELECT access to rag_evaluation_runs. The offline
runner also needs INSERT when saving. Set the data source environment variables
as described above and use the matching local files and prebuilt index.

```bash
mvn test -Dtest=CatalogEvaluationTest -Drag.evaluate=true -Drag.split=test \
  -Drag.save=true -Drag.commit="$(git rev-parse --short HEAD)"
```

Omit the save flag for read-only evaluation. Use `-Drag.split=development` for
calibration and `-Drag.dataset=demo-v1` to select a dataset explicitly. Append
the model, directory, dimensions and threshold flags from the Base example
for a separate profile. A saved run is one atomic insert. It includes case
text, product labels, ranks and scores from the offline evaluation dataset.
Do not put real conversations in that dataset. The report captures the model
fingerprint, catalog digest and supplied code revision. It remains available
even when a deterministic quality assertion fails after measurement.

### Read a trace

Compare runs on the same catalog digest, dataset and split. Filter the case
explorer by language, question, expected or returned product and outcome.
Expand a case to inspect the raw cosine order, category eligibility, keyword
rank, semantic rank after the cutoff, combined order and final selection.
Highlighted products are expected labels. Protected routes skip semantic
ranking during chat. The evaluator still computes the raw baseline for
comparison. p95 measures local embedding and cosine scoring across all cases.

The demo-v1 Small test run on the German catalog lost nine raw hits and
gained two during hybrid retrieval. Seven losses had neither a qualifying
cosine score nor a keyword match. The other two fell outside the first two
results. All five Hungarian losses were in the first group. For example,
semantic-84 placed Garmin Venu 2 second at 0.8016, below 0.81. This motivates
a development-only calibration experiment. Production thresholds remain unchanged.

## Compare runs and simulate thresholds

Open the [admin dashboard](http://localhost:8080/admin/rag) and choose a saved
run. Run comparison requires the same dataset, split and catalog digest. It
also checks case IDs, language, scenario, question and expected labels in order.
A win means only that run passed the case. Counts include all scenarios.
Use the same evaluation code and prior context for controlled comparisons.

Select a **development** run for the threshold simulator. It replays semantic
and negative cases using the saved eligible candidates, keyword ranks and
cosine scores with the application's reciprocal rank fusion. Other routes
keep their saved selections. Snapshot replay cannot reproduce every custom
category-balancing rule or product-ID tie break. The simulator checks the
original shortlist against the saved run first and declines incompatible
baselines. Preview changes are estimates, scoped to the requested page.
They never update MySQL or the chat configuration.

The grid covers 0.70 through 0.90 in steps of 0.01. A margin of zero means
a fixed cutoff. For margins 0.005, 0.010, 0.015 and 0.020, the leading eligible
product can fall up to 0.03 below the cutoff if a runner-up exists and the
lead meets the margin. Candidates must preserve English and German hit counts
and total negative rejections on development data. Selection prioritizes
Hungarian hits, then total hits, then proximity to the original cutoff.
Both searches start with the saved rule and retain it on a tie. Manual
previews can show regressions. Expand **Changed shortlists** to inspect them.

### Reproduce the paired check

Use the MySQL environment variables for the offline runner. Save development
and test runs for each profile with matching catalog, revision and threshold.
The following command reads snapshots only and requires no model files.

```bash
mvn test -Dtest=CalibrationReplayTest -Drag.calibrate=true
```

On demo-v1 the development search retained Small at 0.81 with no margin.
For Base it selected 0.80 with a 0.01 margin. The table shows held-out counts
after freezing these choices. Each language has 15 semantic cases. There are
15 negative cases across all languages.

| Profile | EN | DE | HU | Rejected |
|---|---:|---:|---:|---:|
| Small saved and selected | 10 | 10 | 3 | 15 |
| Base saved | 10 | 12 | 4 | 14 |
| Base adaptive preview | 10 | 11 | 5 | 15 |

The Base preview lost one German hit. Small stayed below the Hungarian target
of six hits. Both live profiles retain their previous settings. Validate any
future candidate with fresh queries and the full retrieval pipeline before
changing production defaults.

## Hybrid ranking optimization

The application reads `app.rag.ranking.keyword-weight`,
`app.rag.ranking.semantic-weight` and `app.rag.ranking.rrf-k` at startup.
Weights must be positive and sum to one. The rank constant must be a positive
integer. Invalid settings fail configuration binding. To try the development
winner locally, set all three variables and restart.

```bash
export RAG_KEYWORD_WEIGHT=0.40
export RAG_SEMANTIC_WEIGHT=0.60
export RAG_RRF_K=10
```

Unset these variables and restart to restore 60/40 with k = 10. Reweighting
does not require new embeddings. A candidate below the cosine cutoff still
needs an independent keyword match or an applicable business rule.

### Experiment design

Run the evaluation commands from the project root with the existing MySQL
connection, the matching local model and a complete vector index. Keep the
cutoff fixed per model. The evaluator uses its own JVM properties, independent
of the application environment variables. Omit `-Drag.save=true` to read only.

```bash
mvn test -Dtest=CatalogEvaluationTest -Drag.evaluate=true -Drag.split=development \
  -Drag.rrfK=10 -Drag.save=true
mvn test -Dtest=CatalogEvaluationTest -Drag.evaluate=true -Drag.split=test \
  -Drag.keywordWeight=0.40 -Drag.semanticWeight=0.60 -Drag.rrfK=10 -Drag.save=true
```

For Base append the model, directory, dimension and threshold flags documented
above. On the development split the evaluator calls the same product search
service with each weight pair and shares one cosine score map per query.
It stores the resulting ordered labels and weights in the existing JSON report.
Old snapshots retain the original 60/40 defaults. Select a new development run
under **Hybrid ranking** in the dashboard and expand an individual case to
inspect its shortlists. Test runs evaluate only the supplied weights.

A candidate must preserve per-language semantic hits, overall negative
rejections and all deterministic shortlists. Selection prioritizes Hungarian
hits, then total hits, then MRR@2. Ties keep the first eligible configuration,
starting with the baseline. The experiment holds k at 10.

| Keyword / semantic | Small hits / 45 | Small MRR@2 | Base hits / 45 | Base MRR@2 |
|---|---:|---:|---:|---:|
| 60 / 40 | 22 | 0.444 | 26 | 0.544 |
| 50 / 50 | 22 | 0.456 | 27 | 0.556 |
| 40 / 60 | 23 | 0.478 | 27 | 0.589 |
| 30 / 70 | 22 | 0.467 | 27 | 0.578 |

### Held-out check on demo-v1

The development choice was 40/60 for both models. These counts use the
German demo catalog with the original cutoffs, Small 0.81 and Base 0.78.

| Model and weights | EN / 15 | DE / 15 | HU / 15 | MRR@2 | Rejected / 15 |
|---|---:|---:|---:|---:|---:|
| Small 60/40 | 10 | 10 | 3 | 0.456 | 15 |
| Small 40/60 | 10 | 11 | 3 | 0.500 | 15 |
| Base 60/40 | 10 | 12 | 4 | 0.511 | 14 |
| Base 40/60 | 10 | 13 | 4 | 0.544 | 14 |

The selected weights passed all 15 price, 9 comparison and 6 follow-up cases
for each model. The net gain was one German hit per profile. The Hungarian
target of six hits remains unmet. Keep 60/40 as the deployment default pending
independent validation. This test split was also used to check calibration,
so the numbers should be treated as descriptive regression results.

## Multilingual catalog experiment

### Dataset and setup

Use [005-demo-v2.sql](db/005-demo-v2.sql) once after migrations 001–003.
It adds 150 test-only cases to the 185 demo-v1 cases, with 30 semantic and
20 negative questions per language. Two intents per language accept more
than one product. A semantic hit requires any accepted label in the first
two results. MRR uses the first matching rank. Comparisons and follow-ups
still require every expected label. The evaluator rejects a development
split for demo-v2.
Calibration replay uses its own `-Drag.calibrationDataset=demo-v1` setting so
it can run alongside a test-only demo-v2 evaluation.

The new queries were written for this catalog and frozen before enrichment.
They include missing accents, inflections and unrelated requests with catalog
vocabulary. Translations of each intent stay together. This is a small authored
benchmark with 50 parallel intent groups. It has no exact question overlap with
demo-v1, but both sets address the same devices and some similar intents.
These are not independently collected customer queries.

Apply [006-product-search-texts.sql](db/006-product-search-texts.sql) once
**after** the 15 demo products exist. It uses their shared image paths to
associate descriptions and terms with product IDs. Review mappings before
using a different catalog. The chat service needs SELECT on product_search_texts
when enrichment is enabled. Search documents are independent of evaluation
labels and never enter the Qwen prompt. The UI, prices and stock still use
the original product records.

For local experimentation set the following variables and restart.

```bash
export RAG_ENABLED=true
export RAG_MULTILINGUAL=true
export RAG_INDEXING_ENABLED=true
```

Use one indexing instance. Read-only replicas use the same model files and
RAG_MULTILINGUAL setting with indexing disabled. Switch RAG_MULTILINGUAL to
false and restart to restore the original profile without deleting vectors.

### How it works

Each product keeps its original vector. English, German and Hungarian documents
each get a separate revision derived from the model fingerprint and locale.
Refresh reads the stored vectors, compares content hashes and only encodes
missing or changed documents on the indexing instance. A single query embedding
is compared against up to four normalized vectors per product. The maximum
cosine score enters fusion once. No language detector or translation service
is required. Missing localized documents leave the original vector available.
The runtime still falls back to keyword retrieval when inference fails.

A change to product name, category or description invalidates the translations
at refresh. After reviewing all localized fields against the new source,
update their source_hash using the same expression as migration 006.
Price or stock changes do not invalidate text. The experiment requires
45 valid localized vectors for this exact demo catalog and fails on partial
coverage. It stores profile-labelled snapshots in the dashboard when requested.

### Reproduce and inspect

Run with the MySQL environment variables described above. The first command
uses the original index. The second populates the additional vectors. Remove
`-Drag.index=true` after indexing and add `-Drag.save=true` to save a run with
migration 004. Select the matching demo-v2 runs on the dashboard and use
**False positives** to review incorrect recommendations.

```bash
mvn test -Dtest=CatalogEvaluationTest -Drag.evaluate=true -Drag.dataset=demo-v2
mvn test -Dtest=CatalogEvaluationTest -Drag.evaluate=true -Drag.dataset=demo-v2 \
  -Drag.multilingual=true -Drag.index=true
```

For Base append the Base flags in the evaluation section. The measurements
below use the same 60/40 keyword/semantic weights, k = 10 and German source
catalog. Language columns count semantic hits out of 30. The last column
counts correctly rejected negatives out of 60.

| Model | Profile | Cutoff | EN | DE | HU | MRR@2 | Rejected |
|---|---|---:|---:|---:|---:|---:|---:|
| Small | Original | 0.81 | 15 | 15 | 4 | 0.339 | 35 |
| Small | Multilingual | 0.81 | 25 | 26 | 24 | 0.783 | 20 |
| Base | Original | 0.78 | 17 | 24 | 9 | 0.500 | 37 |
| Base | Multilingual | 0.78 | 28 | 28 | 26 | 0.883 | 8 |

The maximum over four vectors improves recall but also increases exposure
to incidental matches. A follow-up exploratory Base run at 0.80, just above
the highest demo-v1 development negative score (0.7974), yielded 26/29/25
hits and 28 rejections. It reused demo-v2 after inspecting the original results.
The original profiles remain the defaults. A separate set of hard negatives
is needed for calibration before another independent release evaluation.
