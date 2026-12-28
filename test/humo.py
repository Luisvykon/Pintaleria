"""Recorre la app en una tablet virtual como lo haría una persona y guarda capturas."""
import re, subprocess, sys, time, os
OUT = 'salida'; os.makedirs(OUT, exist_ok=True); log = open(OUT + '/humo.txt', 'w'); shots = 0; fails = 0
def adb(*a, binary=False):
    r = subprocess.run(['adb', *a], capture_output=True, timeout=120)
    return r.stdout if binary else r.stdout.decode(errors='replace') + r.stderr.decode(errors='replace')
def sh(c): return adb('shell', c)
def say(m): print(m, flush=True); log.write(m + '\n'); log.flush()
def shot(name):
    global shots; shots += 1
    open(f'{OUT}/{shots:02d}_{name}.png', 'wb').write(adb('exec-out', 'screencap', '-p', binary=True))
def nodes():
    sh('uiautomator dump /sdcard/u.xml'); x = sh('cat /sdcard/u.xml')
    return [(m[1], m[2], [int(v) for v in re.findall(r'\d+', m[3])]) for m in
            re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?content-desc="([^"]*)"[^>]*?bounds="([^"]*)"', x)]
def find(label):
    for _ in range(6):
        for t, d, b in nodes():
            if t.startswith(label) or d.startswith(label): return b
        time.sleep(1)
def step(name, ok):
    global fails
    say(('BIEN  ' if ok else 'FALLA ') + name)
    if not ok: fails += 1; shot('falla')
    return ok
def tap(label, wait=1.2):
    b = find(label)
    if not step('tocar «' + label + '»', b is not None): return False
    sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(wait); return True
def alive():
    return bool(sh('pidof net.pintaleria.app').strip())
def pen(pts):
    c = f'input stylus motionevent DOWN {pts[0][0]} {pts[0][1]};' + ''.join(f'input stylus motionevent MOVE {x} {y};' for x, y in pts[1:]) + f'input stylus motionevent UP {pts[-1][0]} {pts[-1][1]}'
    sh(c); time.sleep(.6)
def cv(): return find('Lienzo de dibujo') or [0, 0, 2560, 1600]
def P(u, v): b = CB; return int(b[0] + (b[2]-b[0])*u), int(b[1] + (b[3]-b[1])*v)
def wave(v, u0=.2, u1=.8, amp=.05):
    import math
    return [P(u0 + (u1-u0)*i/14, v + amp*math.sin(i*.9)) for i in range(15)]

def ink(c, n):
    # debe haber color cerca del punto medio del trazo
    raw = adb('exec-out', 'screencap', binary=True); w = int.from_bytes(raw[:4], 'little'); hd = len(raw) - w*int.from_bytes(raw[4:8], 'little')*4
    k = sum(1 for y in range(c[1]-110, c[1]+110, 3) for x in range(c[0]-40, c[0]+40, 4) if min(raw[hd+(y*w+x)*4:hd+(y*w+x)*4+3]) < 235)
    step(f'{n} deja trazo ({k})', k > 8)

sh('settings put global hide_error_dialogs 1'); sh('am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS')
sh('settings put secure immersive_mode_confirmations confirmed')
sh('settings put system accelerometer_rotation 0'); sh('settings put system user_rotation 0')
say(adb('install', '-r', 'app/build/outputs/apk/debug/app-debug.apk').strip())
adb('logcat', '-c')
say(sh('am start -W -n net.pintaleria.app/.GalleryActivity')); time.sleep(4)
shot('inicio')
tap('Nuevo dibujo'); shot('tamanos'); tap('Horizontal', 5)
CB = cv(); say('lienzo ' + str(CB)); shot('editor')
names = ['Lápiz', 'Tinta', 'Pincel', 'Acuarela', 'Marcador', 'Crayón', 'Aerógrafo']
swatch = ['#1D2A44', '#C62839', '#2F7FD6', '#3A8F5C', '#FFA62B', '#6B3FA0', '#E26FB0']
for i, n in enumerate(names):
    tap('Pincel', 1)            # herramienta ya activa: abre el panel
    if i == 0: shot('pinceles')
    b = [q for t, d, q in nodes() if d.startswith(n) and q[2]-q[0] > 150]
    if step('pincel ' + n, bool(b)): sh(f'input tap {(b[-1][0]+b[-1][2])//2} {(b[-1][1]+b[-1][3])//2}'); time.sleep(.6)
    tap('Color', 1)
    if i == 0: shot('color')
    tap('Color ' + swatch[i], .6)
    pen(wave(.12 + i*.125, .35, .9)); ink(P(.625, .12 + i*.125), n)
shot('trazos')
step('sigue abierta tras dibujar', alive())
tap('Deshacer'); tap('Deshacer'); shot('deshacer'); tap('Rehacer'); tap('Rehacer')
tap('Capas'); tap('Agregar capa'); shot('capas'); tap('Capas')
tap('Simetría'); tap('Mandala'); tap('Pincel', 1); pen(wave(.3, .55, .72, .08)); shot('mandala')
tap('Simetría'); tap('Sin simetría')
tap('Regla'); shot('regla'); tap('Regla')
tap('Elipse'); pen([P(.3, .3), P(.4, .5), P(.55, .8)]); tap('Rellenar'); pen([P(.42, .55), P(.42, .55)]); time.sleep(2); shot('elipse_rellena')
tap('Borrador'); pen(wave(.5)); shot('borrador')
tap('Mover capa'); pen([P(.4, .4), P(.45, .5), P(.55, .55)]); shot('mover'); tap('Listo', 2)
tap('Guardar o compartir'); tap('Guardar imagen', 5)
step('imagen en la Galería', '.png' in sh('ls /sdcard/Pictures/Pintaleria'))
tap('Volver a mis dibujos', 5); shot('galeria')
sh('am force-stop net.pintaleria.app'); sh('am start -W -n net.pintaleria.app/.GalleryActivity'); time.sleep(3)
tap('Dibujo', 5); CB = cv(); shot('reabierto')
tap('Volver a mis dibujos', 3)
tap('Lámina para colorear', 3); shot('laminas'); tap('Mariposa', 6)
CB = cv(); tap('Rellenar')
for u, v in ((.62, .16), (.70, .22), (.38, .16), (.30, .22), (.63, .62), (.37, .62)): pen([P(u, v), P(u, v)]); time.sleep(1.2)
shot('lamina_coloreada')
sh('settings put system user_rotation 1'); time.sleep(4); shot('girada'); step('sigue abierta al girar', alive())
crash = adb('logcat', '-d', '-b', 'crash'); own = 'net.pintaleria' in crash
step('sin cierres inesperados', not own)
open(OUT + '/logcat.txt', 'w').write(crash + '\n' + '\n'.join(l for l in adb('logcat', '-d').splitlines() if 'pintaleria' in l.lower() or 'AndroidRuntime' in l)[-60000:])
say(sh('dumpsys meminfo net.pintaleria.app | grep -E "TOTAL|Graphics|Native Heap" | head -4'))
say(f'fallas: {fails}'); sys.exit(1 if fails else 0)
