from pathlib import Path
import torch
import soundfile as sf
from .config import MUSICGEN_MODEL, MUSICGEN_DEVICE, OUTPUT_DIR

_pipeline = None

def _load_pipeline():
    global _pipeline
    if _pipeline is not None:
        return _pipeline
    try:
        from transformers import pipeline
    except ImportError as exc:
        raise RuntimeError("MusicGen extras missing. Install requirements-musicgen.txt") from exc
    device = 0 if MUSICGEN_DEVICE == "auto" and torch.cuda.is_available() else (
        MUSICGEN_DEVICE if MUSICGEN_DEVICE != "auto" else -1
    )
    _pipeline = pipeline("text-to-audio", model=MUSICGEN_MODEL, device=device)
    return _pipeline

def generate_music(prompt: str, duration_seconds: int, job_id: str) -> Path:
    if not torch.cuda.is_available():
        # CPU may work for small models but is very slow; require explicit configuration instead.
        raise RuntimeError("MusicGen worker requires CUDA GPU in this initial deployment")
    pipe = _load_pipeline()
    result = pipe(prompt, forward_params={"max_new_tokens": max(256, duration_seconds * 50)})
    audio = result["audio"]
    rate = result["sampling_rate"]
    output = OUTPUT_DIR / f"{job_id}.wav"
    sf.write(output, audio.T if getattr(audio, "ndim", 1) > 1 else audio, rate)
    return output
