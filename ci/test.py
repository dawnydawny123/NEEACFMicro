"""Drives the real app on a virtual phone and checks that the vibrator ran at each switch.
usage: test.py app.apk outdir api"""
import json, os, re, subprocess, sys, time, urllib.request
import websocket
APK, OUT, API = sys.argv[1], sys.argv[2], int(sys.argv[3])
PKG = 'app.quietpomodoro'
os.makedirs(OUT, exist_ok=True)
LOG = open(f'{OUT}/log.txt', 'w')
results = []

def say(*a):
    print(*a, flush=True); print(*a, file=LOG, flush=True)
def adb(*a, check=False):
    r = subprocess.run(['adb', *a], capture_output=True, text=True, timeout=120)
    if check and r.returncode: raise RuntimeError(r.stdout + r.stderr)
    return r.stdout + r.stderr
def sh(c): return adb('shell', c)
def shot(name): open(f'{OUT}/{name}.png', 'wb').write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
def phone_now(): return float(sh('date +%s.%N').strip()[:14])

class Page:
    """The app's screen, through the WebView's own debugging port."""
    def __init__(self):
        for _ in range(90):
            pid = sh(f'pidof {PKG}').strip()
            if pid:
                adb('forward', 'tcp:9333', f'localabstract:webview_devtools_remote_{pid}')
                try:
                    pages = json.load(urllib.request.urlopen('http://127.0.0.1:9333/json', timeout=5))
                    page = [p for p in pages if 'index.html' in p['url']]
                    if page:
                        self.ws = websocket.create_connection(page[0]['webSocketDebuggerUrl'], suppress_origin=True, timeout=30); self.n = 0
                        if self.js("document.readyState==='complete'&&!!document.getElementById('start')?.textContent"): time.sleep(1); return
                except (OSError, RuntimeError, websocket.WebSocketException): pass
            time.sleep(1)
        raise RuntimeError('page did not open')
    def js(self, code):
        self.n += 1
        self.ws.send(json.dumps({'id': self.n, 'method': 'Runtime.evaluate', 'params': {'expression': code, 'returnByValue': True, 'awaitPromise': True, 'userGesture': True}}))
        while True:
            m = json.loads(self.ws.recv())
            if m.get('id') == self.n:
                if 'exceptionDetails' in m['result']: raise RuntimeError(m['result']['exceptionDetails'])
                return m['result']['result'].get('value')

def wake():
    sh('input keyevent KEYCODE_WAKEUP'); sh('wm dismiss-keyguard'); time.sleep(1)
def launch():
    wake(); adb('shell', 'am', 'start', '-n', f'{PKG}/.MainActivity', check=True); time.sleep(3); return Page()
def fresh(**s):
    """Start the app with these lengths in seconds."""
    p = launch()
    conf = dict(focus=35/60, short=25/60, long=30/60, rounds=2, feel='light', pat='two', warn=False, autoBreak=True, autoFocus=True, last='once', col='tomato')
    conf.update(s)
    t = dict(mode='focus', end=0, left=conf['focus']*6e4, dur=conf['focus']*6e4, round=1, day='', done=0, warned=False, seen=0)
    p.js(f"localStorage.setItem('quiet-pomodoro-1',{json.dumps(json.dumps(dict(S=conf, T=t)))});location.reload()"); time.sleep(4)
    p = Page(); adb('logcat', '-c'); return p
def tap(p, i): p.js(f"document.getElementById('{i}').click()")
def end(p): return p.js("JSON.parse(localStorage.getItem('quiet-pomodoro-1')).T.end")/1000
def sleep_deep():
    sh('input keyevent KEYCODE_SLEEP'); time.sleep(1); sh('dumpsys battery unplug'); r = sh('dumpsys deviceidle force-idle deep')
    say('   screen:', re.search(r'mWakefulness=(\w+)', sh('dumpsys power')).group(1), '| deep sleep:', r.strip())
def wake_up_end(): sh('dumpsys deviceidle unforce'); sh('dumpsys battery reset')
def buzzes():
    """[(time, pattern)] that the app sent since the log was cleared."""
    return [(float(m[1]), json.loads(m[2])) for m in re.finditer(r'^\s*(\d+\.\d+).*QuietBuzz\s*: buzz (\[.*?\])', adb('logcat', '-d', '-v', 'epoch', '-s', 'QuietBuzz:I'), re.M)]
def vibrator():
    """What the phone's vibrator service says it did for this app."""
    t = sh('dumpsys vibrator_manager') + (sh('dumpsys vibrator') if API < 33 else '')
    return [l.strip() for l in t.splitlines() if PKG in l]
def check(name, ok, detail=''):
    results.append(dict(name=name, ok=bool(ok), detail=str(detail))); say('PASS' if ok else 'FAIL', name, detail)
def expect(name, at, got, slack=3):
    off = [round(g - a, 1) for g, a in zip([g for g, _ in got], at)]
    check(name, len(got) == len(at) and all(-1 <= o <= slack for o in off), f'{len(got)} of {len(at)} buzzes, late by {off} s')

def basic(name, before=lambda: None, after_start=lambda: None):
    say('##', name); p = fresh(); before(); tap(p, 'start'); time.sleep(1); e = end(p); adb('logcat', '-c')
    after_start(); sleep_deep()
    at = [e, e + 25, e + 60, e + 90]  # break, focus, long break, focus
    time.sleep(max(0, at[-1] + 5 - phone_now())); got = buzzes(); expect(name, at, got); wake_up_end(); return got

try:
    adb('install', '-r', '-g', APK, check=True)
    p = launch(); shot('1_open'); tap(p, 'start'); time.sleep(1); shot('2_running'); sh('cmd statusbar expand-notifications'); time.sleep(2); shot('3_notification'); sh('cmd statusbar collapse'); tap(p, 'reset'); p.js("document.getElementById('set').scrollIntoView()"); time.sleep(1); shot('5_settings')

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
