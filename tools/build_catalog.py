#!/usr/bin/env python3
"""Construye app/src/main/assets/catalog.db.

Uso: build_catalog.py DIR [--fichas | -v]
DIR contiene um/ (correspondencias USA), mes/ (fechas de portada), esp/ (fichas españolas),
idx.html (índice). Los descarga fetch_sources.py de fichas.universomarvel.com.
--fichas no construye nada: escribe qué fichas españolas hacen falta.
"""
import collections, hashlib, html, json, os, re, sqlite3, sys, time, unicodedata

W = sys.argv[1]
HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, '../app/src/main/assets')
MESES = 'enero febrero marzo abril mayo junio julio agosto septiembre octubre noviembre diciembre'.split()


def key(s):  # igual que Catalog.key en Kotlin
    s = unicodedata.normalize('NFD', s.lower())
    s = ''.join(c for c in s if unicodedata.category(c) != 'Mn').replace('&', ' and ')
    s = re.sub(r"['’.]", '', s)
    return re.sub(r'[^a-z0-9]+', ' ', s).strip()


def skey(s):
    """Clave de comparación: mismas palabras en cualquier orden."""
    s = re.sub(r'\bversus\b', 'vs', re.sub(r'\b(the|and|a|of)\b', ' ', key(s)))
    s = s.replace('spider man', 'spiderman').replace('x men', 'xmen').replace('embeded', 'embedded').replace('frontline', 'front line')
    return ' '.join(sorted(s.split()))


def read(p):
    return open(p, 'rb').read().decode('cp1252', 'replace')


def text(s):
    return re.sub(r'\s+', ' ', html.unescape(re.sub(r'<[^>]+>', '', s))).strip()


def split(name):
    """'Avengers vol.1, The (1963)' -> ('The Avengers', 1, 1963)"""
    y = re.search(r'\((\d{4})\)\s*$', name)
    year = int(y[1]) if y else 0
    name = re.sub(r'\s*\((\d{4})\)\s*$', '', name)
    v = re.search(r'\s*\bvol\.?\s*(\d+)', name, re.I)
    vol = int(v[1]) if v else 0
    if v: name = name[:v.start()] + name[v.end():]
    name = re.sub(r'\s*\(Serie (regular|limitada)\)', '', name)
    name = re.sub(r'^(.*), (The|A)$', r'\2 \1', name.strip(' ,'))
    return re.sub(r'\s+', ' ', name).strip(), vol, year


# --- fechas de portada ---
dates = collections.defaultdict(set)
for f in os.listdir(W + '/mes'):
    y, m = f[:-5].split('_')
    ym = int(y) * 100 + MESES.index(m) + 1
    for t in re.findall(r'<A HREF="\.\./usa/[^"]*">(.*?)</A>', read(f'{W}/mes/{f}'), re.S | re.I):
        t = re.sub(r'-?\s*LGY.*$', '', re.sub(r'\s*\(Vol\.?\s*\d+ #\d+\)$', '', text(t), flags=re.I))
        m2 = re.match(r'(.*?)(?:\s*#\s*(\S+))?$', t)
        name, vol, _ = split(m2[1])
        dates[(skey(name), vol, (m2[2] or '').upper())].add(ym)

# --- series, números y ediciones ---
idx = open(W + '/idx.html', encoding='utf8').read()
names = {}
for u, n in re.findall(r'<option value="\./correspondenciasusa/([^"]+)">([^<]*)</option>', idx):
    names.setdefault(u, html.unescape(n).strip())
series, issues, editions, links = {}, {}, {}, []
seen_key = {}
usa = {}  # número -> ficha USA, que da nombre a su portada
for f in sorted(os.listdir(W + '/um')):
    if f not in names: continue
    title, vol, year = split(names[f])
    sid = f[:-5]
    raw = read(f'{W}/um/{f}')
    rows = re.split(r'<th width="45%">', raw)[1:]
    pos = 0
    for r in rows:
        head, _, rest = r.partition('</th>')
        h = re.sub(r'\s*\(\d+ª Historia\)', '', text(head))
        h = re.sub(r'-?\s*LGY.*$', '', h)
        if not h: continue
        # Se toma lo que sigue a la última almohadilla: «Civil War Vol.1 #1».
        m = re.search(r'#\s*([^\s#]+)(.*)$', h)
        num = m[1].strip(',.;') if m else ''
        base = h[:m.start()] if m else h
        t2, v2, _ = split(base)
        # Las páginas de una serie incluyen a veces anuales o especiales: conservan su propio nombre.
        extra = skey(t2) != skey(title)
        s = sid
        if extra:
            s = sid + '~' + key(t2).replace(' ', '-')[:40]
        if s not in series: series[s] = (t2 if extra else title, v2 or vol, year)
        iid = f'{s}#{num}'
        u = re.search(r'usa[\\/]([^\\/"]+)\.html', head, re.I)
        if u: usa.setdefault(iid, u[1])
        if iid not in issues:
            pos += 1
            ds = dates.get((skey(t2), v2 or vol, num.upper()), set())
            ds = [d for d in ds if not year or year - 1 <= d // 100 <= year + 2 + (pos + 1) / 9]
            issues[iid] = [s, num, min(ds) if ds else 0, pos]
        for href, name, tail in re.findall(r'<LI>\s*<A\s+HREF="([^"]*)"[^>]*>(.*?)</A>(.*?)(?=<LI>|</th>|$)', rest, re.S | re.I):
            m = re.search(r'esp[\\/]([^\\/"]+)\.html', href)
            if not m: continue
            eid = m[1]
            tail = text(tail)
            st = re.search(r'\((\d+)ª', tail)
            pub = tail.rsplit(' - ', 1)[-1].strip(' -') if ' - ' in tail else ''
            pub = re.sub(r'^\(.*?\)\s*', '', pub)
            editions.setdefault(eid, (text(name), pub))
            links.append((iid, eid, int(st[1]) if st else 99))

# --- fichas españolas: título, fecha y si es un tomo ---
LINES = ['Marvel Saga TPB', 'Marvel Saga', 'Marvel Premiere', 'Marvel Omnibus', 'Marvel Now! Deluxe', 'Marvel Deluxe', 'Marvel Must-Have',
         'Marvel Integral', 'Marvel Héroes', 'Marvel Gold', 'Marvel Essentials', 'Marvel Knights', 'Marvel Limited Edition', 'Biblioteca Marvel',
         '100% Marvel HC', '100% Marvel', 'Marvel Cinematic Collection', 'Marvel Grandes Tesoros', 'Colección Heroes Return', 'La Colección Completa',
         'Best of Marvel Essentials', 'Best of Marvel', 'Extra Superhéroes', 'Colección Extra Superhéroes', 'Marvel Graphic Novels', 'Décadas', 'Marvel Pocket']
BOOKLINES = {key(l) for l in LINES}


def ficha(eid):
    p = f'{W}/esp/{eid}.html'
    if not os.path.exists(p): return '', '', None, ''
    raw = re.sub(r'(?s)<(script|style).*?</\1>', '', read(p))
    lines = [re.sub(r'\s+', ' ', html.unescape(l)).strip() for l in re.sub(r'<[^>]+>', '\n', raw).split('\n')]
    lines = [l for l in lines if l]
    title = ''
    for i, l in enumerate(lines):
        if re.match(r'T[íi]tulo del (C[óo]mic|Tomo)', l, re.I) and i + 1 < len(lines):
            title = lines[i + 1]; break
    if re.match(r'(Este n|Historia|Contiene|Comentarios|Datos)', title): title = ''
    date = next((m[0] for l in lines if (m := re.match(r'(%s)( de)? \d{4}(?=$| - 1ª)' % '|'.join(MESES), l, re.I))), '')
    pages = next((int(m[1]) for l in lines if (m := re.match(r'(\d+) p[áa]g', l, re.I))), 0)
    fmt = next((l for l in lines if re.match(r'(Tomo|Libro|Grapa|Comic-?book|Cuadernillo|R[úu]stica|Cart)', l, re.I)), '')
    book = None
    if re.match(r'(Tomo|Libro|R[úu]stica|Cart)', fmt, re.I) or pages >= 96: book = True
    elif fmt or pages: book = False
    return title, date.lower().replace(' de ', ' '), book, fmt


def codigos(eid):
    '''Códigos de barras de todas las ediciones de la ficha. Los 977 (prensa) son comunes a toda una serie.'''
    p = f'{W}/esp/{eid}.html'
    if not os.path.exists(p): return set()
    t = re.sub(r'<[^>]+>', '\n', re.sub(r'(?s)<!--.*?-->', '', read(p)))
    out = {re.sub(r'\D', '', x)[:13] for x in re.findall(r'(?:CB|ISBN)[^:\n]{0,30}:\s*(\d[\d\- ]{7,})', t)}
    return {x for x in out if re.match(r'97[789]\d{10}$', x) and sum(int(d) * (3 if i % 2 else 1) for i, d in enumerate(x)) % 10 == 0}


def line_of(name):
    k = key(name)
    for l in sorted(LINES, key=len, reverse=True):
        if k.startswith(key(l)): return l
    return re.sub(r'\s*(Vol\.?\s*\d+)?\s*(nº.*|#.*)?$', '', name, flags=re.I).strip(' :.') or name


if '--fichas' in sys.argv:
    # Todos los tomos, sean de la época que sean, y lo que no lleva número. De las demás colecciones se miran
    # el primer número, el central y el último: si la mayoría son tomos, hacen falta todos; si no, basta con el nombre.
    faltan, otras = set(), collections.defaultdict(list)
    for eid, (name, _) in editions.items():
        m = re.search(r'(?:nº|#)\s*(\d*)', name)
        if not m or key(line_of(name)) in BOOKLINES: faltan.add(eid)
        else: otras[key(line_of(name))].append((int(m[1] or 0), eid))
    for suyos in otras.values():
        suyos.sort()
        muestra = {suyos[i][1] for i in (0, len(suyos) // 2, -1)}
        faltan |= {e for _, e in suyos} if sum(bool(ficha(e)[2]) for e in muestra) * 2 > len(muestra) else muestra
    print('\n'.join(sorted(faltan))); sys.exit()

EDS = {}
for eid, (name, pub) in editions.items():
    title, date, book, fmt = ficha(eid)
    line = line_of(name)
    if key(line) in BOOKLINES: book = True
    m = re.search(r'(?:nº|#)\s*([\d.]+)', name)
    num = m[1].strip('.') if m else ''
    nice = re.sub(r'\s*Vol\.?\s*1(?=\s|$)', '', name, flags=re.I)
    nice = re.sub(r'\s+', ' ', nice).strip()
    if skey(title) == skey(name): title = ''
    y = int(date.split()[-1]) if date else 0
    mm = MESES.index(date.split()[0]) + 1 if date else 0
    EDS[eid] = (eid, nice, title, line, 1 if book else 0, pub, date, f'https://fichas.universomarvel.com/esp/{eid}.html', num,
                key(f'{name} {num} {title} {pub}'), y * 100000 + mm * 1000 + (int(float(num)) if num and num.count('.') < 2 else 0) % 1000)

# Fecha aproximada, solo para emparejar: vecinos fechados de la misma serie y, si no hay, el año de inicio.
def fnum(n):
    m = re.match(r'-?\d+(\.\d+)?', n)
    return float(m[0]) if m else 1.0


approx, por_serie = {}, collections.defaultdict(list)
for iid, (s, num, ym, pos) in issues.items(): por_serie[s].append((fnum(num), ym, iid))
for s, l in por_serie.items():
    known = [(n, ym // 100 + (ym % 100 - 1) / 12) for n, ym, _ in l if ym]
    first = min(n for n, _, _ in l)
    for n, ym, iid in l:
        if ym: approx[iid] = ym // 100 + (ym % 100 - 1) / 12
        elif known:
            k = min(known, key=lambda k: abs(k[0] - n)); approx[iid] = k[1] + (n - k[0]) / 12
        elif series[s][2]: approx[iid] = series[s][2] + .3 + max(0, n - first) / 12

# --- eventos ---
by_title = collections.defaultdict(list)
for iid, (s, num, ym, pos) in issues.items():
    by_title[(skey(series[s][0]), num.upper())].append(iid)
ALIAS = {}
FIX = json.load(open(HERE + '/correcciones.json'))
unmatched, LAST = [], {}


def expand(rest):
    rest = rest.replace('–', '-').replace('½', '1/2')
    rest = re.sub(r'(?i)\band\b|&|\bto\b', lambda m: '-' if m[0].lower() == 'to' else ',', rest)
    rest = re.split(r'\s-\s(?![#\d])|\s\(|\baka\b| starring| extra-large', rest)[0]
    out = []
    for p in re.split(r',|\s-\s(?=#)(?!#\d+\s*$)', rest):
        p = p.replace('#', '').strip(' .;')
        p = re.sub(r'(?<=\d)-(?=\d+-\d+$)', ',', p) if re.match(r'^\d+-\d+-\d+$', p) else p
        for q in p.split(','):
            q = q.strip().split(' ')[0] if not re.match(r'^\d+ ?- ?\d+$', q.strip()) else q.replace(' ', '')
            m = re.match(r'^(\d+)-(\d+)$', q)
            if m and int(m[2]) > int(m[1]) and int(m[2]) - int(m[1]) < 40: out += [str(n) for n in range(int(m[1]), int(m[2]) + 1)]
            elif (m := re.match(r'^(\d+)\.(\d)-(\d+)\.(\d)$', q)): out += [f'{m[1]}.{n}' for n in range(int(m[2]), int(m[4]) + 1)]
            elif q: out.append(q)
    return out


def match(title, num, year):
    t = skey(ALIAS.get(title, title))
    cands = []
    for n in ([num.upper(), re.sub(r'(?<=\d)[. ]?(AU|AI|INH|NOW)$', '', num.upper()), re.sub(r'(?<=\d)[. ]?(AU|AI|INH|NOW)$', r'.\1', num.upper())] + (['', '1'] if num in ('1', '001') else []) if num else ['', '1']):
        cands += by_title.get((t, n), [])
    best = None
    for iid in dict.fromkeys(cands):
        d = abs(approx.get(iid, year + 1.7) - (year + .6))
        if d <= 2.3 and (best is None or d < best[0]): best = (d, iid)
    if best: return best[1]
    # Cabeceras históricas renumeradas (Journey into Mystery #622): un número tan alto no admite duda.
    alt = [i for i in cands if num.isdigit() and int(num) >= 400 and series[issues[i][0]][2] < 1998]
    return alt[0] if len(set(alt)) == 1 else None


EV, ITEMS = [], []
SECT = [(r'^(I\. )?.*\b(prologue|prelude|road to|march to|countdown$)', 'pre'), (r'aftermath|epilogue|^after', 'post'), (r'main|^empyre$|^infinity wars$|axis$|dawn of x$|gang war', 'tie')]
raw_events = json.load(open(HERE + '/eventos.json'))
for o, (eid, file, es, orig, year, mains, summary) in enumerate(raw_events):
    fx = FIX.get(eid, {})
    ALIAS = {**FIX.get('*', {}).get('alias', {}), **fx.get('alias', {})}
    mk = {skey(m) for m in mains}
    src = json.load(open(HERE + '/fuentes.json'))[file]
    EV.append([eid, es, orig, year, o, summary, src])
    role, pos, used = None, 0, set()
    for l in open(f'{HERE}/eventos/{file}.txt', encoding='utf8'):
        l = l.replace('\ufeff', '').replace('\u2019', "'").replace('\u2018', "'").replace('\xa0', ' ').replace('\ufffd', '').strip()
        for a, b in fx.get('sustituir', []): l = l.replace(a, b)
        if not l or any(re.search(p, l) for p in fx.get('omitir', [])): continue
        note = 'pre' if re.search(r'\(?prelude|\(?prologue', l, re.I) else 'post' if re.search(r'epilogue\)?$', l, re.I) else None
        l = re.sub(r'^(Chapter \d+|Prelude): ', '', l)
        if '#' not in l:
            t = re.split(r'\s\(|\s–\s(?=.{30})|\s+“', l)[0].strip(' .')
            hit = match(t, '', year)
            if not hit:
                r = next((r for p, r in SECT if re.search(p, l.lower())), None)
                if r:
                    role = r if r != 'tie' else None
                    continue
            pairs = [(t, issues[hit][1] if hit else '', hit)]
        else:
            t, rest = l.split('#', 1)
            t = re.sub(r'\(?\b(vol\.?|v)\s*\d+\)?|\(\d{4}\w?\)|\(vol\.?\d+\)', '', t, flags=re.I)
            t = re.sub(r'\s+', ' ', t).strip(' :-–')
            pairs = [(t, n, match(t, n, year)) for n in (x.strip('.') for x in expand('#' + rest)) if n]
        for t, n, hit in pairs:
            label = f'{t} #{n}' if n else t
            if hit and hit in used or label in used: continue
            used.add(hit or label)
            full = skey(series[issues[hit][0]][0]) if hit else skey(t)
            r = 'main' if '*' in mains or full in mk or skey(t) in mk else 'tie'
            if (role or note) and not (r == 'main' and '*' not in mains and full == skey(orig)): r = role or note or r
            if r == 'main' and '.' in n: r = 'tie'
            lim = fx.get('principal', {}).get(full)
            if lim and r == 'main' and not (lim[0] <= float(re.match(r'\d+', n)[0]) <= lim[1]): r = 'tie'
            pos += 1
            ITEMS.append((eid, pos, hit, label, r)); LAST[eid] = pos
            if not hit:
                w = set(skey(ALIAS.get(t, t)).split())
                sug = {series[issues[i][0]][0] + f' v{series[issues[i][0]][1]}' for (k, m), ii in by_title.items() if m in (n.upper(), '' if n == '1' else n.upper()) and (len(w & set(k.split())) >= max(1, len(w) - 1)) for i in ii if abs(approx.get(i, 0) - year) < 2.6}
                unmatched.append((eid, 'SIN FICHA', label, '; '.join(sorted(sug)[:4])))

# Las fuentes agrupan cruces bajo «preludio»: entre la primera y la última entrega principal son cruces.
borde = {}
for e, p, *_, r in ITEMS:
    if r == 'main': borde[e] = (min(borde.get(e, (p, p))[0], p), max(borde.get(e, (p, p))[1], p))
ITEMS = [(e, p, h, l, 'tie' if r == 'pre' and p > borde[e][0] or r == 'post' and p < borde[e][1] else r) for e, p, h, l, r in ITEMS]

# --- volcado ---
db = os.path.join(ASSETS, 'catalog.db')
if os.path.exists(db): os.remove(db)
c = sqlite3.connect(db)
c.executescript('''PRAGMA page_size=4096;
CREATE TABLE series(id TEXT PRIMARY KEY, title TEXT, key TEXT, vol INT, year INT) WITHOUT ROWID;
CREATE TABLE author(id INTEGER PRIMARY KEY, key TEXT, name TEXT, writes INT, draws INT);
CREATE TABLE credit(issue_id TEXT, author_id INT, role INT, PRIMARY KEY(issue_id, author_id, role)) WITHOUT ROWID;
CREATE TABLE issue(id TEXT PRIMARY KEY, series_id TEXT, number TEXT, ym INT, pos INT, cover TEXT) WITHOUT ROWID;
CREATE TABLE edition(id TEXT PRIMARY KEY, name TEXT, title TEXT, line TEXT, book INT, publisher TEXT, date TEXT, url TEXT, num TEXT, key TEXT, sort INT, cover TEXT) WITHOUT ROWID;
CREATE TABLE issue_edition(issue_id TEXT, edition_id TEXT, story INT, PRIMARY KEY(issue_id,edition_id,story)) WITHOUT ROWID;
CREATE TABLE isbn(code TEXT, edition_id TEXT, PRIMARY KEY(code,edition_id)) WITHOUT ROWID;
CREATE TABLE event(id TEXT PRIMARY KEY, title TEXT, original TEXT, year INT, ord INT, summary TEXT, source TEXT, prev TEXT, next TEXT, summary_en TEXT);
CREATE TABLE stage(first TEXT PRIMARY KEY, pos INT, title TEXT, title_en TEXT, text TEXT, text_en TEXT) WITHOUT ROWID;
CREATE TABLE event_item(event_id TEXT, pos INT, issue_id TEXT, label TEXT, role TEXT, PRIMARY KEY(event_id,pos));
CREATE TABLE context(event_id TEXT, pos INT, must INT, needs TEXT, issue_id TEXT, why TEXT, why_en TEXT, PRIMARY KEY(event_id,pos)) WITHOUT ROWID;
CREATE TABLE synopsis(issue_id TEXT PRIMARY KEY, text TEXT, text_en TEXT) WITHOUT ROWID;''')
# Portada sin clave: la de la ficha USA o, si no existe, la de la edición española con menos números que lo incluye.
eds_of, content = collections.defaultdict(set), collections.defaultdict(set)
for i, e, n in links: eds_of[i].add((e, n)); content[e].add(i)


def cover(i):
    if i in usa: return 'usa/' + usa[i]
    best = min(eds_of[i], key=lambda x: (len(content[x[0]]), EDS[x[0]][4], x[1], x[0]), default=None)
    return 'esp/' + best[0] if best else ''


usados = {i[0] for i in issues.values()}
c.executemany('INSERT INTO series VALUES(?,?,?,?,?)', [(s, t, key(t), v, y) for s, (t, v, y) in series.items() if s in usados])
# Autores y fechas de portada, de Marvel Database: ver fetch_credits.py. Lo de la fuente principal manda.
CRED = {}
for p in (HERE + '/creditos.tsv', W + '/creditos.tsv'):
    if os.path.exists(p):
        for l in open(p, encoding='utf8'):
            i, ym, *quien = l.rstrip('\n').split('\t')
            if i in issues: CRED[i] = (int(ym), *([n for n in q.split(';') if key(n)] for q in quien))
for i, (ym, *_) in CRED.items():
    if not issues[i][2] and ym % 100: issues[i][2] = ym
c.executemany('INSERT INTO issue VALUES(?,?,?,?,?,?)', [(i, *v, cover(i)) for i, v in issues.items()])
grafias, firmas = collections.defaultdict(collections.Counter), set()
for i, (_, *quien) in CRED.items():
    for papel, lista in enumerate(quien, 1):
        for n in lista: grafias[key(n)][n] += 1; firmas.add((key(n), i, papel))
AUT = {k: n for n, k in enumerate(sorted(grafias), 1)}
c.executemany('INSERT INTO author VALUES(?,?,?,?,?)', [(AUT[k], k, v.most_common(1)[0][0], 0, 0) for k, v in grafias.items()])
c.executemany('INSERT INTO credit VALUES(?,?,?)', [(i, AUT[k], p) for k, i, p in firmas])
c.execute('UPDATE author SET writes=(SELECT COUNT(*) FROM credit WHERE author_id=author.id AND role=1), draws=(SELECT COUNT(*) FROM credit WHERE author_id=author.id AND role=2)')
c.executemany('INSERT INTO edition VALUES(?,?,?,?,?,?,?,?,?,?,?,?)', [(*e, 'esp/' + e[0]) for e in EDS.values()])
c.executemany('INSERT OR IGNORE INTO issue_edition VALUES(?,?,?)', links)
c.executemany('INSERT INTO isbn VALUES(?,?)', [(x, e) for e in EDS for x in codigos(e)])
# Tomos añadidos a mano. Su portada es la del primer número USA que incluyen.
for l in open(HERE + '/tomos.tsv', encoding='utf8'):
    if l.startswith('#') or not l.strip(): continue
    eid, isbn, line, num, title, date, url, nums = l.rstrip('\n').split('\t')
    if (ya := c.execute('SELECT edition_id FROM isbn WHERE code=?', (isbn,)).fetchone()):
        # Mandan los datos de la fuente, pero con el id de siempre: así sigue en la colección de quien ya lo tenga.
        print('ya está en la fuente, se puede quitar de tomos.tsv:', isbn)
        if ya[0] != eid:
            c.execute('UPDATE edition SET id=? WHERE id=?', (eid, ya[0]))
            for t in ('issue_edition', 'isbn'): c.execute(f'UPDATE {t} SET edition_id=? WHERE edition_id=?', (eid, ya[0]))
        continue
    inside = []
    for tramo in nums.split(','):
        sid, a, b = re.match(r'(.+?):(?:(\d+)-(\d+))?$', tramo).groups()
        inside += [f'{sid}#{n}' for n in range(int(a), int(b) + 1)] if a else [f'{sid}#']
    if any(i not in issues for i in inside): sys.exit(f'tomos.tsv: números desconocidos en {eid}')
    mes, y = date.split()
    c.execute('INSERT INTO edition VALUES(?,?,?,?,?,?,?,?,?,?,?,?)', (eid, f'{line} nº {num}', title, line_of(line), 1, 'Panini', date, url, num, key(f'{line} {num} {title} Panini'), int(y) * 100000 + (MESES.index(mes) + 1) * 1000 + int(num), cover(inside[0])))
    c.executemany('INSERT INTO issue_edition VALUES(?,?,?)', [(i, eid, 1) for i in inside])
    c.execute('INSERT INTO isbn VALUES(?,?)', (isbn, eid))
ids = [e[0] for e in EV]
# Textos en inglés: todo lo que la app cuenta en español tiene que estar también aquí.
EN = dict(l.rstrip('\n').split('\t') for l in open(HERE + '/en/eventos.tsv', encoding='utf8'))
if set(EN) != set(ids): sys.exit(f'en/eventos.tsv no casa con los eventos: {set(EN) ^ set(ids)}')
c.executemany('INSERT INTO event VALUES(?,?,?,?,?,?,?,?,?,?)', [(*e, ids[i - 1] if i else None, ids[i + 1] if i + 1 < len(ids) else None, EN[e[0]]) for i, e in enumerate(EV)])
c.executemany('INSERT INTO event_item VALUES(?,?,?,?,?)', ITEMS)
for n, l in enumerate(open(HERE + '/etapas.tsv', encoding='utf8')):
    if l.startswith('#') or not l.strip(): continue
    first, *txt = l.rstrip('\n').split('\t')
    if first not in ids or len(txt) != 4: sys.exit(f'etapas.tsv: línea errónea «{l.strip()}»')
    c.execute('INSERT INTO stage VALUES(?,?,?,?,?,?)', (first, ids.index(first), *txt))
CTX = [l for l in open(HERE + '/contexto.tsv', encoding='utf8') if l.strip() and not l.startswith('#')]
WHY = open(HERE + '/en/contexto.txt', encoding='utf8').read().splitlines()
if len(CTX) != len(WHY): sys.exit(f'en/contexto.txt: {len(WHY)} líneas para {len(CTX)} motivos')
for n, l in enumerate(CTX):
    ev, must, target, why = l.rstrip('\n').split('\t')
    es = target in ids
    if ev not in ids or not es and target not in issues or es and ids.index(target) >= ids.index(ev): sys.exit(f'contexto.tsv: referencia errónea en «{l.strip()}»')
    c.execute('INSERT INTO context VALUES(?,?,?,?,?,?,?)', (ev, n, int(must == 'S'), target if es else None, None if es else target, why, WHY[n]))
# Sinopsis breves y sin destripes, redactadas para la app: «id<TAB>texto».
SIN = dict(l.rstrip('\n').split('\t', 1) for l in open(HERE + '/sinopsis.tsv', encoding='utf8') if '\t' in l)
mal = [i for i in SIN if i not in issues]
if mal: sys.exit(f'sinopsis.tsv: números desconocidos {mal}')
SIN_EN = {}
for l in open(HERE + '/en/sinopsis.txt', encoding='utf8'):
    if l[0] == '@': sid = l[1:].strip()
    else: num, t = l.rstrip('\n').split(' ', 1); SIN_EN[f"{sid}#{num.replace('-', '')}"] = t
if set(SIN_EN) != set(SIN): sys.exit(f'en/sinopsis.txt no casa con sinopsis.tsv: {set(SIN_EN) ^ set(SIN)}')
c.executemany('INSERT INTO synopsis VALUES(?,?,?)', [(i, t, SIN_EN[i]) for i, t in SIN.items()])
c.executescript('CREATE INDEX i1 ON issue(series_id); CREATE INDEX i2 ON issue_edition(edition_id); CREATE INDEX i3 ON event_item(issue_id); CREATE INDEX i4 ON issue(number); CREATE INDEX i5 ON credit(author_id); CREATE INDEX i6 ON issue(ym); CREATE INDEX i7 ON edition(sort);')
c.commit(); c.execute('VACUUM'); c.close()
open(ASSETS + '/catalog.version', 'w').write(hashlib.sha1(open(db, 'rb').read()).hexdigest()[:12] + f'\n{int(time.time() // 60)}\n')
print(len(series), 'series', len(issues), 'números', sum(1 for i in issues.values() if i[2]), 'con fecha', len(EDS), 'ediciones', sum(e[4] for e in EDS.values()), 'tomos', len(ITEMS), 'pasos', sum(1 for i in ITEMS if i[2]), 'enlazados', os.path.getsize(db) // 1024, 'KB')
if '-v' in sys.argv:
    for u in unmatched: print(*u, sep=' | ')
