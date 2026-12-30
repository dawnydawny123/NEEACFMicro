"""One pass through every situation: screen off, closed, silent, skip, pause, killed, restarted."""
from phone import *

def basic(name, before=lambda: None, after_start=lambda: None):
    say('##', name); p = fresh(); before(); tap(p, 'start'); time.sleep(1); e = end(p); adb('logcat', '-c')
    after_start(); sleep_deep()
    at = [e, e + 25, e + 60, e + 90]  # break, focus, long break, focus
    time.sleep(max(0, at[-1] + 5 - phone_now())); got = buzzes(); expect(name, at, got); wake_up_end(); return got

try:
    p = install(); shot('2_running'); sh('cmd statusbar expand-notifications'); time.sleep(2); shot('3_notification'); sh('cmd statusbar collapse'); tap(p, 'reset'); p.js("document.getElementById('set').scrollIntoView()"); time.sleep(1); shot('5_settings')

    got = basic('screen off')
    check('break and focus feel different', len(got) == 4 and len(got[0][1]) != len(got[1][1]), [len(x[1]) for x in got])
    v = vibrator(); say('   vibrator service:'); [say('    ', l[:400]) for l in v[-6:]]
    check('phone accepted the vibrations', v and not any('IGNORED' in l.upper() for l in v[-4:]), f'{len(v)} entries')

    basic('app swiped away and its process ended', after_start=lambda: (sh('input keyevent KEYCODE_HOME'), time.sleep(2), sh(f'am kill {PKG}'), time.sleep(1), say('   process after kill:', repr(sh(f'pidof {PKG}').strip()))))

    basic('phone on silent with Battery Saver', before=lambda: (sh('cmd audio set-ringer-mode SILENT'), sh('dumpsys battery unplug'), sh('settings put global low_power 1')))
    v = vibrator(); [say('    ', l[:400]) for l in v[-4:]]
    check('phone accepted them on silent', v and not any('IGNORED' in l.upper() for l in v[-4:]), f'{len(v)} entries')
    sh('settings put global low_power 0'); sh('cmd audio set-ringer-mode NORMAL')

    say('## skip'); p = fresh(); tap(p, 'start'); time.sleep(1); old = end(p); tap(p, 'skip'); time.sleep(1); e = end(p); adb('logcat', '-c'); sleep_deep()
    time.sleep(max(0, e + 35 + 5 - phone_now())); expect('skip to break, then screen off', [e, e + 35], buzzes()); wake_up_end()

    say('## pause'); p = fresh(); tap(p, 'start'); time.sleep(1); tap(p, 'start'); time.sleep(1); adb('logcat', '-c'); sleep_deep(); time.sleep(45)
    expect('paused, so no buzz', [], buzzes()); wake_up_end()

    say('## screen on, app open'); p = fresh(); tap(p, 'start'); time.sleep(1); e = end(p); adb('logcat', '-c'); time.sleep(max(0, e + 30 - phone_now()))
    expect('screen on: one buzz for each switch', [e, e + 25], buzzes()); shot('4_after_switch')
    p = Page(); check('screen shows the right timer', p.js("document.getElementById('round').textContent") == 'Round 2 of 2', p.js("document.getElementById('round').textContent+' '+document.getElementById('time').textContent"))

    say('## very fast taps'); p = fresh(); adb('logcat', '-c'); [(tap(p, x), time.sleep(.03)) for x in ['start', 'skip', 'start', 'start', 'skip', 'start'] * 25]; time.sleep(4)
    check('no crash after 150 fast taps', 'FATAL' not in adb('logcat', '-d', '-s', 'AndroidRuntime:E') and sh(f'pidof {PKG}').strip() != '')
    say('## closed by Android one second after Start, then opened again'); adb('root'); time.sleep(3); adb('wait-for-device'); p = fresh(); tap(p, 'start'); time.sleep(1); e = end(p)
    adb('logcat', '-c'); sh('input keyevent KEYCODE_HOME'); sh(f'kill -9 $(pidof {PKG})'); time.sleep(2); p = launch(); check('timer is still running', abs(end(p) - e) < .01, f'{end(p)} vs {e}')
    time.sleep(max(0, e + 5 - phone_now())); expect('and still buzzes', [e], buzzes()); p = Page(); time.sleep(2)
    p.js("document.getElementById('hist').scrollIntoView()"); time.sleep(1); shot('6_recent'); check('list of recent buzzes', 'on time' in p.js("document.getElementById('buzzes').innerText"), p.js("document.getElementById('buzzes').innerText.slice(0,60)"))

    say('## restart'); p = fresh(focus=150/60); tap(p, 'start'); time.sleep(1); e = end(p); adb('reboot'); time.sleep(20); adb('wait-for-device')
    while sh('getprop sys.boot_completed').strip() != '1': time.sleep(2)
    time.sleep(max(5, e + 8 - phone_now())); got = buzzes(); say('   seconds left when back:', round(e - phone_now()))
    expect('phone restarted in the middle', [e], got[:1], slack=5)
except Exception as x:
    import traceback; say(traceback.format_exc()); check('test ran to the end', False, x); shot('error')
finally:
    say(adb('logcat', '-d', '-s', 'AndroidRuntime:E')[-3000:])
    json.dump(results, open(f'{OUT}/results.json', 'w'), indent=1)
sys.exit(0 if results and all(r['ok'] for r in results) else 1)
