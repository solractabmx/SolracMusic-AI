import os
from pathlib import Path
from dotenv import load_dotenv

load_dotenv()

UPLOAD_DIR = Path(os.getenv("UPLOAD_DIR", "./data/uploads"))
OUTPUT_DIR = Path(os.getenv("OUTPUT_DIR", "./data/outputs"))
MAX_UPLOAD_MB = int(os.getenv("MAX_UPLOAD_MB", "80"))
API_KEY = os.getenv("WORKER_API_KEY", "")
MUSICGEN_MODEL = os.getenv("MUSICGEN_MODEL", "facebook/musicgen-small")
MUSICGEN_DEVICE = os.getenv("MUSICGEN_DEVICE", "auto")
RVC_INFERENCE_COMMAND = os.getenv("RVC_INFERENCE_COMMAND", "").strip()
DEMUCS_MODEL = os.getenv("DEMUCS_MODEL", "htdemucs")

UPLOAD_DIR.mkdir(parents=True, exist_ok=True)
OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
