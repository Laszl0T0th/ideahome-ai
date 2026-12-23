"""Atomically publish local measurements without prompts, responses or host IDs."""
import json
import os
import tempfile
from datetime import datetime, timezone
from pathlib import Path

def publish(name, **values):
    directory = Path(os.environ.get("AI_RESEARCH_DIR", Path(__file__).parent / "results"))
    directory.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(mode="w", dir=directory, delete=False) as out:
        json.dump(dict(recorded=datetime.now(timezone.utc).isoformat(), **values), out, allow_nan=False)
    os.replace(out.name, directory / (name + ".json"))
