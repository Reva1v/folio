import sys; sys.path.insert(0,'/probe'); from lok import *
t=time.time(); o=start(); print('init %.2fs'%(time.time()-t),'rss',rss())
o.setOptionalFeatures(1|2|4)
import shutil; shutil.copy('/tmp/a.docx','/tmp/work%d.docx'%os.getpid()); d=Doc(o,'/tmp/work%d.docx'%os.getpid(),'Language=ru-RU'); print('load %.2f'%d.load,'type',d.getDocumentType(),'tilemode',d.getTileMode(),'rss',rss())
print('pages',(d.getPartPageRectangles() or '')[:120])
d.settle(); b,dt=d.tile(1024,1448,0,0,12240,17309); png(b,1024,1448,'/tmp/w1.png'); print('page tile 1024x1448 %.0f ms'%(dt*1e3))
# search and replace word via search, then type
d.setClientVisibleArea(0,0,12240,17309); t0=time.time()
d.postUnoCommand('.uno:ExecuteSearch','{"SearchItem.SearchString":{"type":"string","value":"превет"},"SearchItem.Backward":{"type":"boolean","value":"false"},"SearchItem.Command":{"type":"long","value":"0"}}',True)
print('search',d.wait([15],t0)); d.settle(); print('sel',d.last(2),'| start',d.last(3),'| end',d.last(4))
u=C.c_void_p(); print('text sel',d.getTextSelection('text/plain;charset=utf-8',C.byref(u)))
print('paste',d.paste('text/plain;charset=utf-8','привет, Ї 😀'.encode(),len('привет, Ї 😀'.encode()))); d.settle()
lat=[]; pl=[]
for ch in ' печатаю быстро и по-русски':
    n=time.time(); d.type(ch); e=d.wait([0],n,2); lat.append((e[0]-n)*1e3 if e else None)
    r=[int(x) for x in re.findall(r'-?\d+',e[2])] if e and e[2]!='EMPTY' else None
    _,p=d.tile(1024,512,0,0,12240,6120); pl.append(p*1e3)
l=[x for x in lat if x is not None]; print('key->invalidate ms: n',len(l),'of',len(lat),'median %.1f max %.1f'%(sorted(l)[len(l)//2],max(l)),'| tile 1024x512 median %.1f max %.1f'%(sorted(pl)[len(pl)//2],max(pl)))
print('last invalidation',d.last(0),'| cursor',d.last(1))
# IME composition
d.settle(); d.postWindowExtTextInputEvent(0,0,'соста'); d.postWindowExtTextInputEvent(0,0,'составное'); d.postWindowExtTextInputEvent(0,1,'составное'); d.settle()
for k in (1283,1283): d.key(k)
d.settle()
for c,a in [('Bold',None),('Color','{"Color":{"type":"long","value":"16711680"}}'),('StyleApply','{"Style":{"type":"string","value":"Heading 2"},"FamilyName":{"type":"string","value":"ParagraphStyles"}}'),('InsertTable','{"Columns":{"type":"long","value":"3"},"Rows":{"type":"long","value":"3"}}'),('InsertRowsAfter',None),('InsertGraphic','{"FileName":{"type":"string","value":"file:///tmp/p.png"}}'),('InsertPagebreak',None),('Undo',None),('Redo',None),('CenterPara',None),('DefaultBullet',None)]:
    print(c,d.uno(c,a))
    if c=='InsertGraphic': d.settle(); print(' graphic sel',(d.last(6) or '')[:200]); d.key(1281); d.settle()
d.settle(); st={}
for e in d.ev:
    if e[1]==8 and '=' in e[2]: k,v=e[2].split('=',1); st[k]=v
print({k:v for k,v in st.items() if k in('.uno:Bold','.uno:CharFontName','.uno:FontHeight','.uno:StyleApply','.uno:Undo','.uno:Redo','.uno:ModifiedStatus','.uno:Color','.uno:LeftPara','.uno:CenterPara','.uno:DefaultBullet','.uno:StatePageNumber')})
t=time.time(); print('saveAs docx',d.saveAs('file:///tmp/out.docx','docx',''),'%.2fs'%(time.time()-t),'rss',rss())
b,_=d.tile(1024,1448,0,0,12240,17309); png(b,1024,1448,'/tmp/w2.png')
from collections import Counter; print(Counter(e[1] for e in d.ev)); sys.stdout.flush(); os._exit(0)
