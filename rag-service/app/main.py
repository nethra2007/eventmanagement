from pathlib import Path
from typing import Any, Dict, List, Optional

from fastapi import FastAPI, File, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

from app.agent import EventManagementAgent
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
event_agent = EventManagementAgent(rag_pipeline)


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


class AgentChatRequest(BaseModel):
    message: str = Field(..., min_length=1, description="User message for the AI Event Agent")
    userId: int = Field(..., ge=1, description="Authenticated user ID")
    userName: Optional[str] = ""
    userEmail: Optional[str] = ""
    authToken: Optional[str] = ""
    history: Optional[List[ChatMessage]] = None
    pendingActionId: Optional[str] = None


class PendingActionInfo(BaseModel):
    actionId: str
    toolName: str
    summary: str
    details: Dict[str, Any]


class AgentChatResponse(BaseModel):
    answer: str
    toolsUsed: List[str]
    foundInDocuments: bool
    sources: List[SourceReference]
    pendingAction: Optional[PendingActionInfo] = None
    executed: Optional[bool] = None


class AgentConfirmRequest(BaseModel):
    actionId: str = Field(..., min_length=1)
    decision: str = Field(..., min_length=1)
    userId: int = Field(..., ge=1)
    authToken: Optional[str] = ""


class AgentConfirmResponse(BaseModel):
    answer: str
    executed: bool
    toolsUsed: List[str]
    foundInDocuments: bool
    sources: List[SourceReference]
    pendingAction: Optional[PendingActionInfo] = None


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


@app.post("/agent/chat", response_model=AgentChatResponse)
def agent_chat(payload: AgentChatRequest):
    try:
        history_dicts = (
            [msg.model_dump() for msg in payload.history]
            if payload.history
            else None
        )
        return event_agent.run_chat(
            message=payload.message,
            user_id=payload.userId,
            user_name=payload.userName or "",
            user_email=payload.userEmail or "",
            auth_token=payload.authToken or "",
            history=history_dicts,
            pending_action_id=payload.pendingActionId,
        )
    except ConfigurationError as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(
            status_code=502,
            detail=f"AI Event Agent error: {exc}",
        ) from exc


@app.post("/agent/confirm", response_model=AgentConfirmResponse)
def agent_confirm(payload: AgentConfirmRequest):
    try:
        return event_agent.confirm_action(
            action_id=payload.actionId,
            decision=payload.decision,
            user_id=payload.userId,
            auth_token=payload.authToken or "",
        )
    except PermissionError as exc:
        raise HTTPException(status_code=403, detail=str(exc)) from exc
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(
            status_code=502,
            detail=f"Failed to execute confirmed action: {exc}",
        ) from exc
