import sys,shutil,json; sys.path.insert(0,'/probe'); from lok import *
o=start(); o.setOptionalFeatures(7); p=os.getpid(); W=sys.argv[1]
J=lambda **k: json.dumps({a.replace('__','.'):{'type':t,'value':v} for a,(t,v) in k.items()},ensure_ascii=False)
def op(f):
    w='/tmp/m%d_%s'%(p,os.path.basename(f)); shutil.copy(f,w); d=Doc(o,w,'Language=ru-RU'); d.settle(0.3,4); d.setClientZoom(256,256,3840,3840); d.setClientVisibleArea(0,0,20000,15000); d.tile(256,256,0,0,20000,15000); return d
def sel(d): u=C.c_void_p(); return d.getTextSelection('text/plain;charset=utf-8',C.byref(u)) or ''
def do(d,c,a=None): r=d.uno(c,a,3); d.settle(0.25,2); return bool(r)
def st(d,k): return next((e[2] for e in reversed(d.ev) if e[1]==8 and e[2].startswith('.uno:'+k+'=')),None)
def line(d): d.key(1028) ; d.settle(.15,1); d.postKeyEvent(0,0,1029|0x1000); d.postKeyEvent(1,0,1029|0x1000); d.settle(.2,1); return sel(d)
if W=='word':
    d=op('/tmp/a0.docx'); d.postMouseEvent(0,9000,2700,1,1,0); d.postMouseEvent(1,9000,2700,1,1,0); d.settle()
    d.key(1029); d.settle(); d.type(' хвост'); d.settle(); d.removeTextContext(0,5,0); d.settle(); print('removeTextContext(5):',line(d)[-20:])
    s=lambda cmd,q,r='': do(d,'ExecuteSearch',J(SearchItem__SearchString=('string',q),SearchItem__ReplaceString=('string',r),SearchItem__Backward=('boolean','false'),SearchItem__Command=('long',str(cmd)),SearchItem__SearchStartPointX=('long','0'),SearchItem__SearchStartPointY=('long','0')))
    s(1,'булок'); e=d.last(15); print('find all:',e and e.count('"part"')); s(3,'булок','сушек'); do(d,'SelectAll'); t=sel(d); print('replace all: left',t.count('булок'),'new',t.count('сушек')); do(d,'Undo'); do(d,'SelectAll'); print('one undo gives back',sel(d).count('булок'))
    d.postMouseEvent(0,3000,2700,2,1,0); d.postMouseEvent(1,3000,2700,2,1,0); d.settle(); print('word',sel(d))
    for c,a in [('SetHyperlink',J(Hyperlink__Text=('string','сайт'),Hyperlink__URL=('string','https://example.com'))),('CharBackColor',J(CharBackColor=('long','16769162'))),('BackColor',J(BackColor=('long','16769162'))),('CharFontName',J(CharFontName__FamilyName=('string','Liberation Serif'))),('FontHeight',J(FontHeight__Height=('float','18'))),('SpacePara15',None),('IncrementIndent',None),('JustifyPara',None),('Strikeout',None),('Underline',None),('Italic',None),('DefaultNumbering',None)]: print(c,do(d,c,a),st(d,c))
    s=d.getCommandValues('.uno:StyleApply'); print('styles',(s or '')[:200].replace('\n','')); f=d.getCommandValues('.uno:CharFontName'); print('fonts',len(json.loads(f)['commandValues']) if f else None)
if W=='sheet':
    d=op('/tmp/a.xlsx'); go=lambda a: do(d,'GoToCell',J(ToPoint=('string',a)))
    go('B3:C5')
    for c,a in [('HorizontalAlignment',J(HorizontalAlignment=('long','2'))),('AlignHorizontalCenter',None),('NumberFormatValue',J(NumberFormatValue=('string','# ##0,00 "₴"'))),('NumberFormatCurrency',None),('NumberFormatDate',None),('NumberFormatDecimal',None),('NumberFormatIncDecimals',None),('BorderOuter',None),('Bold',None),('BackgroundColor',J(BackgroundColor=('long','16770978'))),('ToggleMergeCells',None)]: print(c,do(d,c,a),st(d,c))
    go('B2:B4'); do(d,'AutoFill',J(EndCell=('string','B8'))); go('B8'); print('autofill B8',d.last(19))
    go('B20:C22'); do(d,'ClearContents'); go('B20'); print('cleared',repr(d.last(19)))
    go('B2'); do(d,'DataSort',J(ByRows=('boolean','true'),HasHeader=('boolean','true'),Col1=('long','2'),Ascending1=('boolean','false'))); go('B2'); print('DataSort -> B2',d.last(19))
    do(d,'SortDescending'); go('B2'); print('SortDescending -> B2',d.last(19))
if W=='slides':
    d=op('/tmp/a.pptx'); d.setPart(4); d.settle(); d.tile(256,256,0,0,19200,10801); g=lambda: (d.last(6) or '')[:44]
    for c,a in [('Text?CreateDirectly:bool=true',None),('BasicShapes.ellipse',J(CreateDirectly=('boolean','true'))),('ArrowShapes.right-arrow',J(CreateDirectly=('boolean','true'))),('Line?CreateDirectly:bool=true',None)]: d.postUnoCommand('.uno:'+c,a,True); d.settle(.4,2); print(c,g()); d.key(1281); d.settle(.2,1)
    d.postMouseEvent(0,9600,5400,1,1,0); d.postMouseEvent(1,9600,5400,1,1,0); d.settle(); print('picked',g())
    for c,a in [('FillColor',J(FillColor=('long','2976848'))),('XLineColor',J(XLineColor=('long','0'))),('Forward',None),('Backward',None),('Delete',None),('Undo',None),('InsertGraphic',J(FileName=('string','file:///tmp/p.png')))]: print(c,do(d,c,a),g())
    d.setPart(0); d.settle(); d.moveSelectedParts(3,False); d.settle(); print('move first after third',[d.getPartName(i) for i in range(d.getParts())])
sys.stdout.flush(); os._exit(0)
