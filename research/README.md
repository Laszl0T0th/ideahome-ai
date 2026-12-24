# Local AI experiments

These scripts let you compare two Qwen models and train a small model to
recognize questions about prices and stock.

## Set up a new workspace

You need Linux x86-64, Python 3.12 with `venv`, and an NVIDIA driver.
The scripts use PyTorch 2.11.0 for CUDA 12.8 and NumPy.
See [requirements.txt](requirements.txt) for the package versions.

Start in the Java project root. These commands create a separate folder next
to the project. If `../ai-research` already exists, skip this step to keep
your local files.

```bash
cp -r research ../ai-research
cd ../ai-research
python3 -m venv .venv
.venv/bin/pip install --index-url https://download.pytorch.org/whl/cu128 -r requirements.txt
git clone https://github.com/karpathy/nanochat.git
git -C nanochat checkout 92d63d4e8bb4df75c3b71618f31ddde2378b2bcd
NANOCHAT_DTYPE=float32 .venv/bin/python intent.py train
```

Extract Ollama for Linux amd64 into the `ollama` folder inside `ai-research`.
For first-time setup only, download the models using an Ollama installation
that has access to the same model directory. The default model is qwen2.5:3b.
The comparison also uses qwen2.5:1.5b.

## Select a local server

Start the Java application. In **AI Research → AI provider** choose Ollama or
Nanochat. The selection applies immediately. Java starts the selected process and
stops the previous one when its requests finish. Select **Offline test** to
release both managed servers. Servers running outside Java remain external.
The standalone start-local.sh script is only for independent experiments.

Java expects `ollama/bin/ollama`, `.venv/bin/python`, `intent.py` and
`intent.pt` in the research workspace. It defaults to `../ai-research`.
Override it with `APP_RESEARCH_HOME` if needed. Check `ollama.log` and
`serve.log` in that directory if startup fails.

In IntelliJ, leave **Active profiles** empty to use Ollama automatically.
Set an explicit profile only to override this default.
Keep your existing database and login settings.

| Profile | What it does |
| --- | --- |
| `ollama` | Sends selected products and chat history to Qwen2.5 3B on port 11434. Set `APP_OLLAMA_MODEL=qwen2.5:1.5b` to use the smaller model. |
| `nanochat` | The server on port 11435 classifies the latest question on the CPU. Java gets the product name, price and stock from the catalog. |
| `local-ai` | Returns a preset test reply. |

## Run the experiments

Run these commands from `ai-research`.

```bash
.venv/bin/python benchmark.py
.venv/bin/python compare.py
CUDA_VISIBLE_DEVICES="" .venv/bin/python intent.py evaluate
```

- `benchmark.py` multiplies the same 2048 × 2048 FP32 matrices in each test.
  After three warm-up runs, it reports the median time for ten runs.
  This time excludes data transfers. It then trains a small neural network on XOR.
- `compare.py` needs a running Ollama server. It unloads the models from
  memory when the test ends.
- `intent.py evaluate` checks six sample questions. This is a quick check.
  It cannot tell you how well the model handles new questions in general.
  Setting `CUDA_VISIBLE_DEVICES` to an empty string forces the test to use the CPU.

The raw logs are `benchmark.log`, `compare.log` and `train.log`.

## Train the question classifier again

For live progress, open **AI Research → Train the intent classifier** as
an administrator. Choose [training settings](../AI_PRODUCTS.md#train-the-nanochat-intent-classifier)
and click **Start training**. The dashboard passes a JSON object via `--config`.
The dashboard sends the latest saved **Dataset Manager** version from MySQL
as a temporary JSON file via `--dataset`. Existing workspaces need the updated
`intent.py` from this directory. New checkpoints store the vocabulary and training configuration.
CPU inference rebuilds the saved architecture in FP32. Older checkpoints
use the original architecture. The dashboard reads each completed step from the Python process. It saves
the model and report in `model-versions/vN/` after successful completion.
Use [Model Manager](../AI_PRODUCTS.md#model-manager) to activate or restore a version. **Stop training** discards the temporary run.
Use the dashboard or the command line one at a time to avoid competing writes.

The command below is an alternative for standalone experiments.

By default the model uses two Transformer blocks from nanochat's GPT code. It reads
the first 15 words and uses the final position to choose one of three labels
(`price`, `stock` or `other`). Standalone training without `--dataset` uses 105 examples made from
21 Hungarian sentence patterns and five product names.

```bash
.venv/bin/python intent.py train --steps 100
# A smaller CPU experiment
.venv/bin/python intent.py train --config '{"device":"cpu","steps":50,"batchSize":16,"embedding":64}'
```

Standalone training replaces `intent.pt` directly. Switch to Offline test and back to Nanochat to load the new model.

## Token usage

Copy the current `intent.py`, `compare.py` and `report.py` into an existing
workspace. Restart a running Nanochat server to use the new response metadata.
Dashboard training sends non-padding batch counts to Java alongside each loss.
The local comparison script writes one metadata-only `usage-<uuid>.json` per
question in its results directory. Spring imports these files into MySQL
and removes them after successful delivery. Configure `AI_RESEARCH_DIR` and
`app.research.directory` to point to the same results folder. The default is
`../ai-research/results` relative to the Java project. Standalone Python training
outside the dashboard does not publish token usage to the database.

See [Token usage](../AI_PRODUCTS.md#token-usage) for the counting rules.

## Experiment Tracking

The dashboard passes a UUID via `--run-id` so the checkpoint, training report
and MySQL history share one identifier. Update `intent.py` in the local workspace
when upgrading. See [Experiment Tracking](../AI_PRODUCTS.md#experiment-tracking)
for report imports, elapsed time and comparisons.

## Model Playground

The [dashboard](../AI_PRODUCTS.md#model-playground) launches `intent.py playground`
for each question. It reads the request from standard input and returns a JSON
array with one result per selected checkpoint. The versions must already exist
in the workspace under `model-versions/vN/intent.pt`. The worker runs on CPU
even when training uses CUDA. Update `intent.py` in existing workspaces to enable it.

## AI Research Dashboard

Both scripts need `report.py`. To update an existing workspace, run
`cp research/{compare,intent,report}.py ../ai-research/` from the Java
project root. This replaces all three scripts, so save any local edits first.

Each run replaces the previous result for that experiment.

| Command | File it updates |
| --- | --- |
| `compare.py` | `results/comparison.json` |
| `intent.py train` | `results/training.json` |

To use a different results folder, set `AI_RESEARCH_DIR` in Python and
`APP_RESEARCH_DIRECTORY` in Spring to the same absolute path.

Sign in as an administrator, open `/admin/research` and click **Refresh results**.
The **Example** label means the dashboard is showing sample data.
