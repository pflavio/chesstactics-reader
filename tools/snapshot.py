"""Export reviewed source chapters as archives and assemble APK assets without network access."""
import hashlib
import io
import json
import re
import shutil
import sqlite3
import sys
import zipfile
from pathlib import Path

BASE=Path(__file__).resolve().parent.parent
BOOK=BASE/'book'
ASSETS=BASE/'app/build/generated/bookAssets'
LICENSE='CC BY-NC-ND 2.5 · https://creativecommons.org/licenses/by-nc-nd/2.5/'
CREDIT='Ward Farnsworth · Predator at the Chessboard · https://www.chesstactics.org/'
PG_SCHEMA='CREATE TABLE page(url TEXT PRIMARY KEY, topic TEXT, num INTEGER, total INTEGER, title TEXT, plain TEXT, original BLOB, prev TEXT, next TEXT)'
TP_SCHEMA='CREATE TABLE topic(url TEXT PRIMARY KEY, part TEXT, chapter TEXT, title TEXT)'

def write_archive(path, files):
    # Stable dates and entry order make changes to original pages reviewable between editions.
    with zipfile.ZipFile(path,'w') as out:
        for name,data in sorted(files.items()):
            item=zipfile.ZipInfo(name,date_time=(2007,1,1,0,0,0))
            item.compress_type=zipfile.ZIP_DEFLATED
            out.writestr(item,data,compresslevel=9)

def export(db_path):
    from lxml import html
    from urllib.parse import urljoin
    db=sqlite3.connect(db_path)
    BOOK.mkdir(exist_ok=True)
    topics=db.execute('SELECT * FROM topic ORDER BY rowid').fetchall()
    chapters={}
    for t in topics:
        nums=re.search(r'/(\d+)_(\d+)_\d+_1\.html$',t[0]).groups()
        chapters.setdefault('-'.join(n.zfill(2) for n in nums),[]).append(t)
    for chapter, topics in chapters.items():
        files={}; records=[]; figures={}
        for t in topics:
            key='.'.join(re.search(r'/(\d+)_(\d+)_(\d+)_1\.html$',t[0]).groups())
            for u,k,num,total,title,plain,raw,prev,nxt in db.execute('SELECT * FROM page WHERE topic=? ORDER BY num',(key,)):
                name=f'pages/{k}.{num}.html'
                files[name]=raw
                records.append([u,k,num,total,title,plain,name,prev,nxt])
                root=html.fromstring(raw)
                for src in root.xpath('//img/@src'):
                    source=urljoin(u,src)
                    row=db.execute('SELECT name,data FROM image WHERE url=?',(source,)).fetchone()
                    if row and source not in figures:
                        figures[source]=row[0]
                        files['figures/'+row[0]]=row[1]
        manifest=dict(attribution=CREDIT,license=LICENSE,topics=topics,pages=records,images=figures)
        files['catalog.json']=json.dumps(manifest,ensure_ascii=False,separators=(',',':')).encode()
        files['NOTICE.txt']=(CREDIT+'\n'+LICENSE+'\nOriginal page and diagram bytes are preserved.\n').encode()
        write_archive(BOOK/(chapter+'.zip'),files)

def assemble():
    ASSETS.mkdir(parents=True,exist_ok=True)
    db_path=ASSETS/'book.db'
    temp=db_path.with_suffix('.partial')
    temp.unlink(missing_ok=True)
    db=sqlite3.connect(temp)
    db.execute(TP_SCHEMA); db.execute(PG_SCHEMA); db.execute('CREATE INDEX page_topic ON page(topic,num)')
    media=ASSETS/'media'; media.mkdir(exist_ok=True)
    figures=set()
    ledger=json.loads((BOOK/'snapshot.json').read_text())
    for name,checksum in sorted(ledger['archives'].items()):
        path=BOOK/name
        if hashlib.sha256(path.read_bytes()).hexdigest()!=checksum:
            raise ValueError(f'Archive checksum mismatch: {name}')
        with zipfile.ZipFile(path) as archive:
            m=json.loads(archive.read('catalog.json'))
            assert m['attribution']==CREDIT and m['license']==LICENSE
            db.executemany('INSERT INTO topic VALUES (?,?,?,?)',m['topics'])
            for row in m['pages']:
                row[6]=archive.read(row[6])
                db.execute('INSERT INTO page VALUES (?,?,?,?,?,?,?,?,?)',row)
            for image in m['images'].values():
                if not re.fullmatch(r'[0-9a-f]{64}\.(svg|png|gif|jpe?g|webp)',image):
                    raise ValueError('Unexpected diagram filename')
                if image not in figures:
                    (media/image).write_bytes(archive.read('figures/'+image)); figures.add(image)
    db.commit()
    counts=[db.execute('SELECT count(*) FROM '+t).fetchone()[0] for t in ('topic','page')]+[len(figures)]
    assert counts==ledger['counts'] and db.execute('PRAGMA integrity_check').fetchone()==('ok',)
    db.close(); temp.replace(db_path)
    (ASSETS/'edition.txt').write_text(hashlib.sha256((BOOK/'snapshot.json').read_bytes()).hexdigest()+'\n')
    print(f'Offline book verified: {counts[0]} topics, {counts[1]} pages, {counts[2]} original images.')

if __name__=='__main__':
    if len(sys.argv)==3 and sys.argv[1]=='export':
        source=sys.argv[2]
        export(source)
        with sqlite3.connect(source) as db:
            counts=[db.execute('SELECT count(*) FROM '+t).fetchone()[0] for t in ('topic','page','image')]
        hashes={p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in sorted(BOOK.glob('*.zip'))}
        (BOOK/'snapshot.json').write_text(json.dumps(dict(attribution=CREDIT,license=LICENSE,counts=counts,archives=hashes),indent=2)+'\n')
    else:
        assemble()
