"""BAZE 키가 맞는지 내 컴퓨터에서 확인한다. 크레딧은 들지 않고, 키는 화면에 보이거나 저장되지 않는다.

BAZE에서 키를 복사한 다음 바로 실행하면 된다. 복사해 둔 값을 직접 읽으므로 붙여넣지 않아도 된다.
"""
import json
import subprocess
import urllib.error
import urllib.request

from collect import BAZE_URL, clean_key, describe_key

copied = subprocess.run(["powershell", "-NoProfile", "-Command", "Get-Clipboard -Raw"], capture_output=True, text=True).stdout
key = clean_key(copied or "")
if not key:
    raise SystemExit("복사된 글자가 없습니다. BAZE에서 키를 복사한 뒤 다시 실행해 주세요.")
print(describe_key(key))


def ask(headers):
    request = urllib.request.Request(BAZE_URL.rstrip("/") + "/credits/", headers={**headers, "User-Agent": "tips-collector/1.0"})
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            left = (json.load(response).get("total") or {}).get("remaining", "확인 안 됨")
        return f"정상 키입니다. 남은 크레딧: {left}"
    except urllib.error.HTTPError as error:
        return f"거절됨 ({error.code}): {error.read(300).decode('utf-8', 'replace')}"
    except (urllib.error.URLError, ValueError, UnicodeError) as error:
        return f"확인하지 못했습니다: {type(error).__name__}"


# BAZE 문서에 나온 두 가지 인증 방식을 모두 시험한다.
print("방식 1:", ask({"Authorization": f"Bearer {key}"}))
print("방식 2:", ask({"x-api-key": key}))
