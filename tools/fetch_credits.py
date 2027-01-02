#!/usr/bin/env python3
"""Pide a Marvel Database (textos CC BY-SA) el guionista, el dibujante y la fecha de portada de cada número USA.

Uso: fetch_credits.py CATALOGO.db SALIDA.tsv [--todo]

Lo ya sabido, en creditos.tsv o en SALIDA.tsv, no se vuelve a pedir. Sin --todo solo se buscan las series de los últimos
tres años: las antiguas que no aparecieron la primera vez no van a aparecer.
Cada línea de la salida: id, AAAAMM, guionistas, dibujantes (separados por «;»).
"""
import datetime, html, json, os, re, sqlite3, sys, time, urllib.parse, urllib.request

DB, OUT = sys.argv[1:3]
HERE = os.path.dirname(os.path.abspath(__file__))
MONTHS = 'January February March April May June July August September October November December'.split()
YEAR = datetime.date.today().year


def pages(titles):
    form = dict(action='query', format='json', formatversion=2, prop='revisions', rvprop='content', rvslots='main', redirects=1, titles='|'.join(titles))
    for wait in (5, 30, 0):
        try:
            ask = urllib.request.Request('https://marvel.fandom.com/api.php', urllib.parse.urlencode(form).encode(), {'User-Agent': 'ShelfAware-catalog/1.0'})
            with urllib.request.urlopen(ask, timeout=60) as r: q = json.load(r)['query']
            break
        except (OSError, ValueError, KeyError) as e:
            if not wait: sys.exit(f'Marvel Database no responde: {e}')
            time.sleep(wait)
    moved = {x['from']: x['to'] for k in ('normalized', 'redirects') for x in q.get(k, [])}
    found = {p['title']: p['revisions'][0]['slots']['main'].get('content', '') for p in q.get('pages', []) if 'revisions' in p}
    out = {}
    for t in titles:
        to = t
        for _ in range(3): to = moved.get(to, to)
        if to in found: out[t] = found[to]
    return out


def clean(s):
    s = re.sub(r'(?s)<ref[^>/]*/>|<ref.*?</ref>|<!--.*?-->|<[^>]+>|\{\{.*?\}\}', '', s)
    s = re.sub(r'\([^()]*\)', '', s) if '[[' not in s else s
    s = re.sub(r'\[\[(?:[^\]|]*\|)?([^\]]*)\]\]', r'\1', s)
    return re.sub(r'\s+', ' ', html.unescape(s)).strip(" '\t;,")


def fields(text):
    return {m[1]: clean(m[2]) for m in re.finditer(r'(?m)^\|\s*((?:Writer|Penciler|Inker)\d+_\d+|Month|Year)\s*=[ \t]*(.*)$', text)}


def people(f, role):
    names = [v for k, v in sorted(f.items(), key=lambda x: [int(n) for n in re.findall(r'\d+', x[0])]) if k.startswith(role)]
    return list(dict.fromkeys(n for n in names if 2 < len(n) < 60 and not re.search(r'uncredited|unknown|various|\?', n, re.I)))


def titles(title):
    """Cómo puede llamarse allí la serie."""
    t = re.sub(r'(?<=[a-z]) The(?= )', ' the', re.sub(r'^(The|A) ', '', title))
    plain = re.sub(r':? the ', ' ', t, flags=re.I)
    out = [t, re.sub(r'^(Mighty|Invincible|Incredible|Uncanny) ', '', t), 'Star Wars: ' + t, t.replace(': ', ' '), plain.replace(': ', ' '), t.replace('-', ' '),
           t.replace(' & ', ' and '), t.replace(' and ', ' & '), t.replace(' Annual', '') + ' Annual' if 'Annual' in t else t]
    if t.startswith('X-Men '): out.append(t.replace('X-Men ', 'X-Men: ', 1))
    if t.startswith('Spectacular Spider-Man'): out.append('Peter Parker, The ' + t)
    return list(dict.fromkeys(x for x in out if not re.search(r'[|#\[\]{}<>]', x)))


def expected(series, number):
    """Entre qué fechas (en años) pudo salir, o nulo si no hay de dónde deducirlo."""
    year, dated = series['year'], series['dated']
    n = float(number) if re.fullmatch(r'\d+(\.\d+)?', number) else 1
    slow = 1.5 if 'Annual' in series['title'] else 1 / 6  # años por número, como mucho
    if dated:
        # Por el número con fecha más cercano.
        m, ym = min(dated, key=lambda d: abs(d[0] - n))
        y, gap = ym // 100 + ym % 100 / 12, n - m
        return (y + gap / 24 - .5, y + gap * slow + .8) if gap >= 0 else (y + gap * slow - .8, y + gap / 24 + .5)
    return (year - 1, year + 3 + n * max(slow, 1 / 9)) if year > 0 else None


def fits(f, series, number, ym):
    """Fecha de portada de la página si es la de este número; 0 si no."""
    if not f.get('Year', '').isdigit(): return 0
    y, m = int(f['Year']), MONTHS.index(f['Month']) + 1 if f.get('Month') in MONTHS else 0
    span = expected(series, number)
    if ym: ok = abs(y * 12 + (m or 6) - (ym // 100 * 12 + ym % 100)) <= 3
    else: ok = span is not None and span[0] <= y + (m or 6) / 12 <= span[1]
    return y * 100 + m if ok else 0


known = {l.split('\t', 1)[0] for p in (HERE + '/creditos.tsv', OUT) if os.path.exists(p) for l in open(p, encoding='utf8')}
series, todo = {}, {}
for i, sid, title, vol, year, number, ym in sqlite3.connect(DB).execute('SELECT i.id,s.id,s.title,s.vol,s.year,i.number,i.ym FROM issue i JOIN series s ON s.id=i.series_id ORDER BY s.id,i.pos'):
    x = series.setdefault(sid, dict(title=title, vol=max(vol, 1), year=year, dated=[]))
    if ym and re.fullmatch(r'\d+', number): x['dated'].append((int(number), ym))
    if i not in known and ('--todo' in sys.argv or year >= YEAR - 3 or ym >= (YEAR - 2) * 100): todo[i] = (sid, number, ym)
print(len(todo), 'números por buscar', flush=True)


def when(text, sid, number, ym):
    return fits(fields(text), series[sid], number, ym)


def probe(wanted):
    """[wanted]: direcciones (serie, título, volumen) con los números que hay que mirar. Devuelve las páginas que existan."""
    names = list(dict.fromkeys(f'{t} Vol {v} {n}' for (_, t, v), l in wanted for _, n, _ in l))
    found = {}
    for k in range(0, len(names), 50):
        found.update({t: '\n'.join(re.findall(r'(?m)^\|\s*(?:Month|Year)\s*=.*$', x)) for t, x in pages(names[k:k + 50]).items()})
        time.sleep(.3)
    return found


left = {}
for i, (sid, number, ym) in todo.items(): left.setdefault(sid, []).append((i, number or '1', ym))
sample = {sid: [l[k] for k in sorted({0, len(l) // 2, len(l) - 1})] for sid, l in left.items()}


def score(home, found):
    """Cuántos de los números de muestra casan con esa serie de allí."""
    sid, t, v = home
    there = [found.get(f'{t} Vol {v} {n}') for _, n, _ in sample[sid]]
    if expected(series[sid], '1') is None and not any(ym for *_, ym in sample[sid]):
        # Sin ninguna fecha nuestra: tienen que existir todos y en orden.
        dates = [int(re.search(r'Year\s*=\s*(\d{4})', x)[1]) if x and re.search(r'Year\s*=\s*\d{4}', x) else 0 for x in there]
        return len(dates) if all(dates) and dates == sorted(dates) and v == series[sid]['vol'] else 0
    return sum(bool(x and when(x, sid, n, ym)) for x, (_, n, ym) in zip(there, sample[sid]))


# 1. La serie con el mismo título y volumen, si casan todos los números de muestra.
same = [((sid, titles(series[sid]['title'])[0], series[sid]['vol']), l) for sid, l in sample.items() if titles(series[sid]['title'])]
found = probe(same)
home = {h[0]: [h] for h, l in same if score(h, found) == len(l)}
print('series claras:', len(home), 'de', len(sample), flush=True)
# 2. Las demás: otros títulos y volúmenes, primero con un número y luego con todos los de muestra.
tries = []
for sid, l in sample.items():
    if sid in home: continue
    vol = series[sid]['vol']
    for t in titles(series[sid]['title']):
        for v in sorted(range(1, vol + 6), key=lambda v: abs(v - vol))[:9]:
            tries += [((sid, t, v), [x]) for x in {l[0], l[-1]}]
found = probe(tries)
alive = list(dict.fromkeys(h for h, l in tries if any(f'{h[1]} Vol {h[2]} {x[1]}' in found for x in l)))
found.update(probe([(h, sample[h[0]]) for h in alive]))
best = {}
for h in alive:
    n = score(h, found)
    if n: best.setdefault(h[0], []).append((-n, h))
for sid, l in best.items(): home[sid] = [h for _, h in sorted(l, key=lambda x: x[0])][:3]
# La mejor va dos veces: en la segunda ya hay fechas con las que situar los números que quedaron fuera.
home = {sid: [l[0], *l] for sid, l in home.items()}
print('series encontradas:', len(home), flush=True)
# 3. Los números. Los de la mejor serie fijan las fechas, y solo entran de otra los que encajen entre ellos.
got = 0
with open(OUT, 'a', encoding='utf8') as out:
    for turn in range(4):
        wanted = [(i, sid, n, ym, '{1} Vol {2} {0}'.format(n, *home[sid][turn][1:])) for sid, l in left.items() if len(home.get(sid, [])) > turn for i, n, ym in l if i in todo]
        dates = []
        for k in range(0, len(wanted), 50):
            part = wanted[k:k + 50]
            texts = pages(list(dict.fromkeys(p[4] for p in part)))
            for i, sid, n, ym, page in part:
                if page not in texts: continue
                f = fields(texts[page])
                free = expected(series[sid], n) is None and not ym and f.get('Year', '').isdigit()
                date = int(f['Year']) * 100 + (MONTHS.index(f['Month']) + 1 if f.get('Month') in MONTHS else 0) if free else fits(f, series[sid], n, ym)
                if not date: continue
                out.write('\t'.join([i, str(date), ';'.join(people(f, 'Writer')), ';'.join(people(f, 'Penciler') or people(f, 'Inker'))]) + '\n')
                if re.fullmatch(r'\d+', n) and date % 100: dates.append((sid, int(n), date))
                del todo[i]; got += 1
            out.flush(); time.sleep(.3)
        for sid, n, date in dates: series[sid]['dated'].append((n, date))
        print('vuelta', turn + 1, '-', got, 'números encontrados', flush=True)
