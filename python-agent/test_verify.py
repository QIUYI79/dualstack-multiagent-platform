import verify

SOURCES = [
    {"index": 1, "title": "员工手册",
     "text": "# 年假\n入职满一年享年假5天，满五年10天。"},
    {"index": 2, "title": "员工手册",
     "text": "# 报销\n差旅报销需在出差结束后7天内提交发票。"},
]

CASES = [
    ("真答案应通过", "入职满一年享年假5天[1]。", True),
    ("改数字应拦截", "入职满一年享年假30天[1]。", False),
    ("张冠李戴应拦截", "差旅报销需在出差结束后7天内提交发票[1]。", False),
    ("带数字无引用应拦截", "年假有5天。", False),
]

for name, answer, expect_ok in CASES:
    result = verify.verify_answer(answer, SOURCES)
    scores = [c["score"] for c in result["claims"]]
    status = "PASS" if result["ok"] == expect_ok else "FAIL"
    print(f"{status} {name}: ok={result['ok']} scores={scores} "
          f"reasons={[c['reason'] for c in result['claims'] if c['reason']]}")