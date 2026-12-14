from pathlib import Path
from uuid import uuid4
import shutil
from fastapi import FastAPI, File, Form, UploadFile, Depends, HTTPException
from fastapi.responses import FileResponse
from .config import UPLOAD_DIR, OUTPUT_DIR, MAX_UPLOAD_MB
from .security import require_worker_key
from .music import generate_music
from .audio import normalize_audio, separate_stems
from .voice import convert_voice

app = FastAPI(title="SolracMusic AI Worker", version="0.2.0")

def save_upload(upload: UploadFile) -> Path:
    suffix = Path(upload.filename or "audio.wav").suffix[:10] or ".wav"
    target = UPLOAD_DIR / f"{uuid4().hex}{suffix}"
    size = 0
    with target.open("wb") as out:
        while chunk := upload.file.read(1024 * 1024):
            size += len(chunk)
            if size > MAX_UPLOAD_MB * 1024 * 1024:
                target.unlink(missing_ok=True)
                raise HTTPException(413, "Upload exceeds configured limit")
            out.write(chunk)
    return target

@app.get("/health")
async def health():
    return {"status": "ok", "service": "solracmusic-ai-worker"}

@app.post("/v1/music/generate", dependencies=[Depends(require_worker_key)])
async def music(prompt: str = Form(...), duration_seconds: int = Form(12)):
    if not prompt.strip() or not 3 <= duration_seconds <= 30:
        raise HTTPException(400, "Prompt required; duration must be 3-30 seconds")
    job = uuid4().hex
    try:
        output = generate_music(prompt.strip(), duration_seconds, job)
    except Exception as exc:
        raise HTTPException(503, str(exc)) from exc
    return FileResponse(output, media_type="audio/wav", filename=output.name)

@app.post("/v1/audio/normalize", dependencies=[Depends(require_worker_key)])
async def normalize(file: UploadFile = File(...)):
    source = save_upload(file)
    try:
        output = normalize_audio(source, uuid4().hex)
    except Exception as exc:
        raise HTTPException(503, f"Audio normalization failed: {exc}") from exc
    finally:
        source.unlink(missing_ok=True)
    return FileResponse(output, media_type="audio/wav", filename=output.name)

@app.post("/v1/audio/separate", dependencies=[Depends(require_worker_key)])
async def separate(file: UploadFile = File(...)):
    source = save_upload(file)
    job = uuid4().hex
    try:
        output_dir = separate_stems(source, job)
    except Exception as exc:
        raise HTTPException(503, f"Stem separation unavailable: {exc}") from exc
    finally:
        source.unlink(missing_ok=True)
    archive = shutil.make_archive(str(OUTPUT_DIR / f"{job}_stems"), "zip", output_dir)
    return FileResponse(archive, media_type="application/zip", filename=f"{job}_stems.zip")

@app.post("/v1/voice/convert", dependencies=[Depends(require_worker_key)])
async def voice_convert(file: UploadFile = File(...), model_path: str = Form(...), consent_confirmed: bool = Form(False)):
    source = save_upload(file)
    try:
        output = convert_voice(source, model_path, uuid4().hex, consent_confirmed)
    except PermissionError as exc:
        raise HTTPException(403, str(exc)) from exc
    except Exception as exc:
        raise HTTPException(503, f"Voice conversion unavailable: {exc}") from exc
    finally:
        source.unlink(missing_ok=True)
    return FileResponse(output, media_type="audio/wav", filename=output.name)
