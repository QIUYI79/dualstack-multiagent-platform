import math
import os
import re

import rag

# 语义相似度门槛：先给 0.5，验收时看 review_detail 里的真实分数再调，
# 调整只改环境变量 VERIFY_THRESHOLD，不用改代码。
THRESHOLD = float(os.environ.get("VERIFY_THRESHOLD", "0.5"))

_NUM = re.compile(r"\d+(?:\.\d+)?")
_CITE = re.compile(r"\[(\d+)\]")
_SENT = re.compile(r"[^。！？\n]+[。！？]?")


def _numbers(text: str) -> set[str]:
    out = set()
    for n in _NUM.findall(text):
        out.add(n[:-2] if n.endswith(".0") else n)
    return out


def _cosine(a: list[float], b: list[float]) -> float:
    dot = sum(x * y for x, y in zip(a, b))
    na = math.sqrt(sum(x * x for x in a))
    nb = math.sqrt(sum(y * y for y in b))
    return dot / (na * nb) if na and nb else 0.0


def verify_answer(answer: str, sources: list[dict]) -> dict:
    by_index = {s["index"]: s for s in sources}
    claims = []
    for seg in _SENT.findall(answer):
        seg = seg.strip()
        if not seg:
            continue
        cited = [int(n) for n in _CITE.findall(seg)]
        text = _CITE.sub("", seg).strip()
        if text:
            claims.append({"claim": text, "cited": cited})

    texts = [c["claim"] for c in claims]
    src_indexes = sorted({i for c in claims for i in c["cited"] if i in by_index})
    texts += [by_index[i]["text"] for i in src_indexes]
    vectors = rag.embed_texts(texts) if texts else []
    claim_vec = vectors[:len(claims)]
    src_vec = {idx: vectors[len(claims) + k] for k, idx in enumerate(src_indexes)}

    details, ok_all = [], True
    for claim, vec in zip(claims, claim_vec):
        cited, text = claim["cited"], claim["claim"]
        nums = _numbers(text)
        if not cited:
            ok = not nums
            details.append({"claim": text, "cited": [], "score": None,
                            "numbers_ok": ok, "ok": ok,
                            "reason": "" if ok else "带数字但无引用"})
            ok_all = ok_all and ok
            continue
        if any(i not in by_index for i in cited):
            details.append({"claim": text, "cited": cited, "score": None,
                            "numbers_ok": False, "ok": False,
                            "reason": "引用编号不存在"})
            ok_all = False
            continue
        src_text = "\n".join(by_index[i]["text"] for i in cited)
        numbers_ok = nums <= _numbers(src_text)
        score = max(_cosine(vec, src_vec[i]) for i in cited)
        ok = numbers_ok and score >= THRESHOLD
        reason = "" if ok else ("数字与原文不符" if not numbers_ok
                                else "与被引原文语义不匹配")
        details.append({"claim": text, "cited": cited,
                        "score": round(score, 4), "numbers_ok": numbers_ok,
                        "ok": ok, "reason": reason})
        ok_all = ok_all and ok
    return {"ok": ok_all, "threshold": THRESHOLD, "claims": details}