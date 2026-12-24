# IdeaHome AI

IdeaHome is a Spring Boot application for browsing smart home products, comparing devices with a Qwen assistant, and managing an employee directory. An interactive presentation explains how the application selects products and builds a reply.

The catalog, presentation and employee directory work without an AI account.

[Hybrid retrieval and evaluation](RAG.md) combines local multilingual E5 embeddings
with keyword search. MySQL 8 stores model-specific vectors and 335 English, German
and Hungarian evaluation cases. Java computes cosine similarity and fuses ranks
before the assistant sends current product facts to Qwen.

The [optional multilingual catalog](RAG.md#multilingual-catalog-experiment) adds 45 search documents. It improved Hungarian retrieval in the demo but also increased false positives, so it is disabled by default.

Administrators can inspect [saved retrieval evaluations](RAG.md#admin-rag-dashboard) by language, model and individual product rank.

## Explore the workspace

| Page | What you can do |
| --- | --- |
| [Workspace](http://localhost:8080/home) | Choose a module after signing in |
| [Employee directory](http://localhost:8080/employee) | Search, create, edit and delete employee profiles with optional photos |
| [AI Products](http://localhost:8080/ai-products) | Search by keyword, filter by category, sort by price and view stock |
| [AI Research Dashboard](http://localhost:8080/admin/research) | Admins can monitor [live token usage](AI_PRODUCTS.md#token-usage), check hardware use, compare Qwen models, manage MySQL datasets, train Nanochat, [activate saved checkpoints](AI_PRODUCTS.md#model-manager), [compare predictions](AI_PRODUCTS.md#model-playground) and [track experiments](AI_PRODUCTS.md#experiment-tracking). [Setup](AI_PRODUCTS.md#ai-research-dashboard) |
| [AI presentation](http://localhost:8080/ai-products/presentation) | Explore 19 slides with arrow keys, a topic selector and full-screen mode |

The separate Smart Home device control module is planned. The catalog does not control physical devices or process orders.

## Run locally

Use JDK 25, Maven 3.9 and a dedicated MySQL or PostgreSQL database. Hibernate updates the schema at startup. Use an empty development database for the first run.

1. Open the project in IntelliJ IDEA as a Maven project, or use a terminal in the project root.
2. Define the following environment variables in your run configuration or shell. Keep real values out of version control.

| Variable | Value |
| --- | --- |
| `SPRING_DATASOURCE_URL` | `jdbc:mysql://localhost:3306/ideahome` or `jdbc:postgresql://localhost:5432/ideahome` |
| `SPRING_DATASOURCE_USERNAME` | Database user with permission to update the development schema |
| `SPRING_DATASOURCE_PASSWORD` | Database password |
| `ECOMMERCE_APP_JWTSECRET` | A private Base64 secret for HS512, generated from at least 64 random bytes |
| `PRODUCTS_SEED` | Optional. Set to `true` for one startup to populate an empty catalog with 15 sample items |

3. Start the application from the project root. The application creates the employee photo directory on the first upload.

```bash
mvn spring-boot:run
```

Alternatively, run `com.example.demo.JavaDemoApplication` in IntelliJ with the project root as the working directory.

For direct IntelliJ runs with local embeddings, add `--enable-native-access=ALL-UNNAMED` to **VM options** in the Spring Boot and JUnit run configurations. Maven tests, `spring-boot:run` and the executable JAR already enable native access for classpath libraries such as ONNX Runtime.

4. Open [Sign in](http://localhost:8080/login). Use an enabled database account with a BCrypt password hash and a linked `ROLE_USER` or `ROLE_ADMIN` role. On a new database, provision that account in `users`, `roles` and `user_roles` after schema creation. The product initializer does not create login accounts.

## Employee photos

Sign in with `ROLE_USER` or `ROLE_ADMIN` to view a photo through `GET /employee/{id}/photo`. Direct requests to `/uploads/**` are blocked. Use the employee directory to add or replace a photo. Saving the form without selecting a new file keeps the current photo.

The server accepts JPEG, PNG, GIF and BMP images up to 5 MiB, 16 million pixels and 8,192 pixels per side. It decodes the first frame and saves a PNG up to 1,024 pixels per side under a generated filename. Original filenames and metadata are discarded.

Set `app.employee.upload-root` to a private, persistent directory outside the web root. The default is `uploads` relative to the working directory. Keep both subdirectories out of public web server mappings and back them up with the database.

| Directory | How the application uses it |
| --- | --- |
| `employee-photos/` | Stores new photos. The application needs write access here. After a replacement or deletion commits, it removes the previous managed photo if no other employee references it. Failed file deletions are retried in memory every minute while the application runs. |
| `images/` | Reads existing photos without moving, rewriting or deleting them. The same format and size limits apply when displaying them. If you change the upload root, keep this directory available under the new root. |

## Default assistant

Leave **Active profiles** empty in IntelliJ to start Ollama automatically with
`qwen2.5:3b`. The local workspace is described in [AI Products](AI_PRODUCTS.md#choosing-a-provider).
An explicit profile takes precedence. If your shell exports `SPRING_PROFILES_ACTIVE`,
clear that variable in the run configuration to use the project default.

## Test the assistant locally

With the database and login set up as above, set `SPRING_PROFILES_ACTIVE=local-ai` in IntelliJ or run

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=local-ai
```

The profile enables chat without an API key and excludes the Qwen provider even when cloud credentials are present. Ask about a product in your catalog. The `local-mock` provider returns a fixed-format summary of the matching products, marked `[Local test]`. Search, conversation handling and request limits still apply. This mode does not generate natural-language answers.

## Optional Qwen assistant

Select the `cloud` startup profile or switch to Alibaba Cloud in AI Research. Set `AI_ENABLED=true`, `DASHSCOPE_BASE_URL` and `DASHSCOPE_API_KEY` on the server. Spring AI’s `ChatClient` calls DashScope with `qwen-plus` by default. See [AI Products setup and API reference](AI_PRODUCTS.md) for endpoint configuration, request limits and session behavior.

Try asking “Compare thermostats”, then “Which one is cheaper?” The search service scores catalog words and category matches. It passes a shortlist and recent conversation turns to the configured cloud provider. Check the linked product records for current prices. Avoid entering sensitive information in chat.

## Build and test

```bash
mvn verify
java -jar target/java-demo-0.0.1-SNAPSHOT.jar
```

The tests use in-memory H2 databases, Spring MockMvc and simulated AI responses. They require no live cloud credentials. Running the JAR requires the application environment variables above.

## Project layout

| Directory | Contents |
| --- | --- |
| `src/main/java/com/example/demo` | Spring MVC controllers, Spring Security, Hibernate entities, repositories and services |
| `src/main/resources/templates` | English Thymeleaf pages and shared fragments |
| `src/main/resources/static` | JavaScript, CSS, product photos and slide illustrations |
| `src/test/java` | Persistence, catalog, chat and provider tests |

The default `uploads/` directory, logs, IDE settings and build outputs are excluded from Git. Keep custom upload directories outside the repository. Use synthetic employee data for demos.
