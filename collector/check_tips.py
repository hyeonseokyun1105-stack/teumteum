"""저장된 팁을 모두 다시 검사한다. 원문을 새로 내려받아 근거 문장이 아직 있는지도 대조한다."""
import json
import sys

from collect import CX, FEEDS, codex_changelog, fetch, read_doc
from common import TIPS_FILE, check_tip, is_duplicate, load

REL = "https://github.com/anthropics/claude-code/releases/tag/"
LOG = "https://developers.openai.com/codex/changelog/"


def original(url, cache):
    """팁의 주소에 해당하는 원문. 같은 문서는 한 번만 내려받는다."""
    page = url.split("#")[0]
    if "/releases/tag/" in url and not url.startswith(REL):
        if "feeds" not in cache:
            cache["feeds"] = {i["url"]: i["text"] for address, parse in FEEDS[2:] for i in parse(fetch(address))}
        return cache["feeds"].get(url, "")
    if page.startswith(REL):
        page = "https://api.github.com/repos/anthropics/claude-code/releases?per_page=100"
    elif page == LOG:
        page = CX + "changelog/rss.xml"
    elif page not in cache:
        cache[page] = read_doc(page)
    if page not in cache:
        text = fetch(page)
        if "api.github.com" in page:
            cache[page] = {r["html_url"]: r["body"] for r in json.loads(text)}
        else:
            cache[page] = {i["url"]: i["text"] for i in codex_changelog(text)}
    found = cache[page]
    return found if isinstance(found, str) else found.get(url, "")


def main():
    tips, cache, failed = load(TIPS_FILE, {"tips": []})["tips"], {}, 0
    for index, tip in enumerate(tips):
        problem = check_tip(tip, original(tip["url"], cache)) or is_duplicate(tip, tips[:index])
        if problem:
            failed += 1
            print(f"[불합격] {tip['title']}: {problem}")
    print(f"합격 {len(tips) - failed}개, 불합격 {failed}개")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
