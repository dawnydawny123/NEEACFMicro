"""Many fast switches in a row on a busy phone, to catch a buzz that goes missing now and then."""
from phone import *

def run(name, setup, seconds=200):
    p = fresh(focus=8/60, short=6/60, long=7/60, rounds=3)
    load = subprocess.Popen(['adb', 'shell', f'for i in 1 2 3; do (timeout {seconds + 20} sh -c "while :; do :; done") & done; wait'], stdout=subprocess.DEVNULL)
    tap(p, 'start'); time.sleep(.5); e = end(p); adb('logcat', '-c'); setup(); time.sleep(seconds); got = buzzes(); last = phone_now(); load.kill(); wake_up_end()
    due, t, steps = [], e, [6, 8, 6, 8, 7, 8]  # break, focus, break, focus, long break, focus
    while t < last - 3.2: due.append(t); t += steps[(len(due) - 1) % 6]
    left = [g for g, _ in got if g < last - 3.2]; missed, late = 0, []
    for d in due:
        near = [g for g in left if -1 <= g - d <= 2.5]
        if near: left.remove(near[0]); late.append(near[0] - d)
        else: missed += 1
    check(name, missed == 0 and not left, f'{len(due)} switches, {missed} missed, {len(left)} at a wrong time, latest {max(late or [0]):.2f} s')
    if API >= 31: say('   from:', {k: len(re.findall('from ' + k, adb('logcat', '-d', '-s', 'QuietFire:I'))) for k in ('inside', 'alarm', 'app', 'backup')})

try:
    install()
    run('app open, screen on', lambda: None)
    run('another app in front', lambda: sh('input keyevent KEYCODE_HOME'))
    say('## paused and started again just before the end'); p = fresh(focus=14/60, short=8/60); tap(p, 'start'); time.sleep(10.5); tap(p, 'start'); time.sleep(.3); tap(p, 'start'); time.sleep(.3); e = end(p); adb('logcat', '-c'); say('   left:', round(e - phone_now(), 1)); time.sleep(6)
    expect('switch 3 seconds after a restart', [e], buzzes()[:1], slack=.6)
    run('screen off', lambda: (sh('dumpsys battery unplug'), sh('input keyevent KEYCODE_SLEEP')))
except Exception as x:
    import traceback; say(traceback.format_exc()); check('test ran to the end', False, x); shot('error')
finally:
    json.dump(results, open(f'{OUT}/results.json', 'w'), indent=1)
sys.exit(0 if results and all(r['ok'] for r in results) else 1)
