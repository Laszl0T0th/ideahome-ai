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

## Local providers

Select one Spring profile in IntelliJ and restart the application. The normal
database, login and catalog setup still applies. Local profiles do not use
DashScope credentials or fall back to cloud chat. The status endpoint reports
configuration only. Test the model separately to verify availability.

| SPRING_PROFILES_ACTIVE | Server | Purpose |
| --- | --- | --- |
| local-ai | None | Deterministic catalog fixture |
| ollama | 127.0.0.1:11434 | Local Qwen chat with history and selected facts |
| nanochat | 127.0.0.1:11435 | Experimental Hungarian price / stock classification |

Start both local servers from the Java project with
`(cd ../ai-research && ./start-local.sh)`. Stop them with Ctrl+C.
See the sibling research README for training and benchmark commands.
To start only Ollama, use the following commands instead.

```bash
cd ../ai-research
OLLAMA_HOST=127.0.0.1:11434 OLLAMA_NO_CLOUD=1 ./ollama/bin/ollama serve
```

In another terminal, use `./ollama/bin/ollama list` from that directory.
The default is `qwen2.5:3b`. Set `APP_OLLAMA_MODEL=qwen2.5:1.5b` for the
smaller model. The native chat request uses 4096 context tokens, up to 500
generated tokens and a 90 second read timeout. Set `APP_OLLAMA_PORT` if needed.
The first CUDA request can take longer than subsequent requests.

The experimental nanochat profile requires the sibling research checkout
and its trained intent.pt. In that directory, run
`CUDA_VISIBLE_DEVICES="" .venv/bin/python intent.py serve`.
The model receives only the latest question and predicts price, stock or other.
Java formats current values from the selected products. This exercise uses
synthetic training examples and supports a narrow set of Hungarian phrases.

Run the optional live checks from the Java project with the servers running.

```bash
mvn -Dtest=OllamaAIProviderTest,OllamaCatalogChatTest -Dollama.smoke=true test
mvn -Dtest=NanochatAIProviderTest,NanochatCatalogChatTest -Dnanochat.smoke=true test
mvn -Dtest=LocalModelTest -Drag.smoke=true test
```

## Optional cloud Qwen integration

The catalog and slides work offline. Set these environment variables in the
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
To switch providers, supply another `AIProvider` bean
in place of the Qwen adapter. Product selection, session history and limits
remain in the application.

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
| GET | /api/ai/status | Configuration state and model |
| POST | /api/ai/chat | JSON body `{"message":"Compare thermostats"}`, up to 1,000 characters |
| GET | /api/ai/chat/history | Recent successful turns for this session |
| DELETE | /api/ai/chat/history | Clear local conversation |

Run `mvn verify` with Java 25. Integration tests use in-memory H2 and test
providers. The Qwen adapter tests bind a temporary HTTP server to
`127.0.0.1` and exercise the Spring AI client. No cloud key or live catalog is required.

## AI Research Dashboard

Sign in with the ADMIN role. Open the product catalog and choose **AI Research**,
or go to `/admin/research`. Only admins can view the dashboard or use its two
read-only endpoints.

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
