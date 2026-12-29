import hashlib
import os
import tempfile
import uuid

import chromadb
import httpx
from langchain_community.document_loaders import Docx2txtLoader, PyPDFLoader, TextLoader
from langchain_text_splitters import MarkdownHeaderTextSplitter, RecursiveCharacterTextSplitter

SILICONFLOW_KEY = os.environ["SILICONFLOW_API_KEY"]
EMBED_MODEL = "BAAI/bge-m3"
RERANK_MODEL = "BAAI/bge-reranker-v2-m3"

_client = chromadb.PersistentClient(path="./chroma_data")


def _collection(tenant_id: int):
    return _client.get_or_create_collection(f"tenant_{tenant_id}")


def embed_texts(texts: list[str]) -> list[list[float]]:
    resp = httpx.post(
        "https://api.siliconflow.cn/v1/embeddings",
        headers={"Authorization": f"Bearer {SILICONFLOW_KEY}"},
        json={"model": EMBED_MODEL, "input": texts},
        timeout=30,
    )
    resp.raise_for_status()
    return [d["embedding"] for d in resp.json()["data"]]


def split_markdown(text: str, max_chars: int = 800) -> list[str]:
    header_splitter = MarkdownHeaderTextSplitter(
        headers_to_split_on=[("#", "h1"), ("##", "h2"), ("###", "h3")])
    sections = header_splitter.split_text(text)
    if not sections:
        sections = []
        from langchain_core.documents import Document
        sections = [Document(page_content=text)]
    char_splitter = RecursiveCharacterTextSplitter(
        chunk_size=max_chars, chunk_overlap=50)
    chunks = []
    for doc in char_splitter.split_documents(sections):
        content = doc.page_content.strip()
        if content:
            chunks.append(content)
    return chunks


def parse_file(filename: str, data: bytes) -> str:
    name = filename.lower()
    if name.endswith((".md", ".markdown", ".txt")):
        suffix = ".md"
        loader_cls = TextLoader
    elif name.endswith(".pdf"):
        suffix = ".pdf"
        loader_cls = PyPDFLoader
    elif name.endswith(".docx"):
        suffix = ".docx"
        loader_cls = Docx2txtLoader
    else:
        raise ValueError(f"不支持的文件类型: {filename}")
    with tempfile.NamedTemporaryFile(suffix=suffix, delete=False) as f:
        f.write(data)
        path = f.name
    try:
        if loader_cls is TextLoader:
            docs = TextLoader(path, encoding="utf-8").load()
        else:
            docs = loader_cls(path).load()
        return "\n".join(d.page_content for d in docs)
    finally:
        os.unlink(path)


def ingest(tenant_id: int, title: str, text: str) -> dict:
    doc_hash = hashlib.md5(text.encode()).hexdigest()
    col = _collection(tenant_id)
    existing = col.get(where={"doc_hash": doc_hash}, limit=1)
    if existing["ids"]:
        return {"chunks": 0, "duplicate": True}
    chunks = split_markdown(text)
    col.add(
        ids=[uuid.uuid4().hex for _ in chunks],
        embeddings=embed_texts(chunks),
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
        query_embeddings=embed_texts([question]),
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
