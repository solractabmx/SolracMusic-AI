from fastapi import Header, HTTPException
from .config import API_KEY

async def require_worker_key(x_worker_key: str | None = Header(default=None)):
    # Empty key is allowed only for local development. Set a key in every deployed environment.
    if API_KEY and x_worker_key != API_KEY:
        raise HTTPException(status_code=401, detail="Invalid worker API key")
