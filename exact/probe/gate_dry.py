# The steps of EditGate.kt in Linux, with the documents of gate_docs.py in /probe/gate.
import sys,shutil,json,zipfile; sys.path.insert(0,'/probe'); from lok import *
SIG.update({'paintPartTile':(None,[V,I,I,I,I,I,I,I,I]),'setView':(None,[I]),'postWindow':(None,[C.c_uint,I,S])})
o=start(); o.setOptionalFeatures(7); p=os.getpid(); b=C.create_string_buffer(512*512*4)
M='съешьещёэтихмягкихфранцузскихбулок'[:30]; med=lambda v:round(sorted(v)[len(v)//2],1)
def nums(s): return [int(x) for x in re.findall(r'-?\d+',s)]
def fence(d,n=2):
    for _ in range(n):
        t=time.time(); d.postUnoCommand('.uno:ModifiedStatus',None,True); d.wait([16],t,3,lambda q:'ModifiedStatus' in q)
def paint(d,part,a): fence(d,1); d.paintPartTile(C.cast(b,V),part,0,512,512,*a); return b.raw
def op(n):
    w='/tmp/g%d_%s'%(p,n); shutil.copy('/probe/gate/'+n,w); t=time.time(); d=Doc(o,w,'Language=ru-RU'); d.settle(0.3,4); print(n,'load %.2f'%d.load,'rss',rss(),flush=True); return d
def around(r,t): return ((r[0]+r[2])//t*t,r[1]//t*t,t,t)
def click(d,x,y,n): d.postMouseEvent(0,x,y,n,1,0); d.postMouseEvent(1,x,y,n,1,0); fence(d); d.settle()
def ext(d,s): d.postWindowExtTextInputEvent(0,0,s); d.postWindowExtTextInputEvent(0,2,'')
def letters(d,part,t,cur):
    all_=[];lost=same=0; before=paint(d,part,around(cur,t))
    for ch in M:
        time.sleep(.05); n=time.time(); ext(d,ch); e=d.wait([0],n,2,lambda q:True)
        if not e: lost+=1; continue
        after=paint(d,part,around(cur,t)); all_.append((time.time()-n)*1e3); same+=after==before; before=after; c=nums(d.last(1) or ''); cur=c[:4] if len(c)>=4 else cur
    print('  letters',len(all_),'lost',lost,'same',same,'median',med(all_) if all_ else None,'last dirty',d.last(0))
def screen(d,part,t,x,y):
    l=max((x-t)//t,0); q=max((y-2*t)//t,0); d.setClientVisibleArea(l*t,q*t,3*t,5*t); n=time.time()
    for i in range(15): paint(d,part,((l+i%3)*t,(q+i//3)*t,t,t))
    print('  screen %.0f ms'%((time.time()-n)*1e3))
def save(d,f):
    fence(d); n=time.time(); r=d.saveAs('file:///tmp/gs%d.%s'%(p,f),f,''); z=zipfile.ZipFile('/tmp/gs%d.%s'%(p,f)); tx=' '.join(re.sub('<[^>]*>','',z.read(i).decode()) for i in z.namelist() if i.endswith('.xml')); print('  save',r,'%.2f s'%(time.time()-n),'marker',M in tx,'rss',rss(),flush=True)
d=op('text.docx'); R=[nums(x) for x in d.getPartPageRectangles().split(';')]; t=R[0][2]*512//1080; print('  pages',len(R),'tile',t); d.setClientZoom(512,512,t,t); pg=R[len(R)//2]; x,y=pg[0]+pg[2]//2,pg[1]+pg[3]//2
screen(d,0,t,x,y); click(d,x,y,1); print('  cursor',d.last(1)); letters(d,0,t,nums(d.last(1))); save(d,'docx'); d.registerCallback(None,None); d.destroy()
d=op('sheet.xlsx'); t=9000*512//1080; d.setClientZoom(512,512,t,t); screen(d,0,t,t,t); g=lambda a:(d.uno('GoToCell',json.dumps({'ToPoint':{'type':'string','value':a}})),fence(d),d.settle())
g('G4'); print('  cell',d.last(17),d.last(34)); letters(d,0,t,nums(d.last(17))); d.key(1280); fence(d); g('B4'); cur=nums(d.last(17)); v=[]
ent=lambda s:d.uno('EnterString',json.dumps({'StringName':{'type':'string','value':s}}))
for i in range(10): n=time.time(); ent('%d,5'%(i+1)); assert d.wait([0],n,3); paint(d,0,around(cur,t)); v.append((time.time()-n)*1e3)
print('  value',med(v)); ent('=B5/0'); g('B4'); print('  shown',d.getTextSelection('text/plain;charset=utf-8',C.byref(C.c_void_p())),d.last(19)); save(d,'xlsx'); d.registerCallback(None,None); d.destroy()
d=op('slides.pptx'); W,H=C.c_long(),C.c_long(); d.getDocumentSize(C.byref(W),C.byref(H)); W,H=W.value,H.value; t=W*512//1080; print('  size',W,H,d.getDocumentType()); d.setClientZoom(512,512,t,t); d.setPart(1); screen(d,1,t,W//2,H//2)
click(d,W//2,H//6,1); print('  object',(d.last(6) or '')[:50]); click(d,W//2,H//6,2); print('  cursor',d.last(1),d.last(5)); letters(d,1,t,nums(d.last(1))); d.key(1281); save(d,'pptx')
os._exit(0)
