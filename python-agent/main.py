from typing import TypedDict

from fastapi import FastAPI
from langgraph.graph import END, StateGraph
from pydantic import BaseModel


class AgentState(TypedDict):
    question: str
    route: str
    answer: str
    reviewed: bool


def router_node(state: AgentState) -> AgentState:
    q = state["question"]
    route = "refuse" if len(q.strip()) < 2 else "rag"
    return {**state, "route": route}


def rag_node(state: AgentState) -> AgentState:
    return {**state, "answer": f"[骨架] 已收到问题：{state['question']}"}


def review_node(state: AgentState) -> AgentState:
    ok = bool(state["answer"].strip())
    return {**state, "reviewed": ok}


def refuse_node(state: AgentState) -> AgentState:
    return {**state, "answer": "问题太短，请补充完整。", "reviewed": True}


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


@app.post("/v1/agent/chat")
def chat(req: ChatRequest):
    result = agent.invoke({"question": req.question, "route": "",
                           "answer": "", "reviewed": False})
    return {"code": 0, "data": result}