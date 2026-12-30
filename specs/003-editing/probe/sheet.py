import sys,shutil,json; sys.path.insert(0,'/probe'); from lok import *
o=start(); o.setOptionalFeatures(7); p=os.getpid()
def op(f,opt='Language=ru-RU'):
    w='/tmp/w%d_%s'%(p,os.path.basename(f)); shutil.copy(f,w); d=Doc(o,w,opt); d.settle(0.3,4); d.setClientZoom(256,256,3840,3840); d.setClientVisibleArea(0,0,20000,15000); b,t=d.tile(1024,768,0,0,20000,15000); d.settle(0.2,2); return d,b
J=lambda **k: json.dumps({a:{'type':t,'value':v} for a,(t,v) in k.items()},ensure_ascii=False)
def goto(d,a): return d.uno('GoToCell',J(ToPoint=('string',a)))
def cell(d,a,txt): goto(d,a); r=d.uno('EnterString',J(StringName=('string',txt))); d.settle(0.15,2); goto(d,a); d.settle(0.15,2); return d.last(19)
d,b=op('/tmp/a.xlsx'); png(b,1024,768,'/tmp/x1.png'); print('xlsx load %.2f'%d.load,'parts',d.getParts(),[d.getPartName(i) for i in range(d.getParts())],'rss',rss())
print('B2:',goto(d,'B2') and '', d.settle() or '', 'cursor',d.last(17),'| addr',d.last(34),'| formula',d.last(19))
for t in ['=СУММ(B2:B5)','=SUM(B2;B3)','=SUM(B2:B5)','1234,56','=B2/0','=SUM(B2,B3)']: print(repr(t),'->',cell(d,'F10',t)); u=C.c_void_p(); print('   shows',repr(d.getTextSelection('text/plain;charset=utf-8',C.byref(u))))
# live typing in a cell: reference marks
goto(d,'F12'); d.type('=B2+C'); d.settle(0.2,2); print('live formula',d.last(19),'| ref marks',(d.last(45) or '')[:200],'| fnlist',(d.last(47) or '')[:120])
d.type('3'); d.key(1280); d.settle()
goto(d,'B2:B10'); d.settle(); print('range sel',d.last(2),'| addr',d.last(34),'| area',d.last(42),'| autofill',d.last(43)); st={}
for e in d.ev:
    if e[1]==8 and '=' in e[2]: k,v=e[2].split('=',1); st[k]=v
print({k:v[:80] for k,v in st.items() if k in('.uno:StateTableCell','.uno:StatusBarFunc','.uno:RowColSelCount','.uno:NumberFormatType','.uno:BackgroundColor','.uno:Bold','.uno:FreezePanes','.uno:Position')})
for c,a in [('NumberFormatPercent',None),('BackgroundColor',J(BackgroundColor=('long',16770978))),('InsertRowsBefore',None),('DeleteRows',None),('SortAscending',None),('Undo',None),('MergeCells',None),('Undo',None),('FillDown',None),('Undo',None),('AutoFill',J(EndCell=('string','B20'))),('Insert',J(Name=('string','Новый'),Index=('long',3))),('Name',J(Name=('string','Имя'),Index=('long',1))),('HideRow',None),('DataFilterAutoFilter',None)]:
    r=d.uno(c,a,4); print(c,'ok' if r and '"success": true' in r else r and r[:140])
hd=d.getCommandValues('.uno:ViewRowColumnHeaders?x=0&y=0&width=20000&height=15000'); print('headers',(hd or '')[:200].replace('\n',''))
gm=d.getCommandValues('.uno:SheetGeometryData?columns=true&rows=true&sizes=true&hidden=true&filtered=true&groups=true'); print('geometry',(gm or '')[:300].replace('\n',''))
b,_=d.tile(1024,768,0,0,20000,15000); png(b,1024,768,'/tmp/x2.png')
print('save',d.saveAs('file:///tmp/out.xlsx','xlsx',''))
u=C.c_void_p(); print('parts',[d.getPartName(i) for i in range(d.getParts())]); d.destroy()
d,b=op('/tmp/big.xlsx'); print('big load %.2f'%d.load,'rss',rss()); goto(d,'A1'); n=time.time(); d.type('7'); e=d.wait([0,19],n); d.key(1280); d.settle(); t=time.time(); d.saveAs('file:///tmp/bigout.xlsx','xlsx',''); print('key %.1f ms, save %.2f s rss %d'%((e[0]-n)*1e3,time.time()-t,rss())); d.destroy()
sys.stdout.flush(); os._exit(0)
