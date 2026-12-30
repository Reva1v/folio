import sys,shutil,json; sys.path.insert(0,'/probe'); from lok import *
o=start(); o.setOptionalFeatures(7); p=os.getpid()
J=lambda **k: json.dumps({a:{'type':t,'value':v} for a,(t,v) in k.items()},ensure_ascii=False)
w='/tmp/w%d.pptx'%p; shutil.copy('/tmp/a.pptx',w); d=Doc(o,w,'Language=ru-RU'); d.settle(0.3,4); d.setClientZoom(256,256,3840,3840); d.setClientVisibleArea(0,0,20000,15000)
W,H=19200,10801; d.setPart(1); d.settle(0.3,3); d.tile(640,360,0,0,W,H)
def click(x,y,n=1): d.postMouseEvent(0,x,y,n,1,0); d.postMouseEvent(1,x,y,n,1,0); d.settle(0.3,3)
def g(): return [int(v) for v in re.findall(r'-?\d+',d.last(6) or '')[:5]]
click(13000,5200); print('sel',g(),flush=True); x,y,X,Y=g()[:4]; mm=lambda t:int(t*2540/1440)
for a in sys.argv[1]:
    if a=='m': d.setGraphicSelection(0,x+500,y+500); d.setGraphicSelection(1,x+1300,y+900)
    if a=='z': x,y,X,Y=g()[:4]; d.setGraphicSelection(0,x+X,y+Y); d.setGraphicSelection(1,x+X//2,y+Y//2)
    if a=='t': d.uno('TransformDialog',J(TransformPosX=('long',mm(x+800)),TransformPosY=('long',mm(y+500))),3)
    if a=='w': d.uno('TransformDialog',J(TransformPosX=('long',mm(x+800)),TransformPosY=('long',mm(y+500)),TransformWidth=('long',mm(X//2)),TransformHeight=('long',mm(Y//2))),3)
    if a=='r': d.uno('TransformDialog',J(TransformRotationDeltaAngle=('long',1500),TransformRotationX=('long',mm(x+X//2)),TransformRotationY=('long',mm(y+Y//2))),3)
    d.settle(0.3,3); print(a,g(),(d.last(6) or '')[:200] if a=='r' else '',flush=True)
if 'x' in sys.argv[1]:
    d.key(1281); d.settle(); click(3000,1300); print('title',g()); click(3000,1300,2); d.settle(); print('text cursor',d.last(1)); d.type('Новый '); d.settle(); d.key(1281); d.key(1281); d.settle()
    for c,a in [('InsertPage',None),('DuplicatePage',None),('DeletePage',None),('Undo',None),('BasicShapes.rectangle',J(CreateDirectly=('boolean','true'))),('Text',J(CreateDirectly=('boolean','true')))]:
        r=d.uno(c,a,3); d.settle(0.3,2); print(c,'->',bool(r),'parts',d.getParts(),'part',d.getPart(),'sel',g(),flush=True)
    d.key(1281); d.key(1281)
    print([d.getPartName(i) for i in range(d.getParts())])
    for i in range(d.getParts()): d.selectPart(i,0)
    d.selectPart(5,1); d.moveSelectedParts(0,False); d.settle(); print('reordered',[d.getPartName(i) for i in range(d.getParts())],flush=True); d.uno('Undo'); d.settle(); print('undo',[d.getPartName(i) for i in range(d.getParts())],flush=True)
    d.setPart(1); d.settle(); b,_=d.tile(1280,720,0,0,W,H); png(b,1280,720,'/tmp/s2.png')
    if 'n' in sys.argv[1]:
        d.setPart(0); d.uno('NotesMode'); d.settle(0.5,3); w2,h2=C.c_long(),C.c_long(); d.getDocumentSize(C.addressof(w2),C.addressof(h2)); print('mode',d.getEditMode(),'notes size',w2.value,h2.value,flush=True); b,_=d.tile(700,900,0,0,w2.value,h2.value); png(b,700,900,'/tmp/s3.png')
        click(w2.value//2,int(h2.value*.7)); click(w2.value//2,int(h2.value*.7),2); d.type('Ещё '); d.settle(); print('notes cursor',d.last(1)); d.key(1281)
    d.saveAs('file:///tmp/out.pptx','pptx',''); from pptx import Presentation; q=Presentation('/tmp/out.pptx'); print([(s.shapes.title.text if s.shapes.title else None, s.has_notes_slide and s.notes_slide.notes_text_frame.text) for s in q.slides])
sys.stdout.flush(); os._exit(0)
