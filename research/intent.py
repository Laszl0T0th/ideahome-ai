"""Tiny nanochat GPT trained from scratch on labeled Hungarian product questions."""
import argparse
import hashlib
from contextlib import redirect_stdout
from report import publish
import json
import math
import os
import re
import sys
import uuid
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

import torch
root = Path(__file__).resolve().parent
sys.path.insert(0, str(root / "nanochat"))
defaults = dict(steps=100, learningRate=0.002, batchSize=0, seed=42, layers=2,
                heads=2, embedding=128, context=16, device="cuda", precision="float32")

checkpoint = root / "intent.pt"
labels = ["price", "stock", "other"]
templates = [
    ["mennyi a {} ára", "mennyibe kerül a {}", "mi az ára a {} terméknek",
     "hány usd a {} ára", "mutasd a {} árát", "{} ár", "mi a {} ára"],
    ["van {} készleten", "mennyi {} van raktáron", "hány darab {} van",
     "elérhető a {}", "van még {}", "{} készlet", "hány {} maradt"],
    ["milyen színű a {}", "mekkora a {}", "hasonlítsd össze a {} termékeket",
     "milyen a {}", "mutasd a {} leírását", "{} méret", "mire jó a {}"],
]
examples = [(s.format(p), i) for i, group in enumerate(templates) for s in group
            for p in ["lámpa", "porszívó", "kamera", "kapcsoló", "hangszóró"]]
test = [("Mennyibe kerül ez a termosztát?", 0), ("Mi a monitor ára?", 0),
        ("Van még óra készleten?", 1), ("Hány darab billentyűzet maradt?", 1),
        ("Milyen színű a tévé?", 2), ("Mekkora ez a ventilátor?", 2)]
def words(text):
    return re.findall(r"\w+", text.casefold())


def encode(tokens, dictionary, context):
    limit = context - 1
    tokens = [dictionary.get(w, 1) for w in tokens[:limit]]
    return [0]*(limit-len(tokens)) + tokens + [2]

def inputs(rows):
    return torch.tensor([encode(words(s), vocab, settings["context"]) for s,_ in rows], device=device)

@torch.inference_mode()
def predict(rows):
    logits = model(inputs(rows))[:, -1, :3]
    return logits.argmax(1).tolist()

def build_model(settings, vocab, device):
    from nanochat.gpt import GPT, GPTConfig
    config = GPTConfig(sequence_len=settings["context"], vocab_size=max(128, len(vocab) + 3),
                       n_layer=settings["layers"], n_head=settings["heads"], n_kv_head=settings["heads"],
                       n_embd=settings["embedding"], window_pattern="L")
    return GPT(config).to(device)


def load_classifier(path):
    saved = torch.load(path, map_location="cpu", weights_only=True)
    if saved["labels"] != labels:
        raise ValueError("Unsupported checkpoint labels")
    settings = defaults | saved.get("config", {})
    vocab = saved["vocab"]
    model = build_model(settings, vocab, "cpu")
    model.load_state_dict(saved["weights"])
    return model.eval(), settings, vocab


@torch.inference_mode()
def classify(version, question):
    path = root / "model-versions" / f"v{int(version)}" / "intent.pt"
    classifier, config, dictionary = load_classifier(path)
    tokens = words(question)
    encoded = encode(tokens, dictionary, config["context"])
    logits = classifier(torch.tensor([encoded]))[0, -1, :3]
    probabilities = torch.softmax(logits, dim=0).tolist()
    used = min(len(tokens), config["context"] - 1)
    return dict(version=version, prediction=labels[logits.argmax().item()],
                scores=dict(zip(labels, probabilities)), used=used,
                unknown=encoded.count(1), truncated=len(tokens) - used)


def train(steps):
    model.init_weights()
    opt = torch.optim.AdamW(model.parameters(), lr=settings["learningRate"])
    x = inputs(examples)
    y = torch.tensor([i for _,i in examples], device=device)
    batch = min(settings["batchSize"] or len(examples), len(examples))
    batches = iter(())
    full_tokens = x.count_nonzero().item() if batch == len(examples) else None
    losses = []
    for step in range(steps):
        opt.zero_grad()
        if batch == len(examples):
            features, targets = x, y
        else:
            indices = next(batches, None)
            if indices is None:
                batches = iter(torch.randperm(len(examples), device=device).split(batch))
                indices = next(batches)
            features, targets = x[indices], y[indices]
        loss = torch.nn.functional.cross_entropy(model(features)[:, -1, :3], targets)
        value = loss.item()
        if not math.isfinite(value):
            raise ValueError("Training loss is not finite")
        losses.append(value)
        loss.backward()
        opt.step()
        if args.staging or step in (0, steps - 1):
            tokens = full_tokens if full_tokens is not None else features.count_nonzero().item()
            print("step", step, "loss", value, "tokens", tokens, flush=True)


    return losses

def archived_version():
    with checkpoint.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    for path in (root / "model-versions").glob("v*/metadata.json"):
        try:
            entry = json.loads(path.read_text(encoding="utf-8"))
            if entry["digest"] == digest:
                return entry["version"]
        except (OSError, ValueError, KeyError, TypeError):
            continue
    return None


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        n = int(self.headers.get("Content-Length", 0))
        if self.path != "/intent" or not 0 < n <= 8192:
            return self.send_error(400)
        text = self.rfile.read(n).decode("utf-8")
        label = labels[predict([(text,0)])[0]]
        tokens = min(len(words(text)) + 1, settings["context"])
        data = json.dumps({"intent":label, "tokens":tokens, "version":active_version}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["train", "serve", "evaluate", "playground"])
    parser.add_argument("--steps", type=int)
    parser.add_argument("--run-id", type=uuid.UUID, help="Dashboard experiment ID")
    parser.add_argument("--config", type=json.loads, default={}, help="Training options as a JSON object")
    parser.add_argument("--staging", type=Path, help="Write a dashboard run to an isolated directory")
    parser.add_argument("--dataset", type=Path, help="Use a saved dashboard snapshot for training")
    args = parser.parse_args()
    torch.set_num_threads(2)
    if args.mode == "playground":
        os.environ["NANOCHAT_DTYPE"] = "float32"
        request = json.load(sys.stdin.buffer)
        # Keep Nanochat startup diagnostics separate from the machine-readable result.
        with redirect_stdout(sys.stderr):
            results = [classify(v, request["question"]) for v in request["versions"]]
        print(json.dumps(results, allow_nan=False))
        sys.exit(0)
    settings = defaults | args.config
    if args.steps is not None:
        settings["steps"] = args.steps
    version = None
    if args.dataset:
        if args.mode != "train":
            parser.error("--dataset requires train")
        snapshot = json.loads(args.dataset.read_text(encoding="utf-8"))
        version = snapshot["version"]
        examples = [(row["question"], labels.index(row["label"])) for row in snapshot["examples"]]
    if args.mode == "train":
        vocab = {w:i+3 for i,w in enumerate(sorted({w for s,_ in examples for w in words(s)}))}
    if not 10 <= settings["steps"] <= 2000:
        parser.error("--steps must be between 10 and 2000")
    if args.staging:
        if args.mode != "train":
            parser.error("--staging requires train")
        checkpoint = args.staging / "intent.pt"
        os.environ["AI_RESEARCH_DIR"] = str(args.staging)
    device = settings["device"] if args.mode == "train" else "cpu"
    precision = settings["precision"] if args.mode == "train" else "float32"
    if device not in ("cuda", "cpu") or precision not in ("float32", "bfloat16"):
        parser.error("Unsupported device or precision")
    if precision == "bfloat16" and (device != "cuda" or not torch.cuda.is_bf16_supported()):
        parser.error("BF16 requires a compatible CUDA device")
    # Nanochat reads its compute precision when imported.
    os.environ["NANOCHAT_DTYPE"] = precision
    if args.mode == "train":
        torch.manual_seed(settings["seed"])
        model = build_model(settings, vocab, device)
        losses = train(settings["steps"])
        model.eval()
    else:
        model, settings, vocab = load_classifier(checkpoint)
    print("parameters", sum(p.numel() for p in model.parameters()))
    results = predict(test)
    for (s, expected), actual in zip(test, results):
        print(s, labels[actual], "expected", labels[expected])
    if args.mode == "train":
        if args.staging:
            print("checkTokens", inputs(test).count_nonzero().item(), flush=True)
        pending = checkpoint.with_suffix(".tmp")
        run_id = str(args.run_id or uuid.uuid4())
        torch.save({"runId": run_id, "weights":model.state_dict(), "vocab":vocab, "labels":labels, "datasetVersion":version, "config":settings}, pending)
        pending.replace(checkpoint)
        publish("training", runId=run_id, losses=losses, parameters=sum(p.numel() for p in model.parameters()),
                config=settings, datasetVersion=version, examples=len(examples), checks=len(test),
                correct=sum(actual == expected for (_, expected), actual in zip(test, results)),
                peakMiB=round(torch.cuda.max_memory_allocated() / 2**20, 1) if device == "cuda" else 0)
    if args.mode == "serve":
        active_version = archived_version()
        HTTPServer(("127.0.0.1", 11435), Handler).serve_forever()
