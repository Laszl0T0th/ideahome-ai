# Helyi AI-kísérletek

A Java-projekt testvérkönyvtára. A virtuális környezet Python 3.12-t, CUDA 12.8-hoz készült PyTorch 2.11.0-t és NumPy-t használ. A pontos csomagverziók a requirements.txt-ben vannak. A nanochat forrásának azonosítója 92d63d4e8bb4df75c3b71618f31ddde2378b2bcd.

## Indítás

Ebből a könyvtárból futtasd a `./start-local.sh` parancsot. A terminálban Ctrl+C állítja le a két helyi folyamatot. Ha valamelyik port már foglalt, vizsgáld meg az ollama.log és a serve.log végét. Nincs automatikus rendszerindítás.

A java-demo IntelliJ futtatási konfigurációjában egyszerre egy aktív Spring-profilt válassz.

| Profil | Funkció |
| --- | --- |
| ollama | A 11434-es porton a Qwen2.5 3B kapja a katalógusrészletet és az előzményeket. A kisebb változatot az APP_OLLAMA_MODEL=qwen2.5:1.5b beállítás választja ki. |
| nanochat | A 11435-ös porton a saját modell az utolsó kérdést osztályozza CPU-n. A termék nevét, árát és készletét a Java-kód adja a katalógusból. |
| local-ai | Előre formázott tesztválasz. |

A webalkalmazás meglévő adatbázis- és bejelentkezési beállításai változatlanok. A két kiszolgáló csak a helyi gépen érhető el.

## Kísérletek

```bash
.venv/bin/python benchmark.py
.venv/bin/python compare.py
CUDA_VISIBLE_DEVICES="" .venv/bin/python intent.py evaluate
```

A benchmark azonos 2048 × 2048-as FP32 mátrixokat szoroz. Három bemelegítő futás után tíz ismétlés mediánját írja ki, adatátvitel nélkül. Ezután egy kis neurális hálót tanít az XOR feladatra. A compare.py futó Ollamát igényel és a mérés végén kiüríti a vizsgált modelleket a memóriából.

A saját kétblokkos Transformer a nanochat GPT-kódját használja. Az utolsó pozíció három kimenete az ár, készlet és egyéb osztályokhoz tartozik. A tanítóhalmaz 21 magyar mondatsablon és öt terméknév 105 kombinációja. Az első 15 szót használja. A hat ellenőrző kérdés csak működési próba. A tanítás felülírja az intent.pt fájlt, az új súlyokat a szerver újraindításkor olvassa be.

```bash
NANOCHAT_DTYPE=float32 .venv/bin/python intent.py train
```

A mérések nyers eredményei a benchmark.log, compare.log és train.log fájlokban találhatók. A CPU-n végzett kiértékeléshez a CUDA_VISIBLE_DEVICES üres értéke biztosítja a CPU-s számítási módot.

## Új környezet létrehozása

A GitHubon csak a forráskód szerepel. A java-demo gyökeréből az alábbi parancsokkal hozható létre egy új, külön munkakönyvtár. Python 3.12, venv, NVIDIA-driver és Linux x86-64 szükséges. A meglévő környezetet ne írd felül.

```bash
cp -r research ../ai-research
cd ../ai-research
python3 -m venv .venv
.venv/bin/pip install --index-url https://download.pytorch.org/whl/cu128 -r requirements.txt
git clone https://github.com/karpathy/nanochat.git
git -C nanochat checkout 92d63d4e8bb4df75c3b71618f31ddde2378b2bcd
NANOCHAT_DTYPE=float32 .venv/bin/python intent.py train
```

Az Ollama Linux amd64 kiadását bontsd ki az ollama alkönyvtárba, vagy használd a már telepített Ollamát. Indítsd el a kiszolgálót, majd töltsd le a qwen2.5:1.5b és qwen2.5:3b modelleket az ollama pull paranccsal.

## AI Research Dashboard

A compare.py a results/comparison.json fájlt, az intent.py train a results/training.json fájlt frissíti. A report.py mindkettőhöz szükséges. Új verzió átvételekor a java-demo gyökeréből a `cp research/{compare,intent,report}.py ../ai-research/` paranccsal frissíthetők a szkriptek, ha nincs helyi módosításod.

A saját eredménykönyvtárhoz állítsd a Python AI_RESEARCH_DIR és a Spring APP_RESEARCH_DIRECTORY változóját ugyanarra az abszolút útvonalra. Adminisztrátorként az /admin/research oldalon a Refresh results gomb betölti a legutóbbi mentést. Az Example felirat a beépített mintamérést jelzi. Az újramérés az előző eredményt cseréli le.
