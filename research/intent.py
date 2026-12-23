"""Tiny nanochat GPT trained from scratch on synthetic Hungarian product questions."""
import argparse
from report import publish
import json
import re
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

import torch
root = Path(__file__).resolve().parent
sys.path.insert(0, str(root / "nanochat"))
from nanochat.gpt import GPT, GPTConfig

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

vocab = {w:i+3 for i,w in enumerate(sorted({w for s,_ in examples for w in words(s)}))}
def encode(text):
    tokens = [vocab.get(w, 1) for w in words(text)[:15]]
    return [0]*(15-len(tokens)) + tokens + [2]

def inputs(rows):
    return torch.tensor([encode(s) for s,_ in rows], device=device)

@torch.inference_mode()
def predict(rows):
    logits = model(inputs(rows))[:, -1, :3]
    return logits.argmax(1).tolist()

def train():
    model.init_weights()
    opt = torch.optim.AdamW(model.parameters(), lr=0.002)
    x = inputs(examples)
    y = torch.tensor([i for _,i in examples], device=device)
    losses = []
    for step in range(100):
        opt.zero_grad()
        loss = torch.nn.functional.cross_entropy(model(x)[:, -1, :3], y)
        losses.append(loss.item())
        if step in (0, 99):
            print("step", step, "loss", loss.item())
        loss.backward()
        opt.step()
    torch.save({"weights":model.state_dict(), "vocab":vocab, "labels":labels}, checkpoint)
    print("peak allocated MiB", round(torch.cuda.max_memory_allocated()/2**20, 1))

    return losses

class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        n = int(self.headers.get("Content-Length", 0))
        if self.path != "/intent" or not 0 < n <= 8192:
            return self.send_error(400)
        text = self.rfile.read(n).decode("utf-8")
        label = labels[predict([(text,0)])[0]]
        data = json.dumps({"intent":label}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["train", "serve", "evaluate"])
    args = parser.parse_args()
    torch.manual_seed(42)
    torch.set_num_threads(2)
    device = "cuda" if args.mode == "train" else "cpu"
    config = GPTConfig(sequence_len=16, vocab_size=128, n_layer=2, n_head=2,
                       n_kv_head=2, n_embd=128, window_pattern="L")
    model = GPT(config).to(device)
    print("parameters", sum(p.numel() for p in model.parameters()))
    if args.mode == "train":
        losses = train()
    else:
        saved = torch.load(checkpoint, map_location=device, weights_only=True)
        assert saved["vocab"] == vocab and saved["labels"] == labels
        model.load_state_dict(saved["weights"])
    model.eval()
    results = predict(test)
    for (s, expected), actual in zip(test, results):
        print(s, labels[actual], "expected", labels[expected])
    if args.mode == "train":
        publish("training", losses=losses, parameters=sum(p.numel() for p in model.parameters()),
                examples=len(examples), checks=len(test),
                correct=sum(actual == expected for (_, expected), actual in zip(test, results)),
                peakMiB=round(torch.cuda.max_memory_allocated() / 2**20, 1))
    if args.mode == "serve":
        HTTPServer(("127.0.0.1", 11435), Handler).serve_forever()
