# Speaker notes as OpenDocument does them: to the notes pages, Tab to the box, Enter, select all, read or paste, back.
# Remove /tmp/.~lock* between runs: a stale lock opens the file read-only and Enter does nothing.
import sys,shutil,json,re,os; sys.path.insert(0,'/probe'); from lok import *
SIG.update({'getPresentationInfo':(V,[])})
o=start(); o.setOptionalFeatures(7)
w='/tmp/notes%d.pptx'%os.getpid(); shutil.copy('/tmp/a.pptx',w); d=Doc(o,w,'Language=ru-RU'); d.settle(0.3,4)
d.setClientZoom(256,256,3840,3840); d.setClientVisibleArea(0,0,20000,15000)
b=C.create_string_buffer(640*360*4); d.paintTile(C.cast(b,V),640,360,0,0,19200,10801)
def fence(): d.uno('ModifiedStatus')
def key(k): d.key(k); fence(); fence()
def kind():
    s=d.last(6) or ''; m=re.search(r'"type":(\d+)',s); return int(m[1]) if m and not s.startswith('EMPTY') else None
def steps(): return len(json.loads(d.getCommandValues('.uno:Undo'))['actions'] or [])
def notes(part,text=None):
    back=d.getPart(); d.setPartMode(1); d.setPart(part); fence()
    before=steps()
    for _ in range(6):
        key(1282)
        if kind() not in (None,28): break
    key(1280); d.uno('SelectAll')
    r=None
    if text is None: r=d.getTextSelection('text/plain;charset=utf-8',None)
    elif text: d.paste('text/plain;charset=utf-8',text.encode(),len(text.encode()))
    else:
        # Clearing alone makes no step of undo: a space is written over the text first, and deleted in a second editing.
        d.paste('text/plain;charset=utf-8',b' ',1); key(1281); key(1281)
        for _ in range(6):
            key(1282)
            if kind() not in (None,28): break
        key(1280); d.uno('SelectAll'); key(1286)
    key(1281); key(1281)
    if text is None and steps()>before: d.uno('Undo')
    d.setPartMode(0); d.setPart(back); fence()
    return r
def info(): return [s['notes'] for s in json.loads(d.getPresentationInfo())['slides']]
t=time.time(); notes(1,'раз\nдва\n\nчетыре'); print('written',round(time.time()-t,3))
t=time.time(); print('read',repr(notes(1)),round(time.time()-t,3))
print('info loses line breaks',info()[1]=='раздвачетыре')
d.uno('Undo'); d.settle(); print('after undo',repr(notes(1)))
notes(1,'старое'); before=steps(); notes(1,''); print('cleared in one step',steps()==before+1,repr(notes(1)))
d.uno('Undo'); d.settle(); print('brought back',notes(1)=='старое')
os._exit(0)
