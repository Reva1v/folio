# Every command of UnoCatalog: what it adds to the undo list and which states it changes. python3 commands.py docx|xlsx|pptx
import sys,shutil,json; sys.path.insert(0,'/probe'); from lok import *
SIG.update({'paintPartTile':(None,[V,I,I,I,I,I,I,I,I]),'setView':(None,[I]),'postWindow':(None,[C.c_uint,I,S])})
o=start(); o.setOptionalFeatures(7); p=os.getpid()
J=lambda **k: json.dumps({a.replace('__','.'):{'type':t,'value':v} for a,(t,v) in k.items()},ensure_ascii=False)
L=lambda n,v:J(**{n:('long',str(v))}); S1=lambda n,v:J(**{n:('string',v)})
def B(d,c='.uno:ModifiedStatus'):
    for _ in range(2):
        t=time.time(); d.postUnoCommand(c,None,True); d.wait([16],t,3,lambda q:c in q)
def acts(d):
    try: return json.loads(d.getCommandValues('.uno:Undo')).get('actions') or []
    except Exception: return []
b=C.create_string_buffer(256*256*4)
def op(ext,W=20000,H=15000):
    w='/tmp/k%d.%s'%(p,ext); shutil.copy('/tmp/a.'+ext,w); d=Doc(o,w,'Language=ru-RU'); d.settle(0.3,3); d.setClientZoom(256,256,3840,3840); d.setClientVisibleArea(0,0,W,H); d.paintPartTile(C.cast(b,V),d.getPart(),0,256,256,0,0,W,H); return d
def tryc(d,c,a=None,undo=True,show=()):
    B(d); n=len(acts(d)); k=len(d.ev); t=time.time(); d.postUnoCommand('.uno:'+c,a,True); r=d.wait([16],t,4,lambda q:c.split('?')[0] in q); B(d); x=acts(d); 
    win=[e[2][:60] for e in d.ev[k:] if e[1] in(36,) and '"created"' in e[2]]; inv=sum(1 for e in d.ev[k:] if e[1]==0)
    ok=r and '"success": true' in r[2]; st={}
    for e in d.ev[k:]:
        if e[1]==8 and '=' in e[2]: q,v=e[2].split('=',1); st[q[5:]]=v[:30]
    print('%-24s res=%s undo=%+d %s dirty=%d %s %s'%(c[:24],'none' if not r else ok,len(x)-n,[(i.get('comment') or '')[:40] for i in x[:1]] if len(x)>n else '',inv,'WIN '+str(win) if win else '',{s:st.get(s) for s in show}),flush=True)
    if undo and len(x)>n: d.uno('Undo'); B(d)
m=sys.argv[1]
if m=='docx':
    d=op('docx',12240,17309); d.uno('GoToStartOfDoc'); d.uno('EndOfLineSel'); B(d)
    for c in ('Bold','Italic','Underline','Strikeout'): tryc(d,c,show=(c,))
    tryc(d,'Color',L('Color',16711680),show=('Color',)); tryc(d,'CharBackColor',L('CharBackColor',16776960),show=('CharBackColor',)); tryc(d,'CharFontName',J(CharFontName__FamilyName=('string','Carlito')),show=('CharFontName',)); tryc(d,'FontHeight',J(FontHeight__Height=('float','20')),show=('FontHeight',)); tryc(d,'SubScript'); tryc(d,'SuperScript'); tryc(d,'ResetAttributes')
    for c in ('LeftPara','CenterPara','RightPara','JustifyPara','SpacePara1','SpacePara15','SpacePara2','IncrementIndent','DecrementIndent','DefaultBullet','DefaultNumbering'): tryc(d,c,show=(c,))
    d.uno('IncrementIndent'); tryc(d,'DecrementIndent')
    tryc(d,'StyleApply',J(Style=('string','Heading 1'),FamilyName=('string','ParagraphStyles')),show=('StyleApply',)); 
    d.uno('GoToEndOfDoc'); tryc(d,'SetHyperlink',J(Hyperlink__Text=('string','сайт'),Hyperlink__URL=('string','https://example.com'))); tryc(d,'InsertPagebreak'); tryc(d,'InsertGraphic',S1('FileName','file:///tmp/p.png'))
    d.key(1281); B(d); d.uno('GoToEndOfDoc'); tryc(d,'InsertTable',J(Columns=('long','3'),Rows=('long','3')),undo=False)
    for c in ('InsertRowsAfter','InsertRowsBefore','InsertColumnsAfter','InsertColumnsBefore','DeleteRows','DeleteColumns','DeleteTable'): tryc(d,c)
    tryc(d,'SelectAll'); d.uno('GoToStartOfDoc')
    for k in (0,1,2,3): tryc(d,'ExecuteSearch',json.dumps({'SearchItem.SearchString':{'type':'string','value':'о'},'SearchItem.ReplaceString':{'type':'string','value':'0'},'SearchItem.Backward':{'type':'boolean','value':'false'},'SearchItem.Command':{'type':'long','value':str(k)}}))
    print('found',[x[1:] for x in d.ev if x[1] in (12,15)][0]); d.uno('GoToStartOfDoc'); d.uno('EndOfLineSel'); tryc(d,'Delete')
if m=='xlsx':
    d=op('xlsx'); G=lambda a:(d.uno('GoToCell',S1('ToPoint',a)),d.settle(0.1,1)); 
    G('F10'); tryc(d,'EnterString',S1('StringName','5')); G('B2:B6'); 
    for c in ('ClearContents','MergeCells','ToggleMergeCells','BorderOuter','AlignLeft','AlignHorizontalCenter','AlignRight','NumberFormatDecimal','NumberFormatCurrency','NumberFormatPercent','NumberFormatDate','NumberFormatIncDecimals','NumberFormatDecDecimals','FillDown','Bold','SortAscending','SortDescending','DataFilterAutoFilter'): G('B2:B6'); tryc(d,c)
    G('B2:B6'); tryc(d,'BackgroundColor',L('BackgroundColor',16770978)); tryc(d,'NumberFormatValue',L('NumberFormatValue',10)); tryc(d,'AutoFill',S1('EndCell','B9'))
    G('A1:C6'); tryc(d,'DataSort',J(ByRows=('boolean','true'),HasHeader=('boolean','true'),Col1=('long','2'),Ascending1=('boolean','false')))
    line=lambda w:{'type':'com.sun.star.table.BorderLine2','value':{'Color':{'type':'com.sun.star.util.Color','value':0},'InnerLineWidth':{'type':'short','value':0},'LineDistance':{'type':'short','value':0},'LineStyle':{'type':'short','value':0},'LineWidth':{'type':'unsigned long','value':w},'OuterLineWidth':{'type':'short','value':w}}}
    no={'type':'long','value':0}
    G('F14:G16'); tryc(d,'SetBorderStyle',json.dumps({'OuterBorder':{'type':'[]any','value':[line(26)]*4+[no]*5},'InnerBorder':{'type':'[]any','value':[line(26),line(26),{'type':'short','value':0},{'type':'short','value':127},no]}}))
    G('B3')
    for c in ('InsertRowsBefore','InsertRowsAfter','InsertColumnsBefore','InsertColumnsAfter','DeleteRows','DeleteColumns','HideRow','HideColumn'): G('B3'); tryc(d,c)
    G('A3'); d.uno('HideRow'); G('A2:A4'); tryc(d,'ShowRow'); G('B1'); d.uno('HideColumn'); G('A1:C1'); tryc(d,'ShowColumn')
    N=lambda:[(d.getPartName(i),json.loads(d.getPartInfo(i)).get('visible')) for i in range(d.getParts())]
    print(N()); tryc(d,'Insert',J(Name=('string','Новый'),Index=('long','1')),undo=False); print(N()); tryc(d,'Name',J(Name=('string','Имя'),Index=('long','1')),undo=False); print(N())
    tryc(d,'DuplicateSheet',undo=False); print(N()); tryc(d,'Move',J(Copy=('boolean','false'),UseCurrentDocument=('boolean','true'),Index=('long','3')),undo=False); print(N()); tryc(d,'Remove',L('Index',1),undo=False); print(N()); d.setPart(1); tryc(d,'Hide',undo=False); print(N(),d.getPart()); hid=[i for i,(n,v) in enumerate(N()) if str(v)=='0'];
    for i in hid: tryc(d,'Show',S1('aTableName',d.getPartName(i)),undo=False)
    print(N()); print('info',d.getPartInfo(0))
if m=='pptx':
    d=op('pptx',19200,10801); d.setPart(1); B(d); d.paintPartTile(C.cast(b,V),1,0,256,256,0,0,19200,10801)
    for c in ('InsertPage','DuplicatePage','DeletePage'): tryc(d,c)
    for c in ('Text?CreateDirectly:bool=true','Line?CreateDirectly:bool=true'): tryc(d,c); 
    D=J(CreateDirectly=('boolean','true'))
    for c in ('BasicShapes.ellipse','ArrowShapes.right-arrow','BasicShapes.rectangle'): tryc(d,c,D,undo=c!='BasicShapes.rectangle')
    B(d); print((d.last(6) or '')[:60]); tryc(d,'FillColor',L('FillColor',16711680),show=('FillColor',)); tryc(d,'XLineColor',L('XLineColor',255),show=('XLineColor',))
    tryc(d,'FillColor',J(FillColor=('string','ff0000'))) if 'x' in sys.argv else 0
    for c in ('SendToBack','Forward','Backward','BringToFront','Delete'): tryc(d,c)
    tryc(d,'InsertGraphic',S1('FileName','file:///tmp/p.png'))
os._exit(0)
