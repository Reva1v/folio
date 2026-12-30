# Commands and letters change places when nothing waits between them; one fence keeps the order (OpenDocument.settle).
import sys,shutil,json; sys.path.insert(0,'/probe'); from lok import *
SIG.update({'paintPartTile':(None,[V,I,I,I,I,I,I,I,I]),'setView':(None,[I]),'postWindow':(None,[C.c_uint,I,S])})
o=start(); o.setOptionalFeatures(7); p=os.getpid(); b=C.create_string_buffer(256*256*4)
SIG['setView']=(None,[I])
def fence(d,c='.uno:ModifiedStatus',to=2):
    t=time.time(); d.postUnoCommand(c,None,True); e=d.wait([16],t,to,lambda q:c in q); return e and round((e[0]-t)*1e3,2)
from docx import Document
docs=[]
for n in 'AB':
    D=Document(); D.add_paragraph('Документ '+n); D.add_paragraph('Второй'); w='/tmp/two%d%s.docx'%(p,n); D.save(w); d=Doc(o,w,'Language=ru-RU'); d.settle(0.3,3); d.paintPartTile(C.cast(b,V),0,0,256,256,0,0,12000,12000); docs.append((d,d.getView()))
def txt(d):
    f='/tmp/two%d.txt'%p; d.saveAs('file://'+f,'txt',''); return open(f,encoding='utf-8-sig').read()
def on(i,f):
    d,v=docs[i]; d.setView(v); f(d); fence(d); fence(d)
from collections import Counter
def burst(d,n):
    for _ in range(n): d.paintTile(C.cast(b,V),256,256,0,0,12240,17309)
def clear(d): d.uno('SelectAll'); d.uno('Delete'); fence(d); fence(d); d.type('mm'); fence(d); fence(d)
def trial(name,cmds,want,k,switch):
    r=Counter()
    for t in range(24):
        d,v=docs[t%2 if switch else 0]; d.setView(v); clear(d); burst(d,t%4)
        if switch: e,w=docs[1-t%2]; e.setView(w); d.setView(v)
        for c in cmds:
            if c[0]=='.': d.postUnoCommand(c,None,True)
            else: d.type(c)
            for _ in range(k): fence(d)
        fence(d); fence(d); r[txt(d).strip()]+=1
    print(name,'switch' if switch else 'same','fences',k,'want',want,dict(r),flush=True)
for sw in (0,1):
    for k in (0,1):
        trial('start,type',['.uno:GoToStartOfDoc','x'],'xmm',k,sw)
        trial('start,end,type',['.uno:GoToStartOfDoc','.uno:GoToEndOfDoc','x','.uno:GoToStartOfDoc','y'],'ymmx',k,sw)
        trial('type,undo,type',['x','.uno:SelectAll','.uno:Delete','y'],'y',k,sw)
os._exit(0)
