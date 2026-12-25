import base64
import binascii
import os
import secrets
import tempfile
from typing import Literal
from fastapi import Depends, FastAPI, Header, HTTPException, status
from pydantic import BaseModel, Field
from ingest import ingest_file
from rag import answer

ALLOWED_EXTENSIONS = {"pdf", "docx", "txt"}

app = FastAPI(title="SourceLock AI service")


def verify_internal_secret(x_internal_secret: str | None = Header(default=None)):
    expected = os.environ.get("AI_SERVICE_SECRET")
    if not expected:
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail="AI_SERVICE_SECRET is not configured",
        )
    if not x_internal_secret or not secrets.compare_digest(x_internal_secret, expected):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or missing internal secret",
        )


class Question(BaseModel):
    question: str = Field(min_length=1)
    groups: list[str]
    mode: Literal["semantic", "hybrid"] = "hybrid"


class IngestRequest(BaseModel):
    filename: str = Field(min_length=1)
    content_base64: str = Field(min_length=1)
    groups: list[str] = Field(min_length=1)


@app.post("/ask", dependencies=[Depends(verify_internal_secret)])
def ask(body: Question):
    return answer(body.question, body.groups, mode=body.mode)


@app.post("/ingest", dependencies=[Depends(verify_internal_secret)])
def ingest(body: IngestRequest):
    filename = os.path.basename(body.filename.strip())
    if "." not in filename:
        raise HTTPException(status_code=400, detail="Only PDF, DOCX and TXT are supported")
    ext = filename.lower().rsplit(".", 1)[-1]
    if ext not in ALLOWED_EXTENSIONS:
        raise HTTPException(status_code=400, detail="Only PDF, DOCX and TXT are supported")

    groups = [g.strip().lower() for g in body.groups if g.strip()]
    if not groups:
        raise HTTPException(status_code=400, detail="At least one allowed group is required")

    try:
        data = base64.b64decode(body.content_base64, validate=True)
    except (binascii.Error, ValueError):
        raise HTTPException(status_code=400, detail="Invalid base64 file content")

    tmp_path = None
    try:
        with tempfile.NamedTemporaryFile(suffix=f".{ext}", delete=False) as tmp:
            tmp.write(data)
            tmp_path = tmp.name
        count = ingest_file(tmp_path, groups, document_name=filename)
    except ValueError as ex:
        raise HTTPException(status_code=400, detail=str(ex))
    finally:
        if tmp_path and os.path.exists(tmp_path):
            os.remove(tmp_path)

    return {"document": filename, "chunks_stored": count, "groups": groups}
