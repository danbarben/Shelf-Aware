#!/usr/bin/env python3
"""Compara un catálogo nuevo con el que ya usa la gente y se niega si ha perdido algo.

Uso: check_catalog.py ANTERIOR.db NUEVO.db
Escribe un resumen en Markdown. Sale con error si el nuevo no se debe publicar.
"""
import sqlite3, sys

old, new = (sqlite3.connect(f'file:{p}?mode=ro', uri=True) for p in sys.argv[1:3])
bad = []
one = lambda db, sql: db.execute(sql).fetchone()[0]
ids = lambda db, t: {r[0] for r in db.execute(f'SELECT id FROM {t}')}

if one(new, 'PRAGMA integrity_check') != 'ok': bad.append('el archivo está dañado')
shape = lambda db: {(t, r[1]) for (t,) in db.execute("SELECT name FROM sqlite_master WHERE type='table'") if t != 'wiki' for r in db.execute(f'PRAGMA table_info({t})')}
if shape(old) - shape(new): bad.append(f'faltan columnas: {sorted(shape(old) - shape(new))}')

print('| | Antes | Ahora |\n|---|---:|---:|')
for name, sql in {
    'Series': 'SELECT COUNT(*) FROM series', 'Números USA': 'SELECT COUNT(*) FROM issue', 'Números con fecha': 'SELECT COUNT(*) FROM issue WHERE ym>0',
    'Ediciones españolas': 'SELECT COUNT(*) FROM edition', 'Tomos': 'SELECT COUNT(*) FROM edition WHERE book=1', 'Correspondencias': 'SELECT COUNT(*) FROM issue_edition',
    'Códigos de barras': 'SELECT COUNT(*) FROM isbn', 'Eventos': 'SELECT COUNT(*) FROM event', 'Lecturas enlazadas': 'SELECT COUNT(*) FROM event_item WHERE issue_id IS NOT NULL',
    'Sinopsis': 'SELECT COUNT(*) FROM synopsis', 'Autores': 'SELECT COUNT(*) FROM author', 'Números con autor': 'SELECT COUNT(DISTINCT issue_id) FROM credit',
}.items():
    a, b = one(old, sql) if {'author', 'credit'}.isdisjoint(sql.split()) or ('author', 'id') in shape(old) else 0, one(new, sql)
    print(f'| {name} | {a} | {b} |')
    if b < a * .99: bad.append(f'{name}: baja de {a} a {b}')

# Lo leído y la colección se guardan por id: si un id desaparece, alguien lo pierde.
for t, what in (('issue', 'números'), ('edition', 'ediciones'), ('event', 'eventos')):
    gone, limit = sorted(ids(old, t) - ids(new, t)), 0 if t == 'event' else 25
    if gone: print(f'\nDesaparecen {len(gone)} {what}: {", ".join(gone[:40])}')
    if len(gone) > limit: bad.append(f'desaparecen {len(gone)} {what}')
fresh = ids(new, 'edition') - ids(old, 'edition')
books = [r for r in new.execute('SELECT id,name,title,date FROM edition WHERE book=1 ORDER BY sort DESC') if r[0] in fresh]
if books: print(f'\n**Tomos nuevos: {len(books)}**\n')
for _, name, title, date in books[:40]: print('- ' + ', '.join(x for x in (name, title, date) if x))

if bad: print('\n**No se publica:**\n' + '\n'.join('- ' + b for b in bad)); sys.exit(1)
