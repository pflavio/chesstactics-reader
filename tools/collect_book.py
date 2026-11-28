"""Build an offline snapshot from the author's licensed pages, preserving source bytes."""
import concurrent.futures
import hashlib
import json
import re
import sqlite3
import sys
import threading
import time
from pathlib import Path
from urllib.parse import urljoin, urlsplit

import requests
from lxml import etree, html

HOME = 'https://www.chesstactics.org/'
LICENSE = 'creativecommons.org/licenses/by-nc-nd/2.5/'
POSITION = re.compile(r'/(\d+)_(\d+)_(\d+)_(\d+)\.html$')
LOCAL = threading.local()
CACHE = Path('build/book-cache')
CACHE.mkdir(parents=True, exist_ok=True)

def fetch(url):
    parsed = urlsplit(url)
    if parsed.scheme != 'https' or parsed.netloc not in ('www.chesstactics.org', 'chesstactics.org'):
        raise ValueError(f'Unexpected source {url}')
    key = CACHE / hashlib.sha256(url.encode()).hexdigest()
    if key.exists():
        return key.read_bytes()
    if not hasattr(LOCAL, 'session'):
        LOCAL.session = requests.Session()
        LOCAL.session.headers['User-Agent'] = 'ChessTacticsReader/1.0 (noncommercial offline edition)'
    for attempt in range(4):
        try:
            response = LOCAL.session.get(url, timeout=(12, 35), allow_redirects=False)
            if response.is_redirect:
                raise ValueError(f'Unexpected redirect at {url}: {response.headers.get("Location")}')
            response.raise_for_status()
            if not response.content or len(response.content) > 8_000_000:
                raise ValueError(f'Unexpected size at {url}')
            tmp = key.with_suffix(f'.{threading.get_ident()}.part')
            tmp.write_bytes(response.content)
            tmp.replace(key)
            time.sleep(.12)
            return response.content
        except requests.RequestException:
            if attempt == 3:
                raise
            time.sleep(2 ** attempt)

def classes(cls):
    return f'contains(concat(" ",normalize-space(@class)," ")," {cls} ")'

def text(node):
    return ' '.join(node.text_content().split())

def doc(raw):
    # The live site declares UTF-8 using an HTML5 meta charset.
    return html.fromstring(raw, parser=html.HTMLParser(encoding='utf-8'))

def ident(url):
    m = POSITION.search(urlsplit(url).path)
    if not m:
        return ''
    return '.'.join(m.groups())

def get_topics(raw):
    root = doc(raw)
    topics = []
    for part in root.xpath('//*[' + classes('toc') + ']//*[' + classes('chapter') + ']'):
        heading, = part.xpath('./*[' + classes('header') + ']')
        part_name = ' '.join(text(child) for child in heading)
        for chap in part.xpath('./*[' + classes('section') + ']'):
            num, = chap.xpath('./span')
            title, = chap.xpath('./a[not(' + classes('expander') + ')]')
            for link in chap.xpath('.//*[' + classes('subsection') + ']/a'):
                url = urljoin(HOME, link.get('href'))
                topics.append((url, part_name, text(num)+' '+text(title), text(link)))
    if len(topics) < 190 or len({t[0] for t in topics}) != len(topics):
        raise ValueError(f'Incomplete source contents: {len(topics)} topics')
    return topics

def nav(root, direction, url):
    links = root.xpath('//*[' + classes('navigation') + ']/a['+classes(direction)+']/@href')
    target = urljoin(url, links[0]) if links else ''
    return target if ident(target) else ''

ARCHIVE = 'https://raw.githubusercontent.com/nathanj/predator-epub/07491ef01f8d1ab70398e925af04d1e4d45eeff6/www.chesstactics.org'
# Two source URLs return 404. A third page requests a missing SVG; the older
# original page has identical prose and points to the author's available GIF.
ARCHIVED_IDS = {'2.3.7.2','4.5.12.2','6.2.1.1'}

def original_page(url):
    if ident(url) not in ARCHIVED_IDS:
        return fetch(url)
    mirror=ARCHIVE+urlsplit(url).path
    cache=CACHE/hashlib.sha256(mirror.encode()).hexdigest()
    if not cache.exists():
        response=requests.get(mirror,timeout=25)
        response.raise_for_status()
        cache.write_bytes(response.content)
    return cache.read_bytes()

def collect(topic):
    start, _, _, title = topic
    topic_id = ident(start).rsplit('.',1)[0]
    url = start
    pages = []
    images = {}
    while True:
        raw = original_page(url)
        root = doc(raw)
        licenses = [urlsplit(x) for x in root.xpath('//a['+
            'contains(concat(" ",normalize-space(@rel)," ")," license ")'+']/@href')]
        if not any(u.netloc + u.path == LICENSE for u in licenses):
            raise ValueError(f'Missing CC BY-NC-ND 2.5 notice: {url}')
        navigation, = root.xpath('//*['+classes('navigation')+']/span')
        number, total = map(int, re.fullmatch(r'(\d+)\s+of\s+(\d+)',text(navigation)).groups())
        if number != len(pages)+1 or not (number<=total<=1000) or ident(url)!=f'{topic_id}.{number}':
            raise ValueError(f'Discontinuous numbering at {url}')
        prose, = root.xpath('//*['+classes('tactics')+' and '+classes('text')+']')
        figures = root.xpath('//*['+classes('tactics')+' and '+classes('figure')+']')
        for elem in [prose, *figures]:
            for src in elem.xpath('.//img/@src'):
                asset = urljoin(url, src)
                if asset in images:
                    continue
                path = urlsplit(asset).path
                if not path.startswith(('/gfx/','/img/')):
                    raise ValueError(f'Unexpected inline image at {url}: {src}')
                data = fetch(asset)
                ext = path.rsplit('.',1)[-1].lower()
                if ext=='svg':
                    svg=etree.fromstring(data,parser=etree.XMLParser(resolve_entities=False,no_network=True))
                    if etree.QName(svg).localname!='svg':
                        raise ValueError(f'Invalid diagram: {asset}')
                elif not (data.startswith((b'GIF8',bytes.fromhex('89504e47'),bytes.fromhex('ffd8ff'),b'RIFF'))):
                    raise ValueError(f'Invalid image: {asset}')
                images[asset]=(hashlib.sha256(asset.encode()).hexdigest()+'.'+ext, data)
        prev, nxt=nav(root,'previous',url),nav(root,'next',url)
        pages.append((url,topic_id,number,total,title,text(prose),raw,prev,nxt))
        if number==total:
            return pages,images
        url=nxt

def main():
    path=Path(sys.argv[1])
    path.parent.mkdir(parents=True,exist_ok=True)
    staging=path.with_suffix('.partial')
    staging.unlink(missing_ok=True)
    db=sqlite3.connect(staging)
    db.executescript("""
        CREATE TABLE topic(url TEXT PRIMARY KEY, part TEXT, chapter TEXT, title TEXT);
        CREATE TABLE page(url TEXT PRIMARY KEY, topic TEXT, num INTEGER, total INTEGER, title TEXT, plain TEXT, original BLOB, prev TEXT, next TEXT);
        CREATE TABLE image(url TEXT PRIMARY KEY, name TEXT UNIQUE, data BLOB);
        CREATE INDEX page_topic ON page(topic,num);
    """)
    topics=get_topics(fetch(HOME))
    db.executemany('INSERT INTO topic VALUES (?,?,?,?)',topics)
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
        pending={pool.submit(collect,t):t for t in topics}
        for idx,future in enumerate(concurrent.futures.as_completed(pending),1):
            pages,images=future.result()
            db.executemany('INSERT INTO page VALUES (?,?,?,?,?,?,?,?,?)',pages)
            db.executemany('INSERT OR IGNORE INTO image VALUES (?,?,?)',((u,*entry) for u,entry in images.items()))
            if idx % 10 == 0:
                print(f'{idx}/{len(topics)} topics verified',flush=True)
    # Check all source navigation edges resolve locally; the ends may link to contents.
    missing=db.execute("SELECT url FROM page WHERE (prev!='' AND prev NOT IN(SELECT url FROM page)) OR (next!='' AND next NOT IN(SELECT url FROM page))").fetchall()
    if missing:
        raise ValueError(f'Unresolved source navigation: {missing[:5]}')
    counts={t:db.execute(f'SELECT count(*) FROM {t}').fetchone()[0] for t in ('topic','page','image')}
    if counts['page'] < 1000 or counts['image'] < 900:
        raise ValueError(f'Library unexpectedly small: {counts}')
    db.commit()
    assert db.execute('PRAGMA integrity_check').fetchone()==('ok',)
    db.close()
    staging.replace(path)
    print('Verified offline book: '+json.dumps(counts),flush=True)

if __name__=='__main__':
    main()
