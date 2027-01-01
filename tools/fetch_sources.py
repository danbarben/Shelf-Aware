#!/usr/bin/env python3
"""Descarga de fichas.universomarvel.com lo que necesita build_catalog.py, y solo lo que haya cambiado.

Uso: fetch_sources.py DIR [--solo-faltan]

Cada página guardada lleva como fecha la que dio el servidor, y con ella se pregunta «¿ha cambiado desde entonces?».
Cada semana se revisa lo que está vivo (series y tomos recientes, meses cercanos) y una parte del resto, por turnos.
Con --solo-faltan no se revisa nada: solo se baja lo que aún no está.
"""
import concurrent.futures as cf, datetime, email.utils, html, os, re, subprocess, sys, threading, time, urllib.error, urllib.request, zlib

W = sys.argv[1]
HERE = os.path.dirname(os.path.abspath(__file__))
SITE = 'https://fichas.universomarvel.com/'
AGENT = 'ShelfAware-catalog/1.0'
MESES = 'enero febrero marzo abril mayo junio julio agosto septiembre octubre noviembre diciembre'.split()
TODAY = datetime.date.today()
WEEK = TODAY.toordinal() // 7
stop = threading.Event()


def get(url, path):
    """'nuevo', 'igual', 'no existe' o 'fallo'."""
    ask = urllib.request.Request(SITE + url, headers={'User-Agent': AGENT})
    if os.path.exists(path): ask.add_header('If-Modified-Since', email.utils.formatdate(os.path.getmtime(path), usegmt=True))
    for wait in (2, 10, 0):
        if stop.is_set(): return 'fallo'
        try:
            with urllib.request.urlopen(ask, timeout=30) as r:
                body, when = r.read(), r.headers.get('Last-Modified')
            if len(body) < 300 or r.length: raise OSError('página incompleta')
            with open(path + '.tmp', 'wb') as f: f.write(body)
            if when: os.utime(path + '.tmp', (email.utils.parsedate_to_datetime(when).timestamp(),) * 2)
            os.replace(path + '.tmp', path)
            return 'nuevo'
        except urllib.error.HTTPError as e:
            if e.code == 304: return 'igual'
            if e.code == 404: return 'no existe'
            if e.code in (401, 403, 429):  # la web no quiere: no se insiste
                stop.set(); print('la web rechaza la descarga:', e.code, url, flush=True); return 'fallo'
        except OSError: pass
        time.sleep(wait)
    return 'fallo'


def batch(name, folder, pages):
    """[pages]: (dirección, archivo)."""
    os.makedirs(f'{W}/{folder}', exist_ok=True)
    def one(p):
        out = get(p[0], f'{W}/{folder}/{p[1]}'); time.sleep(.25); return out
    with cf.ThreadPoolExecutor(3) as pool: got = list(pool.map(one, pages))
    count = {k: got.count(k) for k in ('nuevo', 'igual', 'no existe', 'fallo')}
    print(f'{name}: {len(pages)} páginas,', ', '.join(f'{v} {k}' for k, v in count.items() if v), flush=True)
    if stop.is_set() or count['fallo'] > max(3, len(pages) // 100): sys.exit(f'{name}: demasiados fallos')


def due(path, turns, live=False):
    """Si toca revisarla: si falta, si está viva, si cambió hace poco o si es su turno."""
    if not os.path.exists(path): return True
    if '--solo-faltan' in sys.argv: return False
    if live or time.time() - os.path.getmtime(path) < 90 * 86400: return True
    return zlib.crc32(os.path.basename(path).encode()) % turns == WEEK % turns


os.makedirs(W, exist_ok=True)
if get('indicecorrespondenciasusa.html', W + '/indice.html') == 'fallo' or not os.path.exists(W + '/indice.html'): sys.exit('sin índice')
idx = open(W + '/indice.html', 'rb').read().decode('cp1252', 'replace')
open(W + '/idx.html', 'w', encoding='utf8').write(idx)

# Series desde 1998, más las cabeceras largas que empezaron antes y siguen después.
OLD = re.compile(r'^(Amazing Spider-Man|Avengers|Fantastic Four|Captain America|Incredible Hulk|Invincible Iron Man|Iron Man|Thor|Daredevil|Uncanny X-Men|X-Men|Wolverine|Thunderbolts|Deadpool|Generation X|X-Force|X-Factor|Cable|Peter Parker|Spectacular Spider-Man|Journey Into Mystery|Ka-Zar|Heroes for Hire|Excalibur|Mighty Thor|Punisher|New Mutants|Alpha Flight|Quicksilver|Maverick)\b', re.I)
series = {}
for u, n in re.findall(r'<option value="\./correspondenciasusa/([^"/]+)">([^<]*)</option>', idx):
    n = html.unescape(n).strip()
    y = re.search(r'\((\d{4})\)', n)
    y = int(y[1]) if y else 0
    if y >= 1998 or not y or OLD.match(n): series.setdefault(u, y)
if len(series) < 3000: sys.exit(f'el índice solo trae {len(series)} series')
batch('series', 'um', [('correspondenciasusa/' + u, u) for u, y in series.items() if due(f'{W}/um/{u}', 4, y >= TODAY.year - 1)])

months = [(y, m) for y in range(1998, TODAY.year + 2) for m in range(1, 13)]
near = lambda y, m: -6 <= (y - TODAY.year) * 12 + m - TODAY.month
batch('meses', 'mes', [(f'fechas/{y}_{MESES[m - 1]}.html', f'{y}_{MESES[m - 1]}.html') for y, m in months if due(f'{W}/mes/{y}_{MESES[m - 1]}.html', 13, near(y, m))])

# Cada vuelta puede descubrir colecciones de tomos que hay que bajar enteras.
seen = set()
for turn in range(3):
    ids = set(subprocess.run([sys.executable, HERE + '/build_catalog.py', W, '--fichas'], check=True, capture_output=True, text=True).stdout.split()) - seen
    if not ids: break
    batch('fichas', 'esp', [(f'esp/{i}.html', f'{i}.html') for i in sorted(ids) if due(f'{W}/esp/{i}.html', 13)])
    seen |= ids
