"""BAZE 키가 맞는지 내 컴퓨터에서 확인한다. 크레딧은 들지 않고, 입력한 키는 화면에 보이거나 저장되지 않는다."""
import getpass
import json
import urllib.error
import urllib.request

from collect import BAZE_URL, clean_key, describe_key

key = clean_key(getpass.getpass("BAZE 키를 붙여넣고 Enter (화면에는 보이지 않아요): "))
print(describe_key(key))
request = urllib.request.Request(BAZE_URL.rstrip("/") + "/credits/",
                                 headers={"Authorization": f"Bearer {key}", "User-Agent": "tips-collector/1.0"})
try:
    with urllib.request.urlopen(request, timeout=30) as response:
        left = (json.load(response).get("total") or {}).get("remaining", "확인 안 됨")
    print(f"정상 키입니다. 남은 크레딧: {left}")
except urllib.error.HTTPError as error:
    print(f"거절됨 ({error.code}): {error.read(300).decode('utf-8', 'replace')}")
except (urllib.error.URLError, ValueError, UnicodeError) as error:
    print(f"확인하지 못했습니다: {type(error).__name__}")
