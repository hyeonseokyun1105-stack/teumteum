"""수집기와 기본 팁 만들기가 함께 쓰는 검사 규칙."""
import difflib
import json
import re
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parent.parent
TIPS_FILE = ROOT / "data" / "tips.json"
STATE_FILE = ROOT / "collector" / "state.json"

# 공식 출처만 허용한다. 앱(Tip.kt)에도 같은 목록이 있다.
ALLOWED_HOSTS = {
    "code.claude.com", "github.com", "learn.chatgpt.com", "developers.openai.com",
}
TOOLS = {"claude", "codex"}
KINDS = {"howto", "new"}
LIMITS = {"title": 26, "body": 130, "try": 90}

# 사람이 쓴 글처럼 보이지 않게 만드는 표현들
BANNED = re.compile(r"[\U0001F300-\U0001FAFF\u2600-\u27BF—–“”‘’]|혁신적|획기적|놀라운|극대화|여정|\*\*")


def squash(text):
    """공백과 강조 기호 차이를 무시하고 비교하려고 글자를 정리한다."""
    text = text.replace("’", "'").replace("‘", "'").replace("“", '"').replace("”", '"')
    return re.sub(r"\s+", " ", re.sub(r"[*`]", "", text)).strip().lower()


def check_tip(tip, source_text=None):
    """문제가 있으면 이유를, 없으면 None을 돌려준다."""
    for key in ("id", "tool", "kind", "title", "body", "url", "date"):
        if not isinstance(tip.get(key), str) or not tip[key].strip():
            return f"{key} 없음"
    if tip["tool"] not in TOOLS or tip["kind"] not in KINDS:
        return "tool 또는 kind 값이 잘못됨"
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", tip["date"]):
        return "날짜 형식이 잘못됨"
    url = urlparse(tip["url"])
    if url.scheme != "https" or url.hostname not in ALLOWED_HOSTS:
        return "허용하지 않은 출처"
    for key, limit in LIMITS.items():
        text = tip.get(key, "")
        if not isinstance(text, str) or len(text) > limit:
            return f"{key} 길이 초과"
        if BANNED.search(text):
            return f"{key}에 쓰지 않기로 한 표현이 있음"
    if not re.search(r"[가-힣]", tip["title"]) or not re.search(r"[가-힣]", tip["body"]):
        return "한국어가 아님"
    if source_text is not None:
        quote = squash(tip.get("quote") or "")
        if len(quote) < 20 or quote not in squash(source_text):
            return "근거 문장이 원문에 없음"
    return None


def is_duplicate(tip, tips):
    return any(
        old["id"] == tip["id"]
        or difflib.SequenceMatcher(None, old["title"], tip["title"]).ratio() > 0.75
        or difflib.SequenceMatcher(None, old["body"], tip["body"]).ratio() > 0.75
        for old in tips
    )


def public(tip):
    """앱에 필요한 항목만 남긴다."""
    out = {k: tip[k].strip() for k in ("id", "tool", "kind", "title", "body", "url", "date")}
    if (tip.get("try") or "").strip():
        out["try"] = tip["try"].strip()
    return out


def load(path, default):
    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else default


def save(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps(value, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    temp.replace(path)
