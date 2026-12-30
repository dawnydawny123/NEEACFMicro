"""Helpers that drive the real app on a virtual phone. usage of the tests: name.py app.apk outdir api"""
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
    p.js("document.getElementById('reset').click()"); p.js(f"(j=>{{localStorage.setItem('quiet-pomodoro-1',j);QuietApp.save&&QuietApp.save(j);location.reload()}})({json.dumps(json.dumps(dict(S=conf, T=t)))})"); time.sleep(4)
    p = Page(); adb('logcat', '-c'); return p
def tap(p, i): p.js(f"document.getElementById('{i}').click()")
STATE = "JSON.parse((QuietApp.load&&QuietApp.load())||localStorage.getItem('quiet-pomodoro-1'))"
def end(p): return p.js(STATE + '.T.end')/1000
def install():
    adb('install', '-r', '-g', APK, check=True)
    p = launch(); shot('1_open'); tap(p, 'start'); time.sleep(3); shot('2_first_start')
    if 'MainActivity' not in sh('dumpsys activity activities | grep -m1 ResumedActivity'): sh('input keyevent KEYCODE_BACK'); time.sleep(2)  # the battery question
    return Page()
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
    results.append(dict(name=name, ok=bool(ok), detail=str(detail))); print(f"::{'notice' if ok else 'error'} title={name}::{str(detail)[:300]}".replace('\n', ' '), flush=True); say('PASS' if ok else 'FAIL', name, detail)
def expect(name, at, got, slack=3):
    off = [round(g - a, 1) for g, a in zip([g for g, _ in got], at)]
    check(name, len(got) == len(at) and all(-1 <= o <= slack for o in off), f'{len(got)} of {len(at)} buzzes, late by {off} s')

