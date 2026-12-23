import json
import statistics
import urllib.request

def post(data):
    request = urllib.request.Request("http://127.0.0.1:11434/api/chat",
        data=json.dumps(data).encode(), headers={"Content-Type":"application/json"})
    with urllib.request.urlopen(request, timeout=150) as response:
        return json.load(response)

for size in ["1.5b", "3b"]:
    model = "qwen2.5:" + size
    times = []
    for price in [10, 12, 17, 22, 25, 31]:
        result = post({"model":model,"stream":False,"options":{"temperature":0,"num_ctx":4096,"num_predict":40},
            "messages":[{"role":"system","content":f"Lamp: USD {price}, stock 5"},
                        {"role":"user","content":"Hány USD a Lamp ára? Csak számmal válaszolj."}]})
        t = result["total_duration"]/1e6
        print(model, price, result["message"]["content"].strip(), round(t,2), "ms", flush=True)
        if price != 10:
            times.append(t)
    print(model,"median ms",round(statistics.median(times),2),flush=True)
    post({"model":model, "messages":[], "keep_alive":0, "stream":False})
