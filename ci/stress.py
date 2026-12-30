"""Many fast switches in a row on a busy phone, to catch a buzz that goes missing now and then."""
from phone import *

def run(name, setup, seconds=230):
    p = fresh(focus=7/60, short=5/60, long=6/60, rounds=3)
    load = subprocess.Popen(['adb', 'shell', f'for i in 1 2 3; do (timeout {seconds + 20} sh -c "while :; do :; done") & done; wait'], stdout=subprocess.DEVNULL)
    tap(p, 'start'); time.sleep(.5); e = end(p); adb('logcat', '-c'); setup(); time.sleep(seconds); got = buzzes(); last = phone_now(); load.kill(); wake_up_end()
    due, t, steps = [], e, [5, 7, 5, 7, 6, 7]  # break, focus, break, focus, long break, focus
    while t < last - 3: due.append(t); t += steps[(len(due) - 1) % 6]
    left = [g for g, _ in got]; missed, late = 0, []
    for d in due:
        near = [g for g in left if -1 <= g - d <= 2.5]
        if near: left.remove(near[0]); late.append(near[0] - d)
        else: missed += 1
    check(name, missed == 0 and not left, f'{len(due)} switches, {missed} missed, {len(left)} at a wrong time, latest {max(late or [0]):.2f} s')
    if API >= 31: say('   from:', {k: len(re.findall(k, adb('logcat', '-d', '-s', 'QuietFire:I'))) for k in ('from alarm', 'from app', 'from backup')})

try:
    install()
    run('app open, screen on', lambda: None)
    run('another app in front', lambda: sh('input keyevent KEYCODE_HOME'))
    run('screen off', lambda: (sh('dumpsys battery unplug'), sh('input keyevent KEYCODE_SLEEP')))
except Exception as x:
    import traceback; say(traceback.format_exc()); check('test ran to the end', False, x); shot('error')
finally:
    json.dump(results, open(f'{OUT}/results.json', 'w'), indent=1)
sys.exit(0 if results and all(r['ok'] for r in results) else 1)
