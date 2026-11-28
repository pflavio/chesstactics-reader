"""Install the signed APK on a fresh Android emulator and exercise offline reading."""
import re
import struct
import subprocess
import sys
from pathlib import Path
import time
import xml.etree.ElementTree as ET

PACKAGE='org.pflavio.chesstactics'
COMPONENT=PACKAGE+'/.ReaderActivity'
INTRO='https://www.chesstactics.org/introductory-matters/a-short-guide-to-the-site/in-brief/1_1_1_1.html'
BOARD='https://www.chesstactics.org/the-double-attack/the-knight-fork/seeing-potential-forks/2_1_2_1.html'

def adb(*args):
    return subprocess.check_output(['adb',*args],timeout=35)

def shell(*args):
    return adb('shell',*args).decode().strip()

def nodes():
    shell('uiautomator','dump','/sdcard/reader-test.xml')
    data=adb('exec-out','cat','/sdcard/reader-test.xml')
    return list(ET.fromstring(data).iter('node'))

def wait_text(text, exact=False, tap=False):
    until=time.monotonic()+35
    labels=[]
    while time.monotonic()<until:
        try:
            entries=nodes()
            labels=[n.get('text') or n.get('content-desc','') for n in entries]
            for n,s in zip(entries,labels):
                visible=' '.join(s.casefold().split())
                wanted=' '.join(text.casefold().split())
                if (visible==wanted if exact else wanted in visible) and n.get('bounds'):
                    if tap:
                        x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
                        if x2<=x1 or y2<=y1: continue
                        shell('input','tap',str((x1+x2)//2),str((y1+y2)//2))
                    return s
        except (ET.ParseError,subprocess.SubprocessError):
            pass
        time.sleep(.4)
    raise AssertionError(f'Could not find {text!r}. Visible labels: {str(labels)[:1400]}')

def tap(text,exact=True):
    return wait_text(text,exact,tap=True)

def share(url):
    shell('am','start','-W','-n',COMPONENT,'-a','android.intent.action.SEND','-t','text/plain','--es','android.intent.extra.TEXT',url)

def screen_content():
    raw=adb('exec-out','screencap')
    width,height,fmt=struct.unpack_from('<III',raw)
    assert fmt in (1,2)
    pixels=raw[-width*height*4:]
    # Sample only the reading area, leaving out clock, toolbars and system gestures.
    return b''.join(pixels[(y*width+width//8)*4:(y*width+width*7//8)*4:8]
                    for y in range(height//4,height*2//3,4))

def still_screen():
    previous=screen_content()
    for _ in range(24):
        time.sleep(.2)
        current=screen_content()
        if current==previous: return current
        previous=current
    raise AssertionError('Reading area did not settle.')

def main():
    shell('setprop','log.tag.ReaderPosition','DEBUG')
    shell('svc','wifi','disable'); shell('svc','data','disable')
    adb('install','-r',sys.argv[1])
    shell('wm','size','720x1280'); shell('wm','density','280')
    shell('am','start','-W','-n',COMPONENT)
    wait_text('Browse contents')
    tap('Contents')
    tap('Introductory Matters',False)
    tap('A Short Guide to the Site',False)
    tap('In Brief',False)
    tap('Read from the beginning')
    wait_text('1 / 1',True)
    print('First launch and chapter navigation passed offline.',flush=True)

    share(BOARD)
    wait_text('1 / 3',True)
    wait_text('White to move')
    # A missing original would leave mostly black pixels throughout the reading area.
    assert sum(v>90 for v in screen_content())>2200, 'Expected the rendered chessboard.'
    tap('Next  ›'); wait_text('2 / 3',True)
    tap('‹  Prev'); wait_text('1 / 3',True)
    tap('More'); tap('Bookmark this position')
    tap('Search')
    shell('input','text','fork')
    matches=wait_text('matching positions')
    assert int(matches.split()[0])>100,matches
    tap('Close')
    print('Shared URL, original diagram, both navigation directions, bookmark and whole-book search passed.',flush=True)

    share(INTRO)
    wait_text('1 / 1',True)
    time.sleep(.5)
    top=screen_content()
    shell('input','swipe','360','920','360','500','400')
    time.sleep(.8)
    scrolled=still_screen()
    Path('before-relaunch.png').write_bytes(adb('exec-out','screencap','-p'))
    assert scrolled!=top,'The test did not scroll the lesson.'
    shell('input','keyevent','KEYCODE_HOME')
    shell('am','force-stop',PACKAGE)
    shell('am','start','-W','-n',COMPONENT)
    wait_text('1 / 1',True)
    for _ in range(15):
        restored=screen_content()
        difference=sum(a!=b for a,b in zip(scrolled,restored))/len(scrolled)
        if difference<.01: break
        time.sleep(.35)
    else:
        Path('after-relaunch.png').write_bytes(adb('exec-out','screencap','-p'))
        print(shell('logcat','-d','-s','ReaderPosition:D'),flush=True)
        print('Matches original top:',restored==top,flush=True)
        raise AssertionError(f'Scroll position did not restore ({difference:.1%} samples differ).')
    tap('More'); tap('Bookmarks'); tap('2.1.2.1',False)
    wait_text('1 / 3',True)
    tap('More'); tap('About and attribution'); wait_text('Ward Farnsworth')
    tap('Offline license',False); wait_text('Attribution and license')
    print('Last URL, scroll recovery, persistent bookmark and offline license passed.',flush=True)

if __name__=='__main__': main()
