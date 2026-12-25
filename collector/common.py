"""수집기와 팁 검사가 함께 쓰는 규칙."""
import difflib
import json
import re
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parent.parent
TIPS_FILE = ROOT / "data" / "tips.json"
STATE_FILE = ROOT / "collector" / "state.json"

# 공식 출처만 허용한다.
ALLOWED_HOSTS = {
    "code.claude.com", "github.com", "learn.chatgpt.com", "developers.openai.com",
    "opencode.ai", "geminicli.com", "docs.github.com",
}
# 앱은 이 이름을 팁 파일에서 받아 화면과 설정에 쓴다. 도구를 더해도 앱을 다시 설치하지 않아도 된다.
TOOLS = {"claude": "Claude Code", "codex": "Codex", "opencode": "OpenCode", "gemini": "Gemini CLI", "copilot": "Copilot CLI"}
KINDS = {"howto", "new"}
LIMITS = {"title": 26, "body": 130, "summary": 150, "try": 90}

# 사람이 쓴 글처럼 보이지 않게 만드는 표현들
BANNED = re.compile(r"[\U0001F300-\U0001FAFF\u2600-\u27BF—–“”‘’]|혁신적|획기적|놀라운|극대화|여정|\*\*")


# 설명과 요약의 모든 문장은 '-니다.'로 끝나야 한다.
FORMAL = re.compile(r"니다\.$")


def squash(text):
    """공백과 강조 기호 차이를 무시하고 비교하려고 글자를 정리한다."""
    text = text.replace("’", "'").replace("‘", "'").replace("“", '"').replace("”", '"')
    return re.sub(r"\s+", " ", re.sub(r"[*`]", "", text)).strip().lower()


def check_tip(tip, source_text=None):
    """문제가 있으면 이유를, 없으면 None을 돌려준다."""
    for key in ("id", "tool", "kind", "title", "body", "summary", "url", "date"):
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
    for key in ("body", "summary"):
        if not all(FORMAL.search(s) for s in re.split(r"(?<=[.!?])\s+", tip[key].strip())):
            return f"{key}에 격식체가 아닌 문장이 있음"
    if re.search(r"[요죠]$", tip["title"].strip()):
        return "제목이 격식체가 아님"
    if source_text is not None:
        quote = squash(tip.get("quote") or "")
        if len(quote) < 20 or quote not in squash(source_text):
            return "근거 문장이 원문에 없음"
    return None


def words(text):
    """영어 원문에서 뜻을 담은 낱말만 고른다."""
    return set(re.findall(r"[a-z/][a-z0-9_./-]{3,}", squash(text)))


def same_evidence(a, b):
    """같은 도구의 두 팁이 원문의 같은 문장에서 나왔는지. 한국어를 다르게 써도 원문은 같으므로 가려낼 수 있다."""
    a_words, b_words = words(a.get("quote") or ""), words(b.get("quote") or "")
    shared = len(a_words & b_words)
    return a["tool"] == b["tool"] and shared >= 3 and shared / min(len(a_words), len(b_words)) >= 0.6


def is_duplicate(tip, tips):
    """겹치는 팁이 있으면 이유를, 없으면 None을 돌려준다."""
    for old in tips:
        if old["id"] == tip["id"]:
            return "이미 있는 팁"
        if same_evidence(old, tip):
            return f"'{old['title']}'과 같은 원문에서 나옴"
        for key in ("title", "body", "summary"):
            if difflib.SequenceMatcher(None, old.get(key, ""), tip[key]).ratio() > 0.75:
                return f"'{old['title']}'과 {key}가 비슷함"
    return None


def public(tip):
    """저장할 항목만 남긴다. quote는 앱에 나오지 않지만 다음 수집 때 중복을 가려내는 데 쓴다."""
    out = {k: tip[k].strip() for k in ("id", "tool", "kind", "title", "body", "summary", "url", "date", "quote")}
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
