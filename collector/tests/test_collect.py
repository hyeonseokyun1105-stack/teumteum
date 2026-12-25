import json
import os
import sys
import tempfile
import threading
import unittest
from datetime import date
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import collect
import common

TODAY = date(2026, 12, 24)
RELEASES = json.dumps([
    {"tag_name": "v9", "html_url": "https://github.com/a/b/releases/tag/v9", "published_at": "2026-12-23T01:00:00Z",
     "body": "- Added `/hello` to greet every user when a session starts\n- Added Bedrock thing\n- Fixed typo"},
    {"tag_name": "v8", "html_url": "https://github.com/a/b/releases/tag/v8", "published_at": "2026-10-01T01:00:00Z",
     "body": "- Added an old feature nobody should see today"},
])
RSS = """<rss><channel><item><title>Codex app</title><link>https://developers.openai.com/codex/changelog/#x1</link>
<pubDate>Tue, 22 Dec 2026 00:00:00 GMT</pubDate><content:encoded># Codex app
### New features
- Open a CSV file to preview it as a table &amp; edit it in the same tab.
### Performance improvements and bug fixes
- secret bugfix</content:encoded></item>
<item><title>ChatGPT for iOS</title><link>https://developers.openai.com/codex/changelog/#x2</link>
<pubDate>Tue, 22 Dec 2026 00:00:00 GMT</pubDate><content:encoded>### New features
- Something only for iOS that we do not want to read here.</content:encoded></item></channel></rss>"""
DOC = "Ask Claude to interview you before building something new. " * 5


def fake_get(url):
    """Claude Code와 Codex에만 새 소식이 있는 날."""
    if "api.github.com" in url:
        return RELEASES if "anthropics" in url else "[]"
    return RSS if url.endswith("rss.xml") else "# Gemini CLI release notes" if "changelogs" in url else DOC


def release(tag, day, body, **more):
    return {"tag_name": tag, "html_url": f"https://github.com/a/b/releases/tag/{tag}", "published_at": day + "T01:00:00Z", "body": body, **more}


GOOD = {"source": 1, "title": "시작할 때 인사하는 명령", "body": "대화를 열 때 /hello를 입력하면 인사합니다.",
        "summary": "대화를 시작할 때 모든 사용자에게 인사하는 명령이 추가되었습니다.",
        "try": "/hello", "quote": "Added /hello to greet every user when a session starts"}


class CollectTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.tips, self.state = Path(folder.name, "tips.json"), Path(folder.name, "state.json")
        for patch in (mock.patch.object(collect, "TIPS_FILE", self.tips), mock.patch.object(collect, "STATE_FILE", self.state),
                      mock.patch.dict(os.environ, {"BAZE_API_KEY": "test"})):
            patch.start()
            self.addCleanup(patch.stop)

    def run_with(self, drafts, get=fake_get):
        self.asked = 0

        def ask(sources, known, key):
            self.asked += 1
            return drafts
        return collect.run(TODAY, get, ask)

    def test_gather_filters(self):
        sources, errors = collect.gather({"seen": [], "docs": {}}, TODAY, fake_get)
        self.assertEqual([], errors)
        self.assertEqual(["cc-v9", "cx-x1", "doc"], [s["key"] for s in sources])
        self.assertNotIn("Bedrock", sources[0]["text"])
        self.assertIn("table & edit", sources[1]["text"])
        self.assertNotIn("secret", sources[1]["text"])

    def test_other_harness_feeds(self):
        opencode = json.dumps([release("v2", "2026-12-22", "### Highlights\n\n- **Export**: Save a session as Markdown. ([#1](https://x/1), [#2](https://x/2))\n\n### Core\n- Add internals"),
                               release("cli-rs", "2026-12-23", "### Highlights\n- Preview only", prerelease=True)])
        found = list(collect.opencode_releases(opencode))
        self.assertEqual([("oc-v2", "- **Export**: Save a session as Markdown.")], [(i["key"], i["text"]) for i in found])
        copilot = json.dumps([release("v1", "2026-12-22", "2026-12-22\n\n- Save folder access with `/add-dir`.\n- Fix a crash\n- Let organizations choose")])
        self.assertEqual(["- Save folder access with `/add-dir`."], [i["text"] for i in collect.copilot_releases(copilot)])
        gemini = ("# Notes\n\n## Announcements: v0.9.0 - 2026-12-15\n\n- **Plan:** Start with\n  a plan\n  ([#1](https://x/1) by\n  @someone,\n  [#2](https://x/2) by\n  @other-one).\n"
                  "\n## Announcements: v0.8.0 - 2026-12-08\n\n- **Old:** thing\n")
        found = list(collect.gemini_changelog(gemini))
        self.assertEqual(["gm-v0.9.0", "gm-v0.8.0"], [i["key"] for i in found])
        self.assertEqual("- **Plan:** Start with\n  a plan.", found[0]["text"])

    def test_busy_tool_does_not_crowd_out_others(self):
        def get(url):
            if "anthropics" in url:
                return json.dumps([release(f"v{n}", "2026-12-23", f"- Added feature number {n}") for n in range(9)])
            if "copilot-cli" in url and "api.github.com" in url:
                return json.dumps([release("v1", "2026-12-10", "- Save folder access")])
            return fake_get(url)
        keys = [s["key"] for s in collect.gather({"seen": [], "docs": {}}, TODAY, get)[0]]
        self.assertEqual(collect.MAX_SOURCES, len(keys))
        self.assertTrue({"cx-x1", "cp-v1", "doc"} <= set(keys))

    def test_doc_addresses_and_front_matter(self):
        self.assertEqual("https://opencode.ai/docs/agents.md", collect.raw_address("https://opencode.ai/docs/agents/"))
        self.assertTrue(collect.raw_address("https://geminicli.com/docs/cli/rewind/").endswith("/main/docs/cli/rewind.md"))
        self.assertIn("pathname=/en/copilot/x", collect.raw_address(collect.CP + "x"))
        text = "# Title\nfirst\n```\n# comment\n```"
        self.assertEqual(text, collect.read_doc("https://opencode.ai/docs/agents/", lambda url: text))
        self.assertEqual("\n# Title", collect.read_doc("https://opencode.ai/docs/agents/", lambda url: "> note\n# Title"))

    def test_good_tip_saved_and_not_repeated(self):
        self.assertEqual(0, self.run_with([GOOD]))
        data = json.loads(self.tips.read_text("utf-8"))
        self.assertEqual("2026-12-23", data["tips"][0]["date"])
        self.run_with([GOOD])
        self.assertEqual(1, len(json.loads(self.tips.read_text("utf-8"))["tips"]))

    def test_bad_drafts_dropped(self):
        bad = [{**GOOD, "quote": "Added a feature that is not written anywhere"}, {**GOOD, "source": 99},
               {**GOOD, "title": "가" * 40}, {**GOOD, "body": "정말 놀라운 기능입니다."}, {**GOOD, "body": "이제 인사해요. 편리합니다."},
               {**GOOD, "summary": ""}, {**GOOD, "title": "이제 인사해 줘요"}, {**GOOD, "title": None}]
        self.assertEqual(0, self.run_with(bad))
        self.assertFalse(self.tips.exists())

    def test_same_source_sentence_is_duplicate_even_if_reworded(self):
        old = {**GOOD, "id": "a", "tool": "claude"}
        new = {"id": "b", "tool": "claude", "title": "전혀 다른 제목", "body": "완전히 새로 쓴 설명입니다.",
               "summary": "문장도 모두 바꾸었습니다.", "quote": "`/hello` to greet every user when a session starts"}
        self.assertIn("같은 원문", common.is_duplicate(new, [old]))
        self.assertIsNone(common.is_duplicate({**new, "quote": "Open a CSV file to preview it as a table"}, [old]))
        self.assertIsNone(common.is_duplicate({**new, "tool": "codex"}, [old]))

    def test_one_broken_source_does_not_stop_the_rest(self):
        def get(url):
            if "api.github.com" in url:
                raise OSError("down")
            return fake_get(url)
        self.assertEqual(0, self.run_with([], get))
        self.assertIn("cx-x1", self.state.read_text("utf-8"))

    def test_all_sources_down(self):
        def get(url):
            raise OSError("down")
        self.assertEqual(1, self.run_with([], get))
        self.assertEqual(0, self.asked)

    def test_ai_failure_keeps_sources_for_tomorrow(self):
        def ask(*_):
            raise RuntimeError("402")
        with self.assertRaises(RuntimeError):
            collect.run(TODAY, fake_get, ask)
        self.assertFalse(self.state.exists())

    def test_rejected_key_is_only_a_warning(self):
        def ask(*_):
            raise collect.KeyRejected("401")
        self.assertEqual(0, collect.run(TODAY, fake_get, ask))
        self.assertFalse(self.state.exists())
        self.assertFalse(self.tips.exists())

    def test_no_new_sources_no_ai_call(self):
        docs = {url: {"used": "2026-12-23"} for _, url in collect.DOCS}
        self.state.write_text(json.dumps({"seen": ["cc-v9", "cx-x1"], "docs": docs}))
        self.assertEqual(0, self.run_with([GOOD]))
        self.assertEqual(0, self.asked)

    def test_key_is_cleaned(self):
        for text in ("abc", " abc\n", '"abc"', "BAZE_API_KEY=abc", "BAZE_API_KEY = 'abc'", "Bearer abc", "\x16abc", "\u200babc\ufeff"):
            self.assertEqual("abc", collect.clean_key(text))

    def test_key_description_never_leaks_key(self):
        text = collect.describe_key("sk-proj-SECRETSECRETSECRET")
        self.assertIn("OpenAI", text)
        self.assertNotIn("SECRET", text)

    def test_old_news_expires_but_howto_stays(self):
        tips = [{"kind": "new", "date": "2026-09-01"}, {"kind": "howto", "date": "2026-01-01"}]
        self.assertEqual(["howto"], [t["kind"] for t in collect.tidy(tips, TODAY)])

    def test_http_request_shape(self):
        seen = {}

        class Handler(BaseHTTPRequestHandler):
            def do_POST(self):
                seen.update(path=self.path, auth=self.headers["Authorization"],
                            body=json.loads(self.rfile.read(int(self.headers["Content-Length"]))))
                reply = json.dumps({"choices": [{"message": {"content": "```json\n" + json.dumps({"tips": [GOOD]}) + "\n```"}}]}).encode()
                self.send_response(200)
                self.end_headers()
                self.wfile.write(reply)

            def log_message(self, *_):
                pass
        server = HTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        with mock.patch.object(collect, "BAZE_URL", f"http://127.0.0.1:{server.server_port}/v1/gateway"):
            tips = collect.ask_baze([{"tool": "claude", "date": "2026-12-23", "text": "t"}], [], "k")
        self.assertEqual("/v1/gateway/chat/completions/", seen["path"])
        self.assertEqual("Bearer k", seen["auth"])
        self.assertTrue(seen["body"]["response_format"]["json_schema"]["strict"])
        self.assertEqual(GOOD["title"], tips[0]["title"])


class SavedTipsTest(unittest.TestCase):
    def test_saved_tips_are_valid(self):
        tips = json.loads(common.TIPS_FILE.read_text("utf-8"))["tips"]
        self.assertGreaterEqual(len(tips), 30)
        self.assertEqual([], [(t["title"], common.check_tip(t)) for t in tips if common.check_tip(t)])
        self.assertEqual([], [t["title"] for i, t in enumerate(tips) if common.is_duplicate(t, tips[:i])])
        self.assertTrue(all(len(t["quote"]) >= 20 for t in tips))


if __name__ == "__main__":
    unittest.main()
