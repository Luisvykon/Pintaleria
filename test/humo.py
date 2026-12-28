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
def tap(label, wait=1.2, exact=False):
    b = next((q for t, d, q in nodes() if t == label), None) if exact else find(label)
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
GROUPS = ['Básicos', 'Plumas', 'Lápices', 'Pinceles', 'Aerógrafos', 'Efectos', 'Tramas']
def use(group, name, color=None):
    """Elige grupo y pincel en el panel, recorriendo las pestañas si hace falta."""
    for _ in range(3):
        if any(d.startswith('Pulso firme') or t in GROUPS and b[1] > 200 for t, d, b in nodes()): break
        tap('Pincel', 1)
    for _ in range(5):
        ns = [(t, b) for t, d, b in nodes() if t in GROUPS and b[1] > 200]
        hit = [b for t, b in ns if t == group and b[2]-b[0] > 60]
        if hit: break
        if not ns: break
        y = (ns[0][1][1] + ns[0][1][3]) // 2; left = GROUPS.index(group) > GROUPS.index(ns[0][0])
        sh(f'input swipe {560 if left else 260} {y} {260 if left else 560} {y} 250'); time.sleep(.7)
    if not step('grupo ' + group, bool(hit)): return
    sh(f'input tap {(hit[0][0]+hit[0][2])//2} {(hit[0][1]+hit[0][3])//2}'); time.sleep(.9)
    b = [q for t, d, q in nodes() if (d == name or d == name + ', seleccionado') and q[2]-q[0] > 300]
    if step('pincel ' + name, bool(b)): sh(f'input tap {(b[-1][0]+b[-1][2])//2} {(b[-1][1]+b[-1][3])//2}'); time.sleep(.5)
    if color: tap('Color', .8); tap('Color ' + color, .5)
def row(k, n, name, amp=.035):
    v = (k + .5) / n; pen(wave(v, .35, .93, amp)); ink(P(.64, v), name)
use('Básicos', 'Lápiz', '#1D2A44'); shot('pinceles')
sets = [('Básicos', [('Lápiz', None), ('Tinta', '#C62839'), ('Pincel', '#2F7FD6'), ('Acuarela', '#3A8F5C'), ('Marcador', '#FFA62B'), ('Crayón', '#6B3FA0'), ('Aerógrafo', '#E26FB0')]),
        ('Plumas', [('Plumilla', '#1D2A44'), ('Punta fina', None), ('Caligrafía', None), ('Tinta seca', None), ('Rotulador', None)]),
        ('Pinceles', [('Óleo', '#C62839'), ('Pincel plano', None), ('Gouache', '#2F7FD6'), ('Acuarela húmeda', None), ('Abanico', '#7A4A2B')]),
        ('Efectos', [('Estrellas', '#FFA62B'), ('Corazones', '#C62839'), ('Hojas', '#3A8F5C'), ('Flores', '#E26FB0'), ('Burbujas', '#2F7FD6'), ('Pasto', '#3A8F5C'), ('Copos', '#4CC3C7'), ('Confeti', '#C62839')]),
        ('Tramas', [('Trama de puntos', '#1D2A44'), ('Trama de líneas', None), ('Trama cruzada', None)])]
for gi, (g, bs) in enumerate(sets):
    if gi: tap('Seleccionar', .5); tap('Quitar selección', .5); tap('Borrar lo seleccionado', .6); tap('Pincel', .5)
    for k, (n, c) in enumerate(bs): use(g, n, c); row(k, len(bs), n)
    shot('trazos_' + str(gi))
step('sigue abierta tras dibujar', alive())
tap('Deshacer'); tap('Deshacer'); tap('Rehacer'); tap('Rehacer')
tap('Seleccionar', .5); tap('Borrar lo seleccionado', .6)
# dedo y desenfoque entre dos colores
use('Básicos', 'Marcador', '#C62839'); tap('Rectángulo', .5); 
pen([P(.1, .15), P(.2, .4), P(.3, .6)]); tap('Rellenar', .4); pen([P(.2, .4), P(.2, .4)]); time.sleep(1.5)
tap('Dedo', .4); [pen([P(.24 + .003*i, .2 + .1*k) for i in range(30)]) for k in range(4)]
tap('Desenfocar', .4); pen([P(.1 + .006*i, .6) for i in range(30)]); shot('dedo_y_desenfoque')
# selección, relleno dentro y transformación
tap('Seleccionar', .5); shot('barra_seleccion')
import math
pen([P(.65 + .16*math.cos(i/4), .4 + .25*math.sin(i/4)) for i in range(26)]); shot('seleccion')
tap('Rellenar', .4); pen([P(.65, .4), P(.65, .4)]); time.sleep(1.5); shot('relleno_en_seleccion')
tap('Mover capa', .8); tap('Perspectiva', .4); shot('perspectiva_antes')
tap('Girar 90 grados', .5); tap('Voltear a lo ancho', .5); shot('transformada'); tap('Listo', 1.5)
tap('Seleccionar', .4); tap('Quitar selección', .5)
# recorte
tap('Capas', .8); tap('Agregar capa', .6); tap('Recortar a la de abajo', .5); shot('capas'); tap('Capas', .4)
use('Tramas', 'Trama de puntos', '#FFD84D'); pen(wave(.4, .35, .95, .1)); shot('recorte')
# texto y filtros
tap('Texto', 1); sh('input text Pintaleria'); time.sleep(.6); shot('dialogo_texto'); tap('Agregar', 2, True); shot('texto'); tap('Listo', 1.5)
tap('Filtros', 1); shot('filtros'); tap('Tono, saturación', 3); b = find('Tono, 50')
if step('control del filtro', b is not None): sh(f'input tap {b[0] + (b[2]-b[0])*3//4} {b[3]-30}'); time.sleep(3); shot('filtro_vista'); tap('Aplicar', 3)
step('sigue abierta tras filtrar', alive())
tap('Simetría'); tap('Mandala'); use('Plumas', 'Plumilla', '#6B3FA0'); pen(wave(.3, .55, .72, .08)); shot('mandala')
tap('Simetría'); tap('Sin simetría')
tap('Regla', .8); tap('Regla recta', .6); shot('regla'); tap('Regla', .8); tap('Líneas hacia', .6); pen(wave(.7, .6, .9, .04)); shot('regla_radial'); tap('Regla', .8); tap('Sin regla', .5)
tap('Ver en espejo', .6); shot('espejo'); tap('Ver en espejo', .5)
tap('Guardar o compartir'); tap('Crear video', 1.5); tap('15 segundos', 2)
for _ in range(60):
    if '.mp4' in sh('ls /sdcard/Movies/Pintaleria'): break
    time.sleep(2)
time.sleep(2); mp = sh('ls -l /sdcard/Movies/Pintaleria'); say(mp.strip()); step('video del proceso', '.mp4' in mp and 'pending' not in mp)
sh('cp /sdcard/Movies/Pintaleria/*.mp4 /sdcard/v.mp4'); adb('pull', '/sdcard/v.mp4', OUT + '/proceso.mp4')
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
sh('settings put system user_rotation 0'); time.sleep(2)
g = sh('am instrument -w net.pintaleria.app/.Gestos'); say(g.strip()); fails += g.count('FALLA') + (0 if 'BIEN' in g else 1)
for n in ('pluma', 'girado', 'color', 'regla'): adb('pull', f'/sdcard/Android/data/net.pintaleria.app/files/gestos_{n}.png', OUT + f'/gestos_{n}.png')
crash = adb('logcat', '-d', '-b', 'crash'); own = 'net.pintaleria' in crash
step('sin cierres inesperados', not own)
open(OUT + '/logcat.txt', 'w').write(crash + '\n' + '\n'.join(l for l in adb('logcat', '-d').splitlines() if 'pintaleria' in l.lower() or 'AndroidRuntime' in l)[-60000:])
say(sh('dumpsys meminfo net.pintaleria.app | grep -E "TOTAL|Graphics|Native Heap" | head -4'))
say(f'fallas: {fails}'); sys.exit(1 if fails else 0)
