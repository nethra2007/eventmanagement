from dataclasses import dataclass
from pathlib import Path
from typing import List
from pypdf import PdfReader


@dataclass
class DocumentChunk:
    text: str
    document_name: str
    page_number: int
    chunk_index: int


def split_text_with_overlap(
    text: str,
    chunk_size: int = 800,
    chunk_overlap: int = 150,
) -> List[str]:
    """Split text into overlapping chunks, preferring natural sentence/word boundaries."""
    cleaned = " ".join(text.split())
    if not cleaned:
        return []

    if len(cleaned) <= chunk_size:
        return [cleaned]

    chunks: List[str] = []
    start = 0
    text_length = len(cleaned)

    while start < text_length:
        end = min(start + chunk_size, text_length)

        if end < text_length:
            # Prefer breaking near the end of a sentence or word
            sentence_break = max(
                cleaned.rfind(". ", start + chunk_size // 2, end),
                cleaned.rfind("? ", start + chunk_size // 2, end),
                cleaned.rfind("! ", start + chunk_size // 2, end),
            )
            if sentence_break != -1:
                end = sentence_break + 1
            else:
                space_break = cleaned.rfind(" ", start + chunk_size // 2, end)
                if space_break != -1:
                    end = space_break

        chunk = cleaned[start:end].strip()
        if chunk:
            chunks.append(chunk)

        if end >= text_length:
            break

        next_start = max(end - chunk_overlap, start + 1)
        start = next_start

    return chunks


def extract_and_chunk_pdf(
    pdf_path: Path,
    document_name: str,
    chunk_size: int = 800,
    chunk_overlap: int = 150,
) -> tuple[List[DocumentChunk], int]:
    """Extract text page-by-page from a PDF and return chunks with page metadata."""
    try:
        reader = PdfReader(str(pdf_path))
    except Exception as exc:
        raise ValueError(f"Unable to read PDF '{document_name}': {exc}") from exc

    if reader.is_encrypted:
        raise ValueError(
            f"PDF '{document_name}' is password-protected and cannot be processed."
        )

    total_pages = len(reader.pages)
    if total_pages == 0:
        raise ValueError(f"PDF '{document_name}' contains no pages.")

    all_chunks: List[DocumentChunk] = []
    chunk_counter = 0

    for page_idx, page in enumerate(reader.pages, start=1):
        try:
            page_text = page.extract_text() or ""
        except Exception:
            page_text = ""

        page_chunks = split_text_with_overlap(
            page_text,
            chunk_size=chunk_size,
            chunk_overlap=chunk_overlap,
        )

        for chunk_text in page_chunks:
            all_chunks.append(
                DocumentChunk(
                    text=chunk_text,
                    document_name=document_name,
                    page_number=page_idx,
                    chunk_index=chunk_counter,
                )
            )
            chunk_counter += 1

    if not all_chunks:
        raise ValueError(
            f"No readable text could be extracted from '{document_name}'. "
            "Scanned image-only PDFs are not supported without OCR."
        )

    return all_chunks, total_pages
