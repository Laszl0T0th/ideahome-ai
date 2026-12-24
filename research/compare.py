import json
from report import publish
import statistics
import uuid
import urllib.request

def post(data):
    request = urllib.request.Request("http://127.0.0.1:11434/api/chat",
        data=json.dumps(data).encode(), headers={"Content-Type":"application/json"})
    with urllib.request.urlopen(request, timeout=150) as response:
        return json.load(response)

runs = []
for size in ["1.5b", "3b"]:
    model = "qwen2.5:" + size
    times = []
    samples = []
    for price in [10, 12, 17, 22, 25, 31]:
        result = post({"model":model,"stream":False,"options":{"temperature":0,"num_ctx":4096,"num_predict":40},
            "messages":[{"role":"system","content":f"Lamp: USD {price}, stock 5"},
                        {"role":"user","content":"Hány USD a Lamp ára? Csak számmal válaszolj."}]})
        publish("usage-" + str(uuid.uuid4()), model=model,
                input=result.get("prompt_eval_count"), output=result.get("eval_count"))
        t = result["total_duration"]/1e6
        print(model, price, result["message"]["content"].strip(), round(t,2), "ms", flush=True)
        if price != 10:
            times.append(t)
            samples.append(dict(ms=round(t, 2), tokens=result["eval_count"],
                                durationNs=result["eval_duration"],
                                exact=result["message"]["content"].strip() == str(price)))
    print(model,"median ms",round(statistics.median(times),2),flush=True)
    runs.append(dict(model=model, samples=samples))
    post({"model":model, "messages":[], "keep_alive":0, "stream":False})

publish("comparison", runs=runs)
