import hashlib
import io
import os
import uuid

import chromadb
import httpx
from docx import Document
from pypdf import PdfReader

SILICONFLOW_KEY = os.environ["SILICONFLOW_API_KEY"]
EMBED_MODEL = "BAAI/bge-m3"
RERANK_MODEL = "BAAI/bge-reranker-v2-m3"

_client = chromadb.PersistentClient(path="./chroma_data")


def _collection(tenant_id: int):
    return _client.get_or_create_collection(f"tenant_{tenant_id}")


def _embed(texts: list[str]) -> list[list[float]]:
    resp = httpx.post(
        "https://api.siliconflow.cn/v1/embeddings",
        headers={"Authorization": f"Bearer {SILICONFLOW_KEY}"},
        json={"model": EMBED_MODEL, "input": texts},
        timeout=30,
    )
    resp.raise_for_status()
    return [d["embedding"] for d in resp.json()["data"]]


def split_markdown(text: str, max_chars: int = 800) -> list[str]:
    chunks, current = [], ""
    for line in text.splitlines():
        if line.startswith("#") and current.strip():
            chunks.append(current.strip())
            current = line + "\n"
        else:
            current += line + "\n"
    if current.strip():
        chunks.append(current.strip())
    out = []
    for c in chunks:
        while len(c) > max_chars:
            out.append(c[:max_chars])
            c = c[max_chars:]
        out.append(c)
    return [c for c in out if c.strip()]


def parse_file(filename: str, data: bytes) -> str:
    name = filename.lower()
    if name.endswith((".md", ".markdown", ".txt")):
        return data.decode("utf-8", errors="ignore")
    if name.endswith(".pdf"):
        reader = PdfReader(io.BytesIO(data))
        return "\n".join(page.extract_text() or "" for page in reader.pages)
    if name.endswith(".docx"):
        doc = Document(io.BytesIO(data))
        return "\n".join(p.text for p in doc.paragraphs)
    raise ValueError(f"不支持的文件类型: {filename}")


def ingest(tenant_id: int, title: str, text: str) -> dict:
    doc_hash = hashlib.md5(text.encode()).hexdigest()
    col = _collection(tenant_id)
    existing = col.get(where={"doc_hash": doc_hash}, limit=1)
    if existing["ids"]:
        return {"chunks": 0, "duplicate": True}
    chunks = split_markdown(text)
    col.add(
        ids=[uuid.uuid4().hex for _ in chunks],
        embeddings=_embed(chunks),
        documents=chunks,
        metadatas=[{"title": title, "chunk": i, "doc_hash": doc_hash}
                   for i in range(len(chunks))],
    )
    return {"chunks": len(chunks), "duplicate": False}


def retrieve(tenant_id: int, question: str, top_k: int = 3) -> list[dict]:
    col = _collection(tenant_id)
    if col.count() == 0:
        return []
    hits = col.query(
        query_embeddings=_embed([question]),
        n_results=min(10, col.count()),
    )
    docs = hits["documents"][0]
    metas = hits["metadatas"][0]
    resp = httpx.post(
        "https://api.siliconflow.cn/v1/rerank",
        headers={"Authorization": f"Bearer {SILICONFLOW_KEY}"},
        json={"model": RERANK_MODEL, "query": question,
              "documents": docs, "top_n": top_k},
        timeout=30,
    )
    resp.raise_for_status()
    return [{"text": docs[r["index"]],
             "title": metas[r["index"]]["title"],
             "score": r["relevance_score"]}
            for r in resp.json()["results"]]
