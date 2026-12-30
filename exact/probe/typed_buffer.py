"""Why a typed letter was missing from the saved file, and that the key 0 brings it back.

Word keeps typed letters in a buffer of its own while other events wait (SwEditWin::KeyInput asks Application::AnyInput).
On Linux AnyInput says no for the keyboard, on Android it says yes whenever anything waits. The option `android` patches
it to say yes always; `flush` sends the key 0 before everything that is not a letter, as OpenDocument.flushTyped does.

    SAL_USE_VCLPLUGIN=svp python3 typed_buffer.py [android] [flush]

Each case runs 20 times and prints what was in the saved file and how often. Needs gate/text.docx (gate_docs.py).
"""
import ctypes
import json
import re
import shutil
import sys
import zipfile
from collections import Counter

from lok import *

TRIES = 20
MIME = 'text/plain;charset=utf-8'
flush = 'flush' in sys.argv
SIG.update({'paintPartTile': (None, [V, I, I, I, I, I, I, I, I])})
office = start()
office.setOptionalFeatures(7)

if 'android' in sys.argv:
    library = C.CDLL(P + '/libmergedlo.so')
    address = C.cast(library['_ZN11Application8AnyInputE13VclInputFlags'], V).value
    libc.mprotect.argtypes = [V, C.c_size_t, I]
    assert libc.mprotect(address & ~4095, 8192, 7) == 0
    C.memmove(address, b'\xb8\x01\x00\x00\x00\xc3', 6)  # x86-64: mov eax, 1; ret

work = '/tmp/typed%d.docx' % os.getpid()
shutil.copy('gate/text.docx', work)
doc = Doc(office, work, 'Language=ru-RU')
doc.settle(0.3, 4)
pixels = C.create_string_buffer(256 * 256 * 4)
doc.paintPartTile(C.cast(pixels, V), 0, 0, 256, 256, 0, 0, 12240, 17309)


def fence(times=1):
    for _ in range(times):
        since = time.time()
        doc.postUnoCommand('.uno:ModifiedStatus', None, True)
        doc.wait([16], since, 3, lambda answer: 'ModifiedStatus' in answer)


def type_(text):
    doc.type(text)
    if flush:
        doc.key(0)


def compose(text):
    doc.postWindowExtTextInputEvent(0, 0, text)
    doc.postWindowExtTextInputEvent(0, 2, '')


def paste(text):
    fence()
    data = text.encode()
    doc.paste(MIME, data, len(data))


def delete_before():
    fence()
    doc.removeTextContext(0, 1, 0)


def command(name):
    fence()
    doc.postUnoCommand('.uno:' + name, None, True)
    fence()


def saved():
    file = work + '.saved.docx'
    doc.saveAs('file://' + file, 'docx', '')
    xml = zipfile.ZipFile(file).read('word/document.xml').decode()
    return re.sub('<[^>]*>', '', xml.replace('</w:p>', '\n')).rstrip('\n')


CASES = {
    'type': ('абв', lambda: type_('абв')),
    'type, paste': ('абвг', lambda: (type_('аб'), paste('вг'))),
    'type, compose': ('абвг', lambda: (type_('аб'), compose('вг'))),
    'type, delete before': ('аб', lambda: (type_('абв'), delete_before())),
    'type, Bold, type': ('абв', lambda: (type_('аб'), command('Bold'), type_('в'))),
    'type, there and back, type': (
        'абв', lambda: (type_('аб'), command('GoToStartOfDoc'), command('GoToEndOfDoc'), type_('в'))),
}

for name, (expected, steps) in CASES.items():
    found = Counter()
    for attempt in range(TRIES):
        command('GoToEndOfDoc')
        doc.key(1280)
        fence(2)
        compose('%d:' % attempt)
        fence()
        steps()
        fence()
        found[saved().split('\n')[-1].split(':')[-1]] += 1
    wrong = TRIES - found[expected]
    print('%s: wrong %d of %d, expected %s, saved %s' % (name, wrong, TRIES, expected, dict(found)), flush=True)

if flush:
    def undo_steps():
        return len(json.loads(doc.getCommandValues('.uno:Undo'))['actions'] or [])

    fence(3)
    steps, text = undo_steps(), saved()
    for _ in range(5):
        doc.key(0)
        fence(2)
    print('the key 0 alone: undo steps +%d, text changed: %s' % (undo_steps() - steps, saved() != text))
os._exit(0)
