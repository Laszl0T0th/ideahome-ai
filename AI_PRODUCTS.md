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

### Monitor hardware

The page updates every three seconds while it is visible. The browser tab keeps
the last 30 readings. Click **Pause** to freeze the chart.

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
