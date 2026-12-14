from pathlib import Path
import os
import shlex
import subprocess
from .config import RVC_INFERENCE_COMMAND, OUTPUT_DIR

def convert_voice(source: Path, model_path: str, job_id: str, consent_confirmed: bool) -> Path:
    if not consent_confirmed:
        raise PermissionError("Explicit voice-owner consent is required")
    if not RVC_INFERENCE_COMMAND:
        raise RuntimeError("RVC_INFERENCE_COMMAND is not configured")
    model = Path(model_path).resolve()
    if not model.is_file():
        raise FileNotFoundError("Voice model file not found")
    output = OUTPUT_DIR / f"{job_id}_voice.wav"
    # Command is administrator-configured, never supplied by the API caller.
    args = [part.replace("{input}", str(source)).replace("{model}", str(model)).replace("{output}", str(output))
            for part in shlex.split(RVC_INFERENCE_COMMAND)]
    subprocess.run(args, check=True, capture_output=True, text=True, timeout=3600)
    if not output.is_file():
        raise RuntimeError("RVC process finished without producing output")
    return output
