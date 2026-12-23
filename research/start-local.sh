#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
export OLLAMA_HOST=127.0.0.1:11434 OLLAMA_NO_CLOUD=1
./ollama/bin/ollama serve >>ollama.log 2>&1 &
ollama_pid=$!
CUDA_VISIBLE_DEVICES="" .venv/bin/python -u intent.py serve >>serve.log 2>&1 &
intent_pid=$!
trap 'kill "$intent_pid" "$ollama_pid" 2>/dev/null || true' EXIT
trap 'exit 0' INT TERM
echo "Ollama 11434, Hungarian intent 11435. See ollama.log and serve.log."
wait -n "$ollama_pid" "$intent_pid"
