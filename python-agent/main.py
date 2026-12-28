import os
import re
from typing import TypedDict

import httpx
from fastapi import FastAPI
from langgraph.graph import END, StateGraph
from pydantic import BaseModel

import rag


class AgentState(TypedDict):
    question: str
    tenant_id: int
    route: str
    answer: str
    citations: list[dict]
    reviewed: bool


def router_node(state: AgentState) -> AgentState:
    q = state["question"]
    route = "refuse" if len(q.strip()) < 2 else "rag"
    return {**state, "route": route}


def rag_node(state: AgentState) -> AgentState:
    hits = rag.retrieve(state["tenant_id"], state["question"])
    if not hits:
        return {**state, "answer": "知识库里没有找到相关内容。", "citations": []}
    context = "\n\n".join(f"[{i + 1}] {h['text']}" for i, h in enumerate(hits))
    resp = httpx.post(
        "https://api.siliconflow.cn/v1/chat/completions",
        headers={"Authorization": f"Bearer {os.environ['SILICONFLOW_API_KEY']}"},
        json={"model": "deepseek-ai/DeepSeek-V3", "temperature": 0.2, "messages": [
            {"role": "system", "content":
                "只根据下面资料回答，资料里没有就说不知道。每句话末尾标引用编号如 [1]。"},
            {"role": "user", "content": f"资料：\n{context}\n\n问题：{state['question']}"},
        ]},
        timeout=60,
    )
    resp.raise_for_status()
    answer = resp.json()["choices"][0]["message"]["content"]
    citations = [{"index": i + 1, "title": h["title"], "score": h["score"]}
                 for i, h in enumerate(hits)]
    return {**state, "answer": answer, "citations": citations}


def review_node(state: AgentState) -> AgentState:
    used = {int(n) for n in re.findall(r"\[(\d+)\]", state["answer"])}
    valid = {c["index"] for c in state["citations"]}
    ok = used <= valid and bool(state["answer"].strip())
    return {**state, "reviewed": ok}


def refuse_node(state: AgentState) -> AgentState:
    return {**state, "answer": "问题太短，请补充完整。",
            "citations": [], "reviewed": True}


graph = StateGraph(AgentState)
graph.add_node("router", router_node)
graph.add_node("rag", rag_node)
graph.add_node("review", review_node)
graph.add_node("refuse", refuse_node)
graph.set_entry_point("router")
graph.add_conditional_edges("router", lambda s: s["route"],
                            {"rag": "rag", "refuse": "refuse"})
graph.add_edge("rag", "review")
graph.add_edge("review", END)
graph.add_edge("refuse", END)
agent = graph.compile()

app = FastAPI(title="python-agent")


class ChatRequest(BaseModel):
    question: str
    tenant_id: int
    user_id: int


class IngestRequest(BaseModel):
    tenant_id: int
    title: str
    text: str


@app.post("/v1/kb/documents")
def ingest_document(req: IngestRequest):
    n = rag.ingest(req.tenant_id, req.title, req.text)
    return {"code": 0, "data": {"chunks": n}}


@app.post("/v1/agent/chat")
def chat(req: ChatRequest):
    result = agent.invoke({"question": req.question, "tenant_id": req.tenant_id,
                           "route": "", "answer": "", "citations": [],
                           "reviewed": False})
    return {"code": 0, "data": result}
