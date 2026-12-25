"""화면이 켜진 뒤 카드가 손짓을 받을 수 있게 될 때까지 걸린 시간을 화면 전환 기록에서 뽑는다."""
import re
import sys

on, delays = None, []
for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
    t = re.search(r"(\d\d):(\d\d):(\d\d\.\d+)", line)
    if not t:
        continue
    now = int(t[1]) * 3600 + int(t[2]) * 60 + float(t[3])
    if "screen_toggled" in line:
        on = now if line.rstrip().endswith("1") else None
    elif on and "Focus entering" in line and "CardActivity" in line:
        delays.append(round(now - on, 2))
        on = None
delays.sort()
if delays:
    print(f"켜고 카드가 뜨기까지 {len(delays)}번: 중간 {delays[len(delays) // 2]}초, 가장 느린 셋 {delays[-3:]}")
