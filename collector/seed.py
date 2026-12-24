"""앱에 처음부터 들어가는 기본 팁. 실행하면 원문을 내려받아 근거 문장을 대조한 뒤 저장한다."""
import sys
from datetime import datetime, timezone

from collect import fetch
from common import TIPS_FILE, check_tip, is_duplicate, public, save

CC = "https://code.claude.com/docs/en/"
CX = "https://learn.chatgpt.com/docs/"
REL = "https://github.com/anthropics/claude-code/releases/tag/"
LOG = "https://developers.openai.com/codex/changelog/"
CHECKED = "2026-12-24"

# (도구, 종류, 제목, 설명, 입력 예시, 주소, 날짜, 원문 근거)
SEED = [
 ("claude", "howto", "고쳐진 모습까지 말해 주기", "'로그인 고쳐 줘'라고만 하지 말고 어떤 증상인지, 어떻게 되면 고쳐진 건지 같이 적어 보세요. 다시 부탁할 일이 줄어요.", "한참 뒤에 다시 들어오면 로그인이 안 돼. 원인을 찾아 고치고, 재로그인이 되는지 확인해 줘", CC+"best-practices#write-a-specific-prompt", CHECKED, 'describe the symptom, and say what "fixed" looks like up front'),
 ("claude", "howto", "막막하면 질문부터 받아 보세요", "만들고 싶은 게 아직 흐릿하면 Claude에게 질문을 맡기세요. 답하다 보면 빠뜨린 부분이 드러나고, 그 내용이 설계서가 돼요.", "할 일 앱을 만들고 싶은데 아직 막연해. 나를 인터뷰해서 SPEC.md로 정리해 줘", CC+"best-practices#brainstorm-with-claude-first", CHECKED, "Ask Claude to interview you instead"),
 ("claude", "howto", "설계가 끝났으면 새 대화에서", "설계서를 파일로 남겼다면 만드는 일은 새 대화에서 시작하세요. 앞에서 오간 잡담 없이 설계서만 보고 일해요.", "SPEC.md를 읽고 그대로 만들어 줘", CC+"best-practices#brainstorm-with-claude-first", CHECKED, "start a fresh session to build from it"),
 ("claude", "howto", "크게 만들고 싶으면 말해 주기", "Claude는 부탁받은 것 중 가장 작은 범위로 만드는 편이에요. 빈 화면이나 오류 화면까지 원하면 처음부터 말해 주세요.", "설정 화면을 만들어 줘. 욕심내서 빈 화면, 오류 화면, 저장 기능까지 다 넣어 줘", CC+"best-practices#write-a-specific-prompt", CHECKED, "Claude tends to read a request conservatively and build the smallest thing that satisfies it"),
 ("claude", "howto", "스스로 채점할 방법을 주기", "통과와 실패가 분명한 검사를 하나 주면, Claude가 직접 돌려 보고 틀린 곳을 고쳐요. 내가 일일이 확인하지 않아도 돼요.", "끝나면 테스트를 돌려 보고, 전부 통과할 때까지 고쳐 줘", CC+"best-practices#give-claude-a-check-to-run", CHECKED, "Give Claude something it can run that comes back pass or fail"),
 ("claude", "howto", "다 됐다고 하면 증거를 받으세요", "됐다는 말만으로는 알 수 있는 게 거의 없어요. 실행한 명령과 결과, 아니면 화면 캡처를 같이 보여 달라고 하세요.", "실제로 돌린 명령이랑 결과를 보여 줘", CC+"best-practices#give-claude-a-check-to-run", CHECKED, "ask Claude for evidence: the command it ran and its output, or the screenshot"),
 ("claude", "howto", "다 만들었으면 /verify", "Claude가 앱을 직접 실행해서 화면까지 확인해요. 코드 검사만으로는 놓치는 문제를 여기서 잡을 수 있어요.", "/verify", CC+"best-practices#give-claude-a-check-to-run", CHECKED, "which has Claude build and run the app and look at the result"),
 ("claude", "howto", "CLAUDE.md는 짧을수록 좋아요", "CLAUDE.md는 대화를 열 때마다 통째로 읽혀요. 상관없는 줄이 많으면 정작 중요한 줄이 묻혀요.", "CLAUDE.md에서 코드만 봐도 알 수 있는 줄을 골라 줘", CC+"best-practices#keep-claude-md-short", CHECKED, "every line in it takes a little of Claude's attention on every task"),
 ("claude", "howto", "두 번 고쳐 준 말은 적어 두기", "같은 실수를 두 번 바로잡았다면 CLAUDE.md에 한 줄 적을 때예요. 다음 대화부터는 설명하지 않아도 돼요.", "방금 바로잡은 내용을 CLAUDE.md에 한 줄로 적어 줘", CC+"best-practices#keep-claude-md-short", CHECKED, "Anything you've had to correct twice already"),
 ("claude", "howto", "'중요!'를 붙여도 안 지키면", "강조가 모자란 게 아니라 파일이 너무 길거나, 부탁으로는 안 되는 규칙이에요. 꼭 지켜야 하면 자동으로 실행되는 훅으로 만드세요.", "파일을 고칠 때마다 코드 정리 도구가 돌도록 훅을 만들어 줘", CC+"best-practices#keep-claude-md-short", CHECKED, "adding IMPORTANT probably won't fix it"),
 ("claude", "howto", "비밀 파일은 설정으로 막기", "'.env는 읽지 마'라고 적는 건 부탁이에요. 설정의 deny 규칙에 넣으면 Claude가 그 파일을 열려고 해도 막혀요.", ".env 파일을 읽지 못하게 deny 규칙을 추가해 줘", CC+"best-practices#limit-access-with-permission-rules-and-the-sandbox", CHECKED, "`deny` rules hold in every permission mode"),
 ("claude", "howto", "리뷰를 맡길 땐 '스타일은 빼고'", "문제를 찾으라고 하면 어떻게든 찾아내요. 사소한 지적까지 다 고치면 코드만 복잡해지니, 실제 오류만 묻는 게 나아요.", "설계서와 비교해서 빠진 기능이나 오류만 알려 줘. 스타일은 빼고", CC+"best-practices#review-against-your-spec", CHECKED, "A reviewer that's asked to find problems will always find something"),
 ("claude", "howto", "까다로운 버그엔 /effort high", "내가 쓰지 않은 코드의 버그처럼 놓치기 쉬운 일에는 생각하는 단계를 올리세요. 대신 시간과 사용량이 더 들어요.", "/effort high", CC+"best-practices#change-the-model-and-effort", CHECKED, "Raise it with `/effort high` or `/effort xhigh` when getting it right depends on cases that are quick to overlook"),
 ("claude", "howto", "이번 한 번만 깊게 생각하기", "질문 하나만 어려울 땐 설정을 바꾸지 말고 그 질문에 ultrathink를 붙이세요. 다음 질문부터는 원래대로 돌아와요.", "ultrathink 이 오류가 가끔만 나는 이유가 뭘까?", CC+"best-practices#change-the-model-and-effort", CHECKED, "When only the next message needs it, like one tricky question in the middle of otherwise routine work"),
 ("claude", "howto", "'꼼꼼히 해 줘'의 한계", "'단계별로 생각해'나 '꼼꼼히'는 특별한 명령이 아니에요. 더 오래 생각하게 하려면 /effort로 단계를 바꾸세요.", "", CC+"best-practices#write-a-specific-prompt", CHECKED, "Phrases like `think step by step` or `be thorough` are ordinary prompt text rather than keywords"),
 ("claude", "howto", "다른 일을 시작할 땐 /clear", "앞에서 하던 이야기가 남아 있으면 답이 흐려지고 사용량도 더 들어요. 일이 바뀌면 대화를 비우고 시작하세요.", "/clear", CC+"best-practices#what-you-can-stop-doing", CHECKED, "`/clear` between tasks is still worth doing"),
 ("claude", "howto", "화면 문제는 캡처로 보여 주기", "버튼이 어긋났다고 길게 설명하지 말고 화면을 캡처해서 붙여 넣으세요. 원하는 디자인이 있을 때도 마찬가지예요.", "이 화면처럼 버튼 간격을 맞춰 줘", CC+"best-practices#write-a-specific-prompt", CHECKED, "paste the screenshot of the design or the error into the prompt"),
 ("claude", "howto", "망쳤다 싶으면 /rewind", "Claude가 고친 파일을 예전 시점으로 되돌릴 수 있어요. 코드만 되돌릴지, 대화까지 되돌릴지도 고를 수 있어요.", "/rewind", CC+"checkpointing", CHECKED, "To undo edits, run `/rewind` or its alias `/undo`"),
 ("claude", "howto", "되돌리기만 믿지 말고 커밋", "/rewind는 잠깐 실수를 되돌리는 기능이에요. 잘 돌아가는 상태가 되면 Git 커밋으로 따로 남겨 두세요.", "지금 상태를 커밋해 줘", CC+"checkpointing#not-a-replacement-for-version-control", CHECKED, "Checkpoints are designed for quick, session-level recovery"),
 ("claude", "howto", "고치기 전에 먼저 보고 싶다면", "Shift+Tab을 누르면 권한 모드가 바뀌어요. Manual로 두면 파일을 고치거나 명령을 실행하기 전에 물어봐요.", "", CC+"best-practices#change-the-permission-mode", CHECKED, "If you'd rather see an edit or command before it happens, `Shift+Tab` in the session cycles through the permission modes"),
 ("claude", "howto", "사용량이 빨리 준다면 /usage", "유독 오래 걸리거나 사용량이 많이 든 날에는 어디에 썼는지부터 보세요. 기본 설정은 그다음에 바꿔도 늦지 않아요.", "/usage", CC+"best-practices#change-a-default", CHECKED, "run `/usage` in the session to see where it went"),
 ("claude", "howto", "폴더 구조는 안 적어도 돼요", "Claude는 코드를 직접 읽고 구조를 알아내요. CLAUDE.md에는 회의에서 정한 것처럼 코드에 없는 내용만 적으세요.", "", CC+"best-practices#what-you-can-stop-doing", CHECKED, "Claude reads the repo itself. Only write down what isn't in there."),
 ("codex", "howto", "부탁할 때 챙길 네 가지", "목표, 참고할 자료, 원하는 결과, 건드리면 안 되는 것. 다 채울 필요는 없고 이번 일에 필요한 것만 적으면 돼요.", "", CX+"prompting#prompting-overview", CHECKED, "What must stay unchanged? What should ChatGPT avoid or check with you before it acts?"),
 ("codex", "howto", "방법보다 결과부터 말하기", "순서를 하나하나 정해 주기보다 어떤 결과가 필요한지 먼저 말하세요. 과정이 꼭 중요할 때만 방법을 적으면 돼요.", "이 메모를 팀에 보낼 짧은 소식으로 바꿔 줘. 결정된 일과 다음 할 일을 맨 앞에", CX+"prompting#describe-the-result-you-need", CHECKED, "Start with the result, not a detailed list of steps"),
 ("codex", "howto", "금지 사항은 한두 개만", "하지 말라는 말을 길게 늘어놓을 필요는 없어요. 어기면 결과를 못 쓰게 되는 것 한두 개만 분명히 적으세요.", "디자인만 바꿔 줘. 저장된 데이터 형식은 그대로 둬", CX+"prompting#set-boundaries-that-prevent-real-problems", CHECKED, "Focus on the one or two boundaries that matter most"),
 ("codex", "howto", "일하는 중에도 방향을 바꿔요", "Codex CLI에서는 작업 중에 말을 걸 수 있어요. Enter는 지금 하는 일에 바로 반영하고, Tab은 끝난 다음 차례로 미뤄요.", "", CX+"prompting#steering-and-queuing", CHECKED, "while Codex is working to steer the current turn"),
 ("codex", "howto", "첫 부탁은 대충이어도 괜찮아요", "처음부터 완벽하게 쓰려고 애쓰지 마세요. 나온 결과를 보고 바꿀 곳만 콕 집어 말하는 편이 빨라요.", "첫 화면은 그대로 두고 버튼 글자만 더 짧게 바꿔 줘", CX+"prompting#improve-the-result-with-follow-up-messages", CHECKED, "Your first prompt doesn't need to be perfect"),
 ("codex", "howto", "반복하는 부탁은 AGENTS.md에", "Codex는 일을 시작하기 전에 이 파일부터 읽어요. 매번 하던 말을 적어 두면 다시 말하지 않아도 돼요.", "매번 지켜야 할 규칙을 정리해서 AGENTS.md를 만들어 줘", CX+"agent-configuration/agents-md", CHECKED, "Codex reads `AGENTS.md` files before doing any work"),
 ("codex", "howto", "규칙을 읽었는지 물어보기", "AGENTS.md를 고쳤다면 Codex를 새로 켜고 지금 따르는 규칙을 말해 보라고 하세요. 빠진 줄이 있으면 바로 보여요.", "지금 따르고 있는 지침을 요약해 줘", CX+"agent-configuration/agents-md#verify-your-setup", CHECKED, "Codex should echo guidance from global and project files in precedence order"),
 ("codex", "howto", "내 취향은 한 곳에만 적기", "~/.codex/AGENTS.md에 적은 내용은 모든 프로젝트에 적용돼요. 말투나 자주 쓰는 도구처럼 늘 같은 것만 넣으세요.", "", CX+"agent-configuration/agents-md#create-global-guidance", CHECKED, "Create persistent defaults in your Codex home directory so every repository inherits your working agreements"),
 ("codex", "howto", "작은 일엔 작은 모델", "작고 반복되는 일은 GPT-6 Luna로도 충분해요. 큰 모델은 어려운 일이 생길 때까지 아껴 두세요.", "", CX+"model-selection", CHECKED, "Use **GPT-6 Luna** for small, repeatable tasks"),
 ("codex", "howto", "확인 못 한 것도 물어보기", "됐는지만 묻지 말고 아직 확인하지 못한 게 무엇인지도 물어보세요. 내가 직접 눌러 볼 곳이 보여요.", "무엇을 확인했고, 아직 확인하지 못한 건 뭐야?", CX+"code-review", CHECKED, "covered and what still needs verification"),
 ("claude", "new", "기본 모델이 Opus 5.6이 됐어요", "대부분의 요금제에서 Opus를 고르면 이제 5.6이 나와요. 예전 모델이 더 맞았다면 /model로 돌아갈 수 있어요.", "/model claude-opus-5-5", REL+"v2.1.354", "2026-12-21", "Added Claude Opus 5.6 (`claude-opus-5-6`), now the default Opus model on most plans and providers"),
 ("claude", "new", "생각 단계를 다시 확인하세요", "5.6 모델은 '보통' 단계에서 시작해요. 5.5에서 올려 둔 설정은 이어지지 않으니, 높게 쓰던 분은 다시 맞춰야 해요.", "/effort high", REL+"v2.1.354", "2026-12-21", "Changed effort to start at medium on Opus 5.6 and Sonnet 5.6"),
 ("claude", "new", "생각 단계를 단축키로", "이제 Shift를 누른 채 위아래 화살표로 생각 단계를 바꿀 수 있어요. 쉬운 일과 어려운 일을 오갈 때 편해요.", "", REL+"v2.1.354", "2026-12-21", "to set effort (on clouds, newest models only)"),
 ("claude", "new", "같은 대화를 두 곳에서 열면", "데스크톱 앱이나 다른 터미널에 열린 대화를 또 열면 알려 줘요. 두 창은 서로 한 일을 모르니 한쪽만 쓰세요.", "", REL+"v2.1.354", "2026-12-21", "because the two can't see each other's work"),
 ("claude", "new", "꼭 지킬 규칙은 CLAUDE.md에", "Claude가 스스로 남기는 메모는 이제 반드시 따를 지시로 취급되지 않아요. 중요한 규칙은 CLAUDE.md에 직접 적어 두세요.", "", REL+"v2.1.348", "2026-12-15", "put strict rules in `CLAUDE.md`"),
 ("claude", "new", "계획을 세울 때 더 자주 물어요", "플랜 모드에서 원하는 게 분명하지 않으면 Claude가 먼저 질문해요. 귀찮아도 여기서 답해 두면 다시 만들 일이 줄어요.", "", REL+"v2.1.347", "2026-12-14", "Changed plan mode to ask you more often before it plans, where what you want is unclear"),
 ("claude", "new", "바뀐 점은 /changelog로", "마지막으로 업데이트한 뒤 무엇이 달라졌는지 보여 주고 검색도 돼요. 예전 이름인 /release-notes도 그대로 써도 돼요.", "/changelog", REL+"v2.1.345", "2026-12-10", "which shows what's new since your last update and can be searched"),
 ("codex", "new", "일하는 중에도 새 대화를 열어요", "Codex CLI 0.180.0부터 작업이 끝나길 기다리지 않아도 새 대화를 시작하거나 예전 대화를 다시 열 수 있어요.", "", LOG+"#github-release-493867928", "2026-12-23", "Start a new session, resume a thread by name or ID, or open settings while a turn is running"),
 ("codex", "new", "ChatGPT와 사용량을 같이 써요", "Plus, Pro, Business에서는 ChatGPT와 Codex가 사용량을 나눠 써요. Instant로 받은 글 답변은 여기서 빠져요.", "", LOG+"#codex-2026-12-14-chat-and-work", "2026-12-14", "ChatGPT and Codex now share a usage allowance"),
 ("codex", "new", "쓰던 GPT-5.6이 자동으로 바뀌어요", "12월 23일부터 예전 대화에 메시지를 보내면 Sol은 GPT-6.2 Sol로, Terra는 GPT-6.1 Terra로 넘어가요.", "", LOG+"#codex-2026-12-02-gpt-56-retirement", "2026-12-02", "Starting December 23, Codex will automatically switch models the next time you send a message"),
 ("codex", "new", "안 쓸 때 업데이트하게 두기", "Settings의 General에서 Update app when idle을 켜면 컴퓨터를 쉬게 둔 사이에 앱이 알아서 업데이트돼요.", "", LOG+"#codex-2026-12-01-app", "2026-12-01", "to let the app restart and install updates while your computer is idle"),
 ("codex", "new", "CSV 파일을 표로 바로 보기", "Codex 앱에서 CSV 파일을 열면 표로 보여요. 값을 고치고 싶으면 View source를 누르세요.", "", LOG+"#codex-2026-11-23-app", "2026-11-23", "Open a CSV file to preview it as a table"),
 ("codex", "new", "일상 코딩은 GPT-6.2 Sol", "OpenAI는 평소 코딩에는 Sol을, 가장 어려운 일에는 Astra를 권해요. 같은 요금제라면 6.1 Sol 때보다 일을 더 많이 맡길 수 있어요.", "", LOG+"#codex-gpt-62-astra", "2026-11-17", "Choose Sol for everyday coding, writing, and multistep workflows"),
 ("codex", "new", "앱이 꺼져도 하던 일을 이어가요", "Codex 앱을 다시 켜면 중간에 끊긴 작업이 자동으로 이어져요. 최근 24시간 안에 쓰던 내 컴퓨터의 대화만 해당돼요.", "", LOG+"#codex-2026-11-10-app", "2026-11-10", "Codex now automatically resumes eligible local chats"),
]


def source_url(url):
    page = url.split("#")[0]
    if page.startswith(REL):
        return "https://api.github.com/repos/anthropics/claude-code/releases/tags/" + page[len(REL):]
    if page == LOG:
        return CX + "changelog/rss.xml"
    return page + ".md"


def main():
    cache, tips, failed = {}, [], 0
    for index, (tool, kind, title, body, example, url, date, quote) in enumerate(SEED, 1):
        tip = {"id": f"seed-{index:02d}", "tool": tool, "kind": kind, "title": title, "body": body,
               "try": example, "url": url, "date": date, "quote": quote}
        source = source_url(url)
        if source not in cache:
            text = fetch(source)
            if "api.github.com" in source:
                import json
                text = json.loads(text)["body"]
            cache[source] = text
        problem = check_tip(tip, cache[source]) or ("중복" if is_duplicate(tip, tips) else None)
        if problem:
            failed += 1
            print(f"[불합격] {title}: {problem} ({len(title)}/{len(body)}/{len(example)}자)")
        else:
            tips.append(public(tip))
    print(f"합격 {len(tips)}개, 불합격 {failed}개")
    if failed:
        sys.exit(1)
    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    save(TIPS_FILE, {"version": 1, "updatedAt": now, "tips": tips})


if __name__ == "__main__":
    main()
