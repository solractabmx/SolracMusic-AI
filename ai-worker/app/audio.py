from pathlib import Path
import subprocess
from .config import OUTPUT_DIR, DEMUCS_MODEL

def normalize_audio(source: Path, job_id: str) -> Path:
    target = OUTPUT_DIR / f"{job_id}_normalized.wav"
    command = ["ffmpeg", "-y", "-i", str(source), "-af", "loudnorm=I=-16:TP=-1.5:LRA=11", "-ar", "44100", str(target)]
    subprocess.run(command, check=True, capture_output=True, text=True)
    return target

def separate_stems(source: Path, job_id: str) -> Path:
    try:
        import demucs  # noqa: F401
    except ImportError as exc:
        raise RuntimeError("Demucs is not installed on this worker") from exc
    target_dir = OUTPUT_DIR / "stems" / job_id
    target_dir.mkdir(parents=True, exist_ok=True)
    subprocess.run(["python", "-m", "demucs", "-n", DEMUCS_MODEL, "-o", str(target_dir), str(source)], check=True, capture_output=True, text=True)
    return target_dir
