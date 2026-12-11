from pathlib import Path
from typing import List, Optional

from fastapi import FastAPI, File, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

from app.rag import ConfigurationError, EventRAGPipeline


app = FastAPI(
    title="Event Management AI Event Assistant (RAG Service)",
    description="Hybrid RAG service using PyPDF, ChromaDB, and Google Gemini.",
    version="1.0.0",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=[
        "http://localhost:8080",
        "http://localhost:3000",
        "http://127.0.0.1:8080",
        "http://127.0.0.1:3000",
    ],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

rag_pipeline = EventRAGPipeline()


class ChatMessage(BaseModel):
    role: str
    content: str


class AskRequest(BaseModel):
    question: str = Field(..., min_length=1, description="User question for the AI Event Assistant")
    history: Optional[List[ChatMessage]] = None


class SourceReference(BaseModel):
    documentName: str
    pages: List[int]


class AskResponse(BaseModel):
    answer: str
    foundInDocuments: bool
    sources: List[SourceReference]


@app.get("/health")
def health_check():
    return {
        "status": "ok",
        "apiKeyConfigured": rag_pipeline.is_api_key_configured(),
        "generationModel": rag_pipeline.generation_model,
        "embeddingModel": rag_pipeline.embedding_model,
        "indexedChunks": rag_pipeline.collection.count(),
    }


@app.post("/documents/upload")
async def upload_document(file: UploadFile = File(...)):
    if not file.filename:
        raise HTTPException(status_code=400, detail="Missing filename.")

    safe_name = Path(file.filename).name
    if not safe_name.lower().endswith(".pdf"):
        raise HTTPException(status_code=400, detail="Only PDF (.pdf) files are supported.")

    content = await file.read()
    if not content:
        raise HTTPException(status_code=400, detail="Uploaded PDF file is empty.")

    target_path = rag_pipeline.documents_dir / safe_name
    target_path.write_bytes(content)

    try:
        return rag_pipeline.ingest_pdf(target_path, safe_name)
    except ConfigurationError as exc:
        if target_path.exists():
            target_path.unlink()
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    except ValueError as exc:
        if target_path.exists():
            target_path.unlink()
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except Exception as exc:
        if target_path.exists():
            target_path.unlink()
        raise HTTPException(
            status_code=500,
            detail=f"Failed to process PDF document: {exc}",
        ) from exc


@app.get("/documents")
def list_documents():
    try:
        return rag_pipeline.list_documents()
    except Exception as exc:
        raise HTTPException(
            status_code=500,
            detail=f"Failed to list documents: {exc}",
        ) from exc


@app.delete("/documents/{filename}")
def delete_document(filename: str):
    try:
        return rag_pipeline.delete_document(filename)
    except FileNotFoundError as exc:
        raise HTTPException(status_code=404, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(
            status_code=500,
            detail=f"Failed to delete document: {exc}",
        ) from exc


@app.post("/ask", response_model=AskResponse)
def ask_question(payload: AskRequest):
    try:
        history_dicts = (
            [msg.model_dump() for msg in payload.history]
            if payload.history
            else None
        )
        return rag_pipeline.ask_question(payload.question, history=history_dicts)
    except ConfigurationError as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(
            status_code=502,
            detail=f"Failed to generate answer from Gemini: {exc}",
        ) from exc
