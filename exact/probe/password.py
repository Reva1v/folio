# Saving with a password, the way EditEngine asks for it: the filter option ",Password=<password>PASSWORDEND".
# The file must be encrypted, open with that password and not without it. Without the leading comma LibreOffice
# writes the file unprotected and says it succeeded. Needs `pip install msoffcrypto-tool` in the container.
import io, os, sys, zipfile
sys.path.insert(0, '/probe')
from lok import *
import docx, openpyxl, pptx, msoffcrypto

d = docx.Document(); d.add_paragraph('MARKERWORD'); d.save('/tmp/s.docx')
w = openpyxl.Workbook(); w.active['A1'] = 'MARKERWORD'; w.save('/tmp/s.xlsx')
p = pptx.Presentation(); s = p.slides.add_slide(p.slide_layouts[0]); s.shapes.title.text = 'MARKERWORD'
p.save('/tmp/s.pptx')
office = start()
SIG['setDocumentPassword'] = (None, [S, S])
office.setOptionalFeatures(1)
given = {'password': None, 'asked': 0}

def on_office(kind, payload, data):
    if kind in (20, 21):
        given['asked'] += 1
        office.setDocumentPassword((payload or b'').decode(), given['password'] if given['asked'] == 1 else None)

_callback = CB(on_office)
office.registerCallback(C.cast(_callback, V), None)

def opens(path, password):
    given['password'] = password; given['asked'] = 0
    opened = office.documentLoadWithOptions('file://' + path, '')
    if not opened: return False
    Obj(opened, DN).destroy()
    return True

def look(path, password):
    if not os.path.exists(path): return 'no file'
    raw = open(path, 'rb').read()
    if raw[:2] == b'PK': return 'NOT encrypted'
    try:
        f = msoffcrypto.OfficeFile(io.BytesIO(raw))
        out = io.BytesIO(); f.load_key(password=password); f.decrypt(out)
        z = zipfile.ZipFile(io.BytesIO(out.getvalue()))
        found = any(b'MARKERWORD' in z.read(n) for n in z.namelist() if n.endswith('.xml'))
        return 'encrypted, text there=%s' % found
    except Exception as e:
        return 'msoffcrypto: %s %s' % (type(e).__name__, e)

PASSWORDS = ['Секрет 1', 'a,b', 'x,PasswordToModify=y', ' 🔑 ключ ', 'z,Watermark']
for ext in ['pptx', 'docx', 'xlsx']:
    given['password'] = None
    doc = Doc(office, '/tmp/s.' + ext)
    outs = []
    for i, pw in enumerate(PASSWORDS):
        out = '/tmp/t%d.%s' % (i, ext)
        ok = doc.saveAs('file://' + out, ext, ',Password=' + pw + 'PASSWORDEND')
        outs.append((pw, out))
        print(ext, repr(pw), 'ok=%s' % ok, look(out, pw), flush=True)
    doc.destroy()
    for pw, out in outs:
        print(ext, repr(pw), 'opens: without=%s wrong=%s right=%s' %
              (opens(out, None), opens(out, pw + 'x'), opens(out, pw)), flush=True)
    given['password'] = 'a,b'; given['asked'] = 0
    again = Doc(office, outs[1][1])
    ok = again.saveAs('file:///tmp/again.' + ext, ext, ',Password=a,bPASSWORDEND')
    print(ext, 'opened with it and saved with it: ok=%s' % ok, look('/tmp/again.' + ext, 'a,b'), flush=True)
    again.saveAs('file:///tmp/bare.' + ext, ext, '')
    print(ext, 'the same saved without options:', look('/tmp/bare.' + ext, 'x'), flush=True)
    again.destroy()
