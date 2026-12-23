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

The model uses two Transformer blocks from nanochat's GPT code. It reads
the first 15 words and uses the final position to choose one of three labels
(`price`, `stock` or `other`). Training uses 105 examples made from
21 Hungarian sentence patterns and five product names.

```bash
NANOCHAT_DTYPE=float32 .venv/bin/python intent.py train
```

Training replaces `intent.pt`. Switch to Offline test and back to Nanochat to load the new model.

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
