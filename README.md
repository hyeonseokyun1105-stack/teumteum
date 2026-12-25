# 틈틈이

휴대폰을 켤 때마다 AI 코딩 팁을 하나씩 보여 주는 안드로이드 앱입니다.
Claude Code, Codex, OpenCode, Gemini CLI, GitHub Copilot CLI의 공식 문서와 변경 기록만 모으고, 모든 팁에 원문 링크를 붙입니다.

| 폴더 | 하는 일 |
|---|---|
| `collector/` | 하루 한 번 공식 자료를 모아 BAZE로 한국어 팁을 만듭니다 (파이썬) |
| `data/tips.json` | 앱이 내려받는 팁 목록 |
| `android/` | 휴대폰 앱 (Kotlin) |
| `.github/workflows/` | 매일 수집과 앱 검사를 자동으로 돌립니다 |

## 팁이 걸러지는 과정

1. 정해 둔 공식 주소에서 최근 21일 안의 소식과 사용법 문서를 읽습니다.
2. 새 자료가 있을 때만 BAZE를 하루 한 번 부릅니다.
3. AI가 근거로 든 문장이 원문에 실제로 있는지 대조하고, 없으면 버립니다.
4. 길이, 격식체, 주소를 검사하고, 이미 있는 팁과 같은 원문 문장에서 나왔거나 글이 비슷하면 버립니다. 통과한 것만 저장합니다. 소식은 60일이 지나면 빠집니다.

## 처음 설정

저장소의 Settings > Secrets and variables > Actions에 `BAZE_API_KEY`를 등록합니다.
모델을 바꾸려면 같은 화면의 Variables에 `BAZE_MODEL`을 넣습니다. 기본값은 `claude-haiku-5-5`입니다.

## BAZE 없이 갱신

```
python collector/collect.py sources 작업.json   # 새 공식 자료 꺼내기
python collector/collect.py drafts 작업.json    # 파일의 "tips"에 쓴 초안을 검사해서 저장
```

## 직접 실행

```
python -m unittest discover -s collector/tests
python collector/check_tips.py                  # 저장된 팁을 원문과 다시 대조
cd android && ./gradlew testDebugUnitTest assembleDebug
```
