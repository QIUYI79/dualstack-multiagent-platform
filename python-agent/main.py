import hashlib
import hmac
import json
import os
import re
from typing import TypedDict

import httpx
from fastapi import FastAPI, File, Form, Header, HTTPException, UploadFile
from langgraph.graph import END, StateGraph
from pydantic import BaseModel

import rag
import tools
import verify

LLM_URL = "https://api.siliconflow.cn/v1/chat/completions"
LLM_MODEL = "deepseek-ai/DeepSeek-V3"
INTERNAL_SECRET = os.environ.get("INTERNAL_SECRET", "dev-internal-secret")


def llm(messages: list[dict], temperature: float = 0.2) -> str:
    resp = httpx.post(
        LLM_URL,
        headers={"Authorization": f"Bearer {os.environ['SILICONFLOW_API_KEY']}"},
        json={"model": LLM_MODEL, "temperature": temperature, "messages": messages},
        timeout=60,
    )
    resp.raise_for_status()
    return resp.json()["choices"][0]["message"]["content"]


class AgentState(TypedDict):
    question: str
    tenant_id: int
    route: str
    answer: str
    citations: list[dict]
    sources: list[dict]
    review_detail: dict
    verdict: str
    attempts: int
    reviewed: bool


def router_node(state: AgentState) -> AgentState:
    q = state["question"].strip()
    if len(q) < 2:
        return {**state, "route": "refuse"}
    out = llm([
        {"role": "system", "content":
            "判断问题类型，只回一个词：查知识库资料回 rag，需要算术计算回 tool，无关闲聊或无法处理回 refuse。"},
        {"role": "user", "content": q},
    ], temperature=0)
    route = out.strip().lower()
    if route not in ("rag", "tool", "refuse"):
        route = "rag"
    return {**state, "route": route}


def rag_node(state: AgentState) -> AgentState:
    hits = rag.retrieve(state["tenant_id"], state["question"])
    if not hits:
        return {**state, "answer": "知识库里没有找到相关内容。",
                "citations": [], "sources": []}
    context = "\n\n".join(f"[{i + 1}] {h['text']}" for i, h in enumerate(hits))
    answer = llm([
        {"role": "system", "content":
            "只根据下面资料回答，资料里没有就说不知道。每句话末尾标引用编号如 [1]。"},
        {"role": "user", "content": f"资料：\n{context}\n\n问题：{state['question']}"},
    ])
    citations = [{"index": i + 1, "title": h["title"], "score": h["score"]}
                 for i, h in enumerate(hits)]
    sources = [{"index": i + 1, "title": h["title"], "text": h["text"]}
               for i, h in enumerate(hits)]
    return {**state, "answer": answer, "citations": citations,
            "sources": sources}


def tool_node(state: AgentState) -> AgentState:
    expr = llm([
        {"role": "system", "content":
            "把问题转成一个算术表达式，只输出表达式本身，如 (3+5)*2，不要解释。"},
        {"role": "user", "content": state["question"]},
    ], temperature=0).strip()
    try:
        result = tools.calc(expr)
        answer = f"{expr} = {result}"
    except Exception:
        answer = "这个计算我处理不了，请换个问法。"
    return {**state, "answer": answer, "citations": [], "sources": []}


def review_node(state: AgentState) -> AgentState:
    if state["route"] == "rag" and state["citations"]:
        used = {int(n) for n in re.findall(r"\[(\d+)\]", state["answer"])}
        valid = {c["index"] for c in state["citations"]}
        detail = {}
        ok = bool(used) and used <= valid
        if ok:
            detail = verify.verify_answer(state["answer"], state["sources"])
            ok = detail["ok"]
        if not ok:
            if state["attempts"] < 1:
                return {**state, "verdict": "retry", "reviewed": False,
                        "review_detail": detail,
                        "attempts": state["attempts"] + 1}
            return {**state, "verdict": "refuse", "reviewed": False,
                    "review_detail": detail,
                    "answer": "答案未通过引用校验，已拦截，请换个问法或补充知识库。"}
        return {**state, "verdict": "accept", "reviewed": True,
                "review_detail": detail}
    ok = bool(state["answer"].strip())
    return {**state, "verdict": "accept" if ok else "refuse", "reviewed": ok}


def refuse_node(state: AgentState) -> AgentState:
    return {**state, "answer": "这个问题我处理不了，请换个问法。",
            "citations": [], "sources": [], "verdict": "refuse",
            "reviewed": True}


def after_review(state: AgentState) -> str:
    return "rag" if state["verdict"] == "retry" else "end"


graph = StateGraph(AgentState)
graph.add_node("router", router_node)
graph.add_node("rag", rag_node)
graph.add_node("tool", tool_node)
graph.add_node("review", review_node)
graph.add_node("refuse", refuse_node)
graph.set_entry_point("router")
graph.add_conditional_edges("router", lambda s: s["route"],
                            {"rag": "rag", "tool": "tool", "refuse": "refuse"})
graph.add_edge("rag", "review")
graph.add_edge("tool", "review")
graph.add_conditional_edges("review", after_review, {"rag": "rag", "end": END})
graph.add_edge("refuse", END)
agent = graph.compile()

app = FastAPI(title="python-agent")


class ChatRequest(BaseModel):
    question: str
    tenant_id: int
    user_id: int


def canonical(payload: dict) -> bytes:
    return json.dumps(payload, sort_keys=True, ensure_ascii=False,
                      separators=(",", ":")).encode()


def verify_sign(body: bytes, x_sign: str):
    expect = hmac.new(INTERNAL_SECRET.encode(), body, hashlib.sha256).hexdigest()
    if not hmac.compare_digest(expect, x_sign):
        raise HTTPException(status_code=401, detail="bad signature")


@app.post("/v1/kb/documents")
async def ingest_document(tenant_id: int = Form(...),
                          file: UploadFile = File(...),
                          x_sign: str = Header(default="")):
    verify_sign(canonical({"tenant_id": tenant_id, "filename": file.filename}), x_sign)
    data = await file.read()
    try:
        text = rag.parse_file(file.filename, data)
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    result = rag.ingest(tenant_id, file.filename, text)
    return {"code": 0, "data": result}


@app.post("/v1/agent/chat")
def chat(req: ChatRequest,
         x_sign: str = Header(default=""),
         x_trace_id: str = Header(default="")):
    verify_sign(canonical(req.model_dump()), x_sign)
    result = agent.invoke({"question": req.question, "tenant_id": req.tenant_id,
                           "route": "", "answer": "", "citations": [],
                           "sources": [], "review_detail": {},
                           "verdict": "", "attempts": 0, "reviewed": False})
    return {"code": 0, "data": result, "trace_id": x_trace_id}
