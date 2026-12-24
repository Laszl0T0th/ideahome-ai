# IdeaHome AI Products

Sign in as a USER or ADMIN and open **AI Products** from the workspace.
The catalog lives at `/ai-products`, with product pages at `/ai-products/{id}`.
The 19-slide presentation at `/ai-products/presentation` supports arrow keys,
a slide selector, direct links such as `#slide-8`, and full screen where available.

## Catalog

The application uses the existing Spring datasource. Hibernate maps the
`demo_products` table with an identity id, name, description, price (USD),
category, stock and image_url. The existing Hibernate schema update setting
can create the table on startup. Back up existing data before changing schemas.
An encrypted legacy catalog must be migrated to plaintext separately.

For the supplied 15 sample products, set `PRODUCTS_SEED=true` for one startup
with an empty table. Run a single application instance during initialization.
Remove the variable afterward. The initializer skips any nonempty catalog.
The sample descriptions, prices and stock illustrate the demo only.

The 15 product photos, 19 slide illustrations and Alibaba Cloud logo are
bundled in `src/main/resources/static/images/`. Rebuild after changing files.
Category icons are used when photos are missing.

## Choosing a provider

Leave IntelliJ **Active profiles** empty for Ollama. Spring uses
`spring.profiles.default=ollama` when no profile is active. Explicit settings,
including an inherited `SPRING_PROFILES_ACTIVE`, take precedence. If your shell
sets this variable, clear it in the IntelliJ run configuration. Keep the
existing database, login and catalog settings.

Sign in as ADMIN and open **AI Research → AI provider**. Selecting a local
service switches immediately. For Alibaba Cloud, confirm the data transfer
and click **Apply provider**. The choice applies to every user of this Java
instance until restart. Other Spring settings keep their startup values.

The switch checks the configured Ollama model against the local list or sends
a synthetic question to the local nanochat classifier. Alibaba Cloud is
selectable only with valid cloud configuration and an explicit confirmation.
Cloud credentials are not tested with a live request. There is no automatic
fallback to a different provider.

After a provider change, reload open catalog pages. New requests start a
separate conversation. Earlier turns and product references are never passed
to the next provider. In-flight requests finish on their original provider.
API clients should send the `scope` from `GET /api/ai/status` as the
`X-Provider-Scope` header on chat POSTs. A stale scope returns HTTP 412.
After switching to cloud at runtime the current scope is required.

| SPRING_PROFILES_ACTIVE | Server | Purpose |
| --- | --- | --- |
| local-ai | None | Deterministic catalog fixture |
| Leave empty or set `ollama` | 127.0.0.1:11434 | Local Qwen chat with history and selected facts |
| nanochat | 127.0.0.1:11435 | Experimental Hungarian price and stock classification |
| cloud | DashScope HTTPS endpoint | Alibaba Cloud with configured credentials |

Java starts the selected local server directly from `../ai-research`.
Set `APP_RESEARCH_HOME` to the absolute workspace path if the Java working
directory differs. The startup profile counts as the initial selection.
Choose `local-ai` at startup to wait for an admin selection before starting
any local model. No terminal or start script is needed.

On a switch, Java waits for the new listener and checks the provider before
changing the selection. If startup fails the previous provider stays active.
See `ollama.log` or `serve.log` under the research workspace and use
**Apply provider** to retry. The previous managed server stops after its
pending replies. Selecting offline or cloud stops both managed servers.
Normal Spring shutdown also stops managed processes. An existing external
server is reused and left running. Its status is shown in the dashboard.

The default is `qwen2.5:3b`. Set `APP_OLLAMA_MODEL=qwen2.5:1.5b` for the
smaller model. The native chat request uses 4096 context tokens, up to 500
generated tokens and a 90 second read timeout. Set `APP_OLLAMA_PORT` if needed.
The first CUDA request can take longer than subsequent requests.

With Ollama selected, sign in as ADMIN, open **AI Research** and
choose **Local Ollama model → Apply model**. The list includes installed local
models that advertise the completion capability in `/api/tags`. Reload the page
after installing a model. The server rechecks availability before switching.
No download or warm-up runs on selection. All users of this application instance
share the choice until restart. In-flight requests retain their model and chat
history is preserved. Switching Spring profiles still requires a restart.

The experimental nanochat provider requires the sibling research checkout
and its trained intent.pt. The app launches its Python interpreter in CPU mode.
The model receives only the latest question and predicts price, stock or other.
Java formats current values from the selected products. This exercise uses
synthetic training examples and supports a narrow set of Hungarian phrases.

Run the optional live checks from the Java project. They start their own servers when needed.

```bash
mvn -Dtest=OllamaAIProviderTest,OllamaCatalogChatTest -Dollama.smoke=true test
mvn -Dtest=NanochatAIProviderTest,NanochatCatalogChatTest -Dnanochat.smoke=true test
mvn -Dtest=LocalModelTest -Drag.smoke=true test
```

## Optional cloud Qwen integration

Choose `cloud` at startup or select Alibaba Cloud on the dashboard. Set these environment variables in the
IntelliJ run configuration or the server environment to enable chat.

| Variable | Value |
| --- | --- |
| AI_ENABLED | true |
| DASHSCOPE_BASE_URL | Your Model Studio workspace HTTPS base URL, including /compatible-mode/v1 |
| DASHSCOPE_API_KEY | A key for the corresponding workspace and region |
| DASHSCOPE_MODEL | Optional, defaults to qwen-plus |

Spring Boot 4.2 uses Spring AI 2.1 through the Maven BOM. `QwenConfiguration`
creates a `ChatClient` backed by `OpenAiChatModel` for DashScope's
OpenAI-compatible endpoint only when chat is enabled, the key is present
and the base URL uses HTTPS with a path. Omit credentials, query parameters
and fragments from the URL. Invalid endpoints, keys containing spaces or
control characters, and timeouts outside 1–2,147,483,647 milliseconds
leave chat offline. The default timeout is 20 seconds (`app.ai.timeout`).
Each request allows up to 500 output tokens. SDK retries are disabled.
Product selection, session history and limits remain in the application.

The server adds `/chat/completions` to the base URL. Keep the key out of
source control. Check the [Alibaba Cloud endpoint guide](https://www.alibabacloud.com/help/en/model-studio/compatibility-of-openai-with-dashscope)
for your region. Restart after changing environment variables. A configured
status does not confirm valid credentials. Cloud requests may incur charges.

The server sends the current message, recent turns and selected product facts
to the configured endpoint. It keeps at most 4,000 characters of complete
turns in the HTTP session. Clearing the chat removes local history and product
references. It does not reset the session rate limit or delete provider logs.
The default is 12 requests per minute per session and one in-flight request.
The search ranks whole words from the catalog and recognizes category
synonyms. Product matches require 15 points. Explicit name matches and
category intent receive extra weight. Mismatched categories lose points.
Price filters and follow-up references can also retrieve products. Adjust
`app.ai.max-products` to change the default shortlist of two. Optional [hybrid retrieval](RAG.md) can also rank candidates using local
multilingual embeddings. Exact names, price rules and references to previous
products keep their deterministic ordering.
Keyword filtering is heuristic. Confirm recommendations against product pages.

## API

All endpoints require a signed-in USER or ADMIN. POST and DELETE require
Spring Security's CSRF token. The supplied chat client sends the token header.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | /api/ai/status | Configuration state, model and provider scope |
| POST | /api/ai/chat | JSON body `{"message":"Compare thermostats"}`, up to 1,000 characters |
| GET | /api/ai/chat/history | Recent successful turns for this session |
| DELETE | /api/ai/chat/history | Clear local conversation |

Run `mvn verify` with Java 25. Integration tests use in-memory H2 and test
providers. The Qwen adapter tests bind a temporary HTTP server to
`127.0.0.1` and exercise the Spring AI client. No cloud key or live catalog is required.

## AI Research Dashboard

Sign in with the ADMIN role. Open the product catalog and choose **AI Research**,
or go to `/admin/research`. Only admins can view the dashboard, read hardware and experiment data,
or change the provider and model. Both settings use CSRF-protected POST
requests to `/admin/research/provider` and `/admin/research/model` respectively.

### Token usage

The dashboard polls once per second while the tab is visible. **Last 60 seconds**
shows the rolling minute. **All time** starts with the first recorded event and
survives application restarts. The stacked bars show tokens recorded each second.
The share bar and table compare models across the entire recording period.
Choose an activity to filter the chart, counters and table together.

| Activity | Measurement |
| --- | --- |
| Chat | Ollama prompt and generation counts, Alibaba Cloud prompt and completion usage, or the Nanochat classifier input |
| Playground | Input tokens for each checkpoint tested, counted separately |
| Training | Non-padding tokens in each completed batch, including repeated examples and the final six checks |
| Embedding | E5 attention-mask tokens for searches and indexing, excluding cached vectors |
| Benchmark | Local Ollama calls made by `compare.py`, including warm-up questions |

Chat usage becomes available when the provider returns. Each newly received chat
answer with usage metadata shows its own input and output counts. Chat input can
include instructions, conversation history and catalog context. Older replies
loaded from chat history have no associated usage display. Offline test replies,
guard rejections and server health checks do not count as chat completions.
An asterisk flags incomplete provider metadata. Missing counts are never estimated.

Nanochat counts each retained word and the final classification position.
A classification produces no generated text tokens. Training updates arrive
in groups about twice per second. A completed run moves to its saved checkpoint
version. Failed or cancelled runs keep the temporary run label. The dashboard
combines model-specific token units, so these totals are operational metrics
and cannot be used as a cloud invoice.

Spring creates `ai_token_usage` on the configured database. Events contain
identifiers, a timestamp, a model label, activity and counts. The table stores
no prompts, responses or user identifiers. Totals cover all users of this
application. The application does not infer historical usage from old reports
or observe independent API calls outside these integrations.

### Monitor hardware

The page updates every three seconds while it is visible. The browser tab keeps
the last 30 readings. Click **Pause hardware** to freeze the hardware charts. Training continues.

CPU and RAM readings come from the computer that runs Java. RAM usage is total
memory minus free memory, so it can include cached data. On Linux, the app runs
`/usr/bin/nvidia-smi` to read data from NVIDIA GPU 0. If it cannot get a reading,
the dashboard marks it as unavailable.

To check whether Java can access the GPU, run
`mvn -Dtest=ResearchControllerTest -Dresearch.gpu=true test`.

### Compare models

After a warm-up, each model answers five price questions in Hungarian.
Choose a measure to compare the results.

* **Latency** shows how long the model took to reply.
* **Decode throughput** shows how many tokens the model produced per second.
  The calculation uses the total token count and the total time spent decoding.
* **Exact format** shows the percentage of replies that contain only the requested price digits.

Open **Individual samples** to see the response time and length of each reply.

### Dataset Manager

Open **AI Research → Dataset Manager** as an administrator. The application
creates the MySQL table `training_examples` on startup and seeds an empty
table with 105 Hungarian questions. Each row contains a dataset version,
example number, question, intent label and creation time.

Search or filter the examples, edit a question or label, add or remove rows,
then click **Save new version**. Each version stores a complete copy. Removing
an example from a draft leaves earlier versions intact. To restore an older
version, load it and save it as a new version. Reloading the page loses unsaved
edits. Export a JSONL copy first if another administrator saved changes.

Use **Import or export examples** to append to or replace the draft. Files must
use UTF-8, one example per line, up to 1 MiB. Supported formats include

* CSV with the header `question,label` and rows like `"Mennyi a lámpa ára?",price`.
* JSONL with objects like `{"question":"Van még lámpa?","label":"stock"}`.
* TXT with a question, a tab character and its label.

The classifier accepts 3–512 unique questions with 1–15 words and
up to 512 characters each. Include at least one example per label (`price`,
`stock`, `other`). Keep the six evaluation questions separate from training.
Only import data suitable for permanent storage in the version history.

### Train the Nanochat intent classifier

Open **Training Configuration** and expand **Model architecture** for the
Transformer settings. Click **Start training** to train from scratch.
**Reset defaults** restores the original settings. **Use last run settings**
copies the configuration from the last completed report if available.
It uses the latest saved dataset, even if the original run used another version.

| Form field | Default | Allowed values |
| --- | --- | --- |
| `steps` | 100 | 10–2,000 optimizer updates |
| `learningRate` | 0.002 | 0.00001–0.01 for AdamW |
| `batchSize` | 0 | 0–512, with 0 selecting the full dataset |
| `seed` | 42 | 0–2,147,483,647 |
| `device` | cuda | cuda or cpu |
| `precision` | float32 | float32 or bfloat16 on a compatible CUDA GPU |
| `layers` | 2 | 1–4 |
| `heads` | 2 | 1, 2, 4 or 8 |
| `embedding` | 128 | 64, 128 or 256 |
| `context` | 16 | 8, 12 or 16 positions including the final classification token |

Java snapshots the latest saved MySQL dataset for the [Python worker](research/README.md).
A batch at least as large as the dataset uses every example. Smaller batches
use a new random order each pass and keep the final partial batch. For example,
105 examples with a batch size of 32 take four steps per pass. The chart shows
the current batch loss, so smaller batches can produce more variation.
Context 8 keeps the first seven words of each question during training and inference.

The checkpoint and report record the dataset version and settings. Edits during
a run apply to future runs. The current chat provider stays active. Training
uses only the selected classifier examples and leaves Qwen unchanged.

Follow the step count, elapsed time, progress and loss curve. Reopening the
dashboard reconnects to the current job. One job can run per Java instance.
**Stop training** discards the unfinished run. If the worker fails, check
`training.log` in the research workspace and the Java log.

### Model Manager

Give each experiment a **Model name** of up to 64 characters. A successful run
creates a numbered version in `model-versions/vN/` inside the research workspace.
Each directory holds the weights, metadata and the full training report.
The loss chart shows the latest run, which may differ from the active model.
The six synthetic checks help spot errors but do not establish real-world accuracy.

1. Open **Model Manager** and select a version. Review its dataset version,
   final loss, checks, configuration and disk usage.
2. Choose **Copy to training form** to reuse its settings with the latest
   saved dataset. New runs always start from scratch.
3. Choose **Activate** and **Confirm activation** to install a checkpoint
   as `intent.pt`. To undo a change, activate an earlier version.

Activation leaves the selected provider unchanged. A managed Nanochat server
restarts and handles a test question before accepting new chats. If startup
fails, Java restores the previous file and tries to start it again. Reload open
Nanochat pages after switching. An external Nanochat listener or a pending
Nanochat reply blocks activation. Refresh results and retry when the port is
available or the reply has finished.

At startup Java archives existing `intent.previous.pt` and `intent.pt` files
once per distinct checksum. Imported versions lack a linked report. Keep
the workspace private and back up the entire directory. Versions remain on
disk indefinitely, so monitor free space and use one writer per workspace.

### Model Playground

Open **AI Research → Model Playground** or choose **Try in Playground** in
Model Manager. Select one saved classifier as **Model A**. Choose another
version for **Model B**, or select **No comparison** to test just one.
Enter a Hungarian product question or choose a sample, then click
**Run comparison** or **Test question**.

The cards show the predicted intent and all three softmax scores. Each model
uses its own saved vocabulary and context. Unknown words share a single token.
Words beyond the context limit are omitted. A high score is not an accuracy
estimate. Check the unknown and omitted word counts when interpreting results.

Java verifies each archived checkpoint and sends the question to a short-lived
local CPU worker over standard input. The worker uses FP32 and exits after the
request. It does not contact the selected chat provider, activate weights,
save a conversation or add training examples. One comparison can run at a time
per application instance, with a 30-second worker timeout.

### Experiment Tracking

Open **AI Research → Experiment Tracking**. Filter by outcome and choose **Run A**
and optionally **Run B**. The newest runs appear first. The solid green line
represents A and the dashed blue line represents B. Both use the same step
and loss axes. Move the slider to read exact steps. A shorter run ends at its
last recorded step. Disable **Log scale** to compare absolute differences.

The table shows the dataset and checkpoint versions, configuration, loss,
elapsed time, parameter count, peak GPU allocation and synthetic check results.
The six questions are a smoke test. Compare like datasets and batch sizes
before interpreting loss differences. **Use A settings** or **Use B settings**
copies the name and settings to the training form. Starting a new run uses the
latest saved dataset.

The application creates `training_runs` in the configured MySQL database.
Each finished dashboard worker records one row, including any partial losses
for failed or cancelled runs. A run stopped by abrupt process termination may
have no history. The elapsed time includes worker startup and evaluation.
CPU runs have no GPU measurement. Missing data appears as a dash.

On startup the application imports available archived training reports and the
latest local `training.json`. Older reports without a run ID are identified by
their recorded timestamp. Reports without linked checkpoint metadata have no
model version. The built-in example chart is excluded. Prior runs without a
saved report cannot be reconstructed.

### Research endpoints

Only ADMIN users can use these endpoints. POST requests require a CSRF token.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/admin/research/tokens` | All-time totals and the last 60 one-second buckets by model and activity |
| GET | `/admin/research/dataset` | Load the latest snapshot or specify a numeric `version` |
| POST | `/admin/research/dataset` | Save JSON with the current `version` and an array of `examples` |
| POST | `/admin/research/models/playground` | Classify JSON such as `{"question":"Van még kamera készleten?","versions":[1,2]}` with 1–2 distinct versions and up to 512 characters |
| GET | `/admin/research/experiments` | List run summaries, newest first |
| GET | `/admin/research/experiments/{id}/losses` | Read the recorded step losses for one run UUID |
| GET | `/admin/research/models` | List versions and the active version number (0 if none) |
| POST | `/admin/research/models/{version}/activate` | Activate a version with the current version number in `expected` |
| POST | `/admin/research/training` | Start with `name`, configuration fields and optional expected dataset `version` |
| GET | `/admin/research/training` | Read the job ID, state, elapsed milliseconds and loss samples |
| POST | `/admin/research/training/cancel` | Stop the current job by its form field `id` |

Run `mvn -Dtest=TrainingControllerTest -Dtraining.smoke=true test` to check
BF16 GPU training, CPU training, checkpoint loading and cancellation in a temporary workspace.

### Review training

Move the slider to see each training step. You can turn off the logarithmic
scale. Peak GPU memory shows the most GPU memory PyTorch allocated during training.

### Load your results

Run the [research scripts](research/README.md) and click **Refresh results**.
The server reads `training.json` and `comparison.json` separately. By default,
it looks in `../ai-research/results` relative to the Java working directory.
Set `APP_RESEARCH_DIRECTORY` to use a different folder.

If a file is missing, the dashboard shows a saved run marked **Example** for
that report. If a file exists but cannot be read, the dashboard shows an error.
Reports exclude chat messages, catalog history and access keys.
