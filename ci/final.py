"""Installs the finished, signed app like a person would and taps it by hand."""
import os, re, subprocess, sys, time
os.makedirs('out/final', exist_ok=True); log = open('out/final/log.txt', 'w'); bad = 0
def adb(*a): r = subprocess.run(['adb', *a], capture_output=True, text=True, timeout=120); return r.stdout + r.stderr
def shot(n): open(f'out/final/{n}.png', 'wb').write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
def say(ok, *a):
    global bad; bad += not ok; print(f"::{'notice' if ok else 'error'} title=final::{' '.join(map(str, a))[:300]}", flush=True); print('PASS' if ok else 'FAIL', *a, file=log, flush=True)
def button(word):
    for _ in range(20):
        adb('shell', 'uiautomator', 'dump', '/sdcard/u.xml'); x = adb('shell', 'cat', '/sdcard/u.xml')
        if 'responding' in x and word != 'Close app': button('Close app'); continue  # the virtual phone's own home screen can hang
        m = re.search(rf'text="{word}"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x, re.I)
        if m: a = list(map(int, m.groups())); adb('shell', 'input', 'tap', str((a[0]+a[2])//2), str((a[1]+a[3])//2)); time.sleep(3); return True
        time.sleep(3)
    return False
def alarm():
    """Minutes until the phone's next alarm clock entry, or None."""
    t = adb('shell', 'dumpsys', 'alarm'); b = re.search(r'Next alarm clock information:([\s\S]*?)\n\s*\n|Next alarm clock information:([\s\S]{0,400})', t)
    b = (b.group(1) or b.group(2) or '') if b else ''; print(b, file=log)
    m = re.search(r'= \+(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?', b)
    return round(int(m[1] or 0) * 60 + int(m[2] or 0) + int(m[3] or 0) / 60, 1) if m else None
def buzz(): return re.findall(r'QuietBuzz: buzz (\[.*?\])', adb('logcat', '-d', '-s', 'QuietBuzz:I'))
adb('shell', 'settings put global hide_error_dialogs 1'); time.sleep(20)
open('v1.apk', 'wb').write(subprocess.run(['git', 'show', '4b7a4c2:QuietPomodoro.apk'], capture_output=True).stdout)
r = adb('install', 'v1.apk'); adb('shell', 'am', 'start', '-n', 'app.quietpomodoro/.MainActivity'); time.sleep(12); button('Allow'); button('Skip'); time.sleep(8); a = alarm()
r = adb('install', '-r', 'QuietPomodoro.apk'); time.sleep(4); b = alarm(); say('Success' in r and a and b and a - 1.5 < b <= a, 'updates over version 1.0 with a timer running, minutes left before and after:', a, b)
adb('shell', 'am', 'start', '-n', 'app.quietpomodoro/.MainActivity'); time.sleep(8); shot('0_updated'); say(button('Pause'), 'the same timer is still running after the update'); say(alarm() is None, 'and pauses'); adb('uninstall', 'app.quietpomodoro')
r = adb('install', 'QuietPomodoro.apk'); say('Success' in r, 'installs', r.strip()[-80:])
adb('shell', 'am', 'start', '-n', 'app.quietpomodoro/.MainActivity'); time.sleep(12); shot('1_first_open')
say(button('Allow'), 'asks about notifications, Allow tapped'); shot('2_ready')
adb('logcat', '-c'); say(button('Start'), 'Start tapped'); shot('3_started'); say(button('Allow'), 'asks to stay out of battery saving, Allow tapped'); shot('3b_after'); a = alarm()
say(a and 23 < a <= 25, 'alarm is set for the end of focus, minutes:', a); say(len(buzz()) == 1, 'one tap when Start is pressed', buzz())
say(button('Skip'), 'Skip tapped'); say(len(buzz()) == 2, 'buzz when skipping to break', buzz()); shot('4_break'); a = alarm(); say(a and 3 < a <= 5, 'alarm moved to the end of the break after the skip, minutes:', a)
say(button('Pause'), 'Pause tapped'); a = alarm(); say(a is None, 'no alarm left after pause:', a)
crash = adb('logcat', '-d', '-s', 'AndroidRuntime:E'); say('FATAL' not in crash, 'no crashes', crash[-500:] if 'FATAL' in crash else '')
sys.exit(bad > 0)
