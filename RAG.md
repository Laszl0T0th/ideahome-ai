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
It needs no access to the evaluation tables. Use one writer when running replicas.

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
* Reciprocal rank fusion adds 0.60 / (10 + keyword rank) and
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
the index or Qwen. Each semantic query has one target. Comparison and follow-up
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
