import json
import os
import time
from collections import defaultdict
from pathlib import Path
from typing import Any, Dict, List, Optional

import chromadb
import numpy as np
from dotenv import load_dotenv
from google import genai
from google.genai import types

from app.document_processor import DocumentChunk, extract_and_chunk_pdf


BASE_DIR = Path(__file__).resolve().parent.parent
load_dotenv(BASE_DIR / ".env")


class ConfigurationError(RuntimeError):
    """Raised when Gemini API configuration is missing or invalid."""


class EventRAGPipeline:
    """Hybrid RAG pipeline for the Event Management System AI Event Assistant."""

    COLLECTION_NAME = "event_documents"
    SIMILARITY_DISTANCE_THRESHOLD = 0.65

    def __init__(self) -> None:
        self.documents_dir = self._resolve_dir(
            os.getenv("DOCUMENTS_DIR", "./documents")
        )
        self.chroma_db_dir = self._resolve_dir(
            os.getenv("CHROMA_DB_DIR", "./event_management_db")
        )
        self.documents_dir.mkdir(parents=True, exist_ok=True)
        self.chroma_db_dir.mkdir(parents=True, exist_ok=True)

        self.generation_model = os.getenv(
            "GEMINI_GENERATION_MODEL", "gemini-2.5-flash"
        )
        self.embedding_model = os.getenv(
            "GEMINI_EMBEDDING_MODEL", "gemini-embedding-001"
        )

        self.chroma_client = chromadb.PersistentClient(
            path=str(self.chroma_db_dir)
        )
        self.collection = self.chroma_client.get_or_create_collection(
            name=self.COLLECTION_NAME,
            metadata={"hnsw:space": "cosine"},
        )

    @staticmethod
    def _resolve_dir(raw_path: str) -> Path:
        path = Path(raw_path)
        if not path.is_absolute():
            path = (BASE_DIR / path).resolve()
        return path

    def _get_genai_client(self) -> genai.Client:
        load_dotenv(BASE_DIR / ".env", override=True)
        api_key = os.getenv("GEMINI_API_KEY", "").strip()
        if not api_key or api_key == "your_api_key_here":
            raise ConfigurationError(
                "Gemini API key is not configured. Please set GEMINI_API_KEY in rag-service/.env."
            )
        return genai.Client(api_key=api_key)

    def is_api_key_configured(self) -> bool:
        load_dotenv(BASE_DIR / ".env", override=True)
        api_key = os.getenv("GEMINI_API_KEY", "").strip()
        return bool(api_key and api_key != "your_api_key_here")

    def _embed_texts(
        self, texts: List[str], task_type: str = "RETRIEVAL_DOCUMENT"
    ) -> List[List[float]]:
        client = self._get_genai_client()
        embeddings: List[List[float]] = []

        batch_size = 20
        for idx in range(0, len(texts), batch_size):
            batch = texts[idx : idx + batch_size]
            response = client.models.embed_content(
                model=self.embedding_model,
                contents=batch,
                config=types.EmbedContentConfig(task_type=task_type),
            )
            for emb in response.embeddings:
                vector = np.array(emb.values, dtype=np.float32).tolist()
                embeddings.append(vector)

        return embeddings

    def ingest_pdf(self, pdf_path: Path, document_name: str) -> Dict[str, Any]:
        """Extract text from a PDF, generate Gemini embeddings, and persist in ChromaDB."""
        chunks, total_pages = extract_and_chunk_pdf(pdf_path, document_name)

        # Remove older chunks for the same filename before storing fresh embeddings
        self._delete_document_chunks(document_name)

        texts = [chunk.text for chunk in chunks]
        embeddings = self._embed_texts(texts, task_type="RETRIEVAL_DOCUMENT")

        ids = [
            f"{document_name}::p{chunk.page_number}::c{chunk.chunk_index}"
            for chunk in chunks
        ]
        metadatas = [
            {
                "document_name": chunk.document_name,
                "page_number": chunk.page_number,
                "chunk_index": chunk.chunk_index,
            }
            for chunk in chunks
        ]

        self.collection.add(
            ids=ids,
            documents=texts,
            embeddings=embeddings,
            metadatas=metadatas,
        )

        return {
            "message": f"Uploaded and indexed '{document_name}' successfully.",
            "documentName": document_name,
            "pagesProcessed": total_pages,
            "chunksStored": len(chunks),
        }

    def _delete_document_chunks(self, document_name: str) -> None:
        existing = self.collection.get(
            where={"document_name": document_name},
            include=[],
        )
        existing_ids = existing.get("ids") or []
        if existing_ids:
            self.collection.delete(ids=existing_ids)

    def delete_document(self, document_name: str) -> Dict[str, Any]:
        safe_name = Path(document_name).name
        pdf_path = self.documents_dir / safe_name

        self._delete_document_chunks(safe_name)

        if pdf_path.exists():
            pdf_path.unlink()
        else:
            raise FileNotFoundError(f"Document '{safe_name}' not found.")

        return {
            "message": f"Deleted '{safe_name}' successfully.",
            "documentName": safe_name,
        }

    def list_documents(self) -> Dict[str, Any]:
        """List uploaded PDF files along with their indexed chunk counts."""
        chunk_counts: Dict[str, int] = defaultdict(int)
        page_sets: Dict[str, set] = defaultdict(set)

        if self.collection.count() > 0:
            stored = self.collection.get(include=["metadatas"])
            for meta in stored.get("metadatas") or []:
                if not meta:
                    continue
                doc_name = meta.get("document_name")
                if doc_name:
                    chunk_counts[doc_name] += 1
                    if meta.get("page_number") is not None:
                        page_sets[doc_name].add(int(meta["page_number"]))

        documents = []
        for pdf_file in sorted(self.documents_dir.glob("*.pdf")):
            name = pdf_file.name
            documents.append(
                {
                    "documentName": name,
                    "sizeBytes": pdf_file.stat().st_size,
                    "chunksIndexed": chunk_counts.get(name, 0),
                    "pagesIndexed": len(page_sets.get(name, set())),
                }
            )

        return {
            "documents": documents,
            "totalDocuments": len(documents),
            "totalChunks": self.collection.count(),
        }

    def _retrieve_relevant_chunks(
        self, question: str, top_k: int = 5
    ) -> List[Dict[str, Any]]:
        total_chunks = self.collection.count()
        if total_chunks == 0:
            return []

        query_embedding = self._embed_texts(
            [question], task_type="RETRIEVAL_QUERY"
        )[0]

        results = self.collection.query(
            query_embeddings=[query_embedding],
            n_results=min(top_k, total_chunks),
            include=["documents", "metadatas", "distances"],
        )

        documents = (results.get("documents") or [[]])[0]
        metadatas = (results.get("metadatas") or [[]])[0]
        distances = (results.get("distances") or [[]])[0]

        retrieved: List[Dict[str, Any]] = []
        for text, meta, distance in zip(documents, metadatas, distances):
            if distance is not None and distance <= self.SIMILARITY_DISTANCE_THRESHOLD:
                retrieved.append(
                    {
                        "text": text,
                        "documentName": meta.get("document_name", "Unknown"),
                        "pageNumber": int(meta.get("page_number", 1)),
                        "distance": float(distance),
                    }
                )

        return retrieved

    def ask_question(
        self,
        question: str,
        history: Optional[List[Dict[str, str]]] = None,
    ) -> Dict[str, Any]:
        """Answer user questions using hybrid RAG (event PDFs + general AI knowledge)."""
        cleaned_question = question.strip()
        if not cleaned_question:
            raise ValueError("Question cannot be empty.")

        retrieved_chunks = self._retrieve_relevant_chunks(cleaned_question)

        # Track valid (documentName, pageNumber) pairs so sources can never be fabricated
        valid_pairs = {
            (chunk["documentName"], chunk["pageNumber"])
            for chunk in retrieved_chunks
        }

        context_block = "No relevant excerpts were retrieved from uploaded event PDFs."
        if retrieved_chunks:
            formatted_chunks = []
            for idx, chunk in enumerate(retrieved_chunks, start=1):
                formatted_chunks.append(
                    f"[Excerpt {idx} | Document: {chunk['documentName']} | Page: {chunk['pageNumber']}]\n"
                    f"{chunk['text']}"
                )
            context_block = "\n\n".join(formatted_chunks)

        history_lines: List[str] = []
        if history:
            for msg in history[-6:]:
                role = msg.get("role", "user")
                content = (msg.get("content") or "").strip()
                if content:
                    label = "User" if role == "user" else "Assistant"
                    history_lines.append(f"{label}: {content}")
        history_block = (
            "\n".join(history_lines) if history_lines else "No prior messages."
        )

        system_instruction = (
            "You are the AI Event Assistant for an Event Management System.\n"
            "You operate in a HYBRID mode:\n"
            "1. For event-specific questions (venues, schedules, rules, guidelines, registration steps, "
            "eligibility, fees, prizes, contacts, or specific uploaded events), rely strictly on the "
            "retrieved event document excerpts.\n"
            "2. For general conceptual or preparation questions (for example: 'What is a hackathon?', "
            "'How should I prepare for a hackathon?', 'What should I bring to a coding competition?'), "
            "answer directly using your general knowledge even if no event PDF covers it.\n"
            "3. For questions that benefit from both, combine verified details from the retrieved excerpts "
            "with helpful general advice, clearly distinguishing verified event details from general guidance.\n"
            "4. NEVER invent or guess specific event details such as dates, venues, times, registration fees, "
            "schedules, rules, or contact information. If the user asks about a specific event detail that "
            "is NOT present in the retrieved excerpts, clearly inform the user that this specific information "
            "could not be found in the uploaded event documents.\n"
            "5. Respond ONLY with a valid JSON object matching this schema:\n"
            "{\n"
            '  "answer": "clear natural-language response",\n'
            '  "used_documents": true or false,\n'
            '  "cited_sources": [{"document_name": "exact filename", "page_number": 1}]\n'
            "}\n"
            "Rules for used_documents and cited_sources:\n"
            "- Set used_documents to true ONLY when you actually used information from the retrieved excerpts.\n"
            "- Set used_documents to false and cited_sources to [] when answering purely from general knowledge "
            "or when the requested specific event info was not found.\n"
            "- Only include exact document_name and page_number values present in the retrieved excerpts."
        )

        user_prompt = (
            f"Recent Conversation:\n{history_block}\n\n"
            f"Retrieved Event Document Excerpts:\n{context_block}\n\n"
            f"User Question: {cleaned_question}"
        )

        client = self._get_genai_client()
        response = None
        last_exc: Optional[Exception] = None
        for attempt in range(2):
            try:
                response = client.models.generate_content(
                    model=self.generation_model,
                    contents=user_prompt,
                    config=types.GenerateContentConfig(
                        system_instruction=system_instruction,
                        temperature=0.2,
                        response_mime_type="application/json",
                    ),
                )
                break
            except ConfigurationError:
                raise
            except Exception as exc:
                last_exc = exc
                if attempt == 0:
                    time.sleep(0.5)
                    continue
                raise last_exc

        raw_text = (response.text or "").strip()
        parsed = self._parse_model_json(raw_text)

        answer = (parsed.get("answer") or "").strip()
        if not answer:
            answer = (
                "I could not generate a response right now. Please try rephrasing your question."
            )

        used_documents = bool(parsed.get("used_documents", False))
        raw_citations = parsed.get("cited_sources") or []

        # Validate every citation against actual retrieved chunks
        pages_by_doc: Dict[str, set] = defaultdict(set)
        if used_documents and retrieved_chunks:
            for item in raw_citations:
                if not isinstance(item, dict):
                    continue
                doc_name = item.get("document_name")
                page_num = item.get("page_number")
                if doc_name is not None and page_num is not None:
                    try:
                        pair = (str(doc_name), int(page_num))
                        if pair in valid_pairs:
                            pages_by_doc[pair[0]].add(pair[1])
                    except (TypeError, ValueError):
                        continue

        sources = [
            {
                "documentName": doc_name,
                "pages": sorted(pages),
            }
            for doc_name, pages in sorted(pages_by_doc.items())
        ]

        found_in_documents = used_documents and len(sources) > 0

        return {
            "answer": answer,
            "foundInDocuments": found_in_documents,
            "sources": sources,
        }

    @staticmethod
    def _parse_model_json(raw_text: str) -> Dict[str, Any]:
        if not raw_text:
            return {}
        try:
            return json.loads(raw_text)
        except json.JSONDecodeError:
            # Attempt to extract JSON object if wrapped in markdown fences
            start = raw_text.find("{")
            end = raw_text.rfind("}")
            if start != -1 and end > start:
                try:
                    return json.loads(raw_text[start : end + 1])
                except json.JSONDecodeError:
                    pass
            return {
                "answer": raw_text,
                "used_documents": False,
                "cited_sources": [],
            }
