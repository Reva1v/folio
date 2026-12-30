# What a cell shows for values and formulas that are entered into it.
import sys,shutil,json; sys.path.insert(0,'/probe'); from lok import *
SIG.update({'paintPartTile':(None,[V,I,I,I,I,I,I,I,I]),'setView':(None,[I]),'postWindow':(None,[C.c_uint,I,S])})
o=start(); o.setOptionalFeatures(7); p=os.getpid(); b=C.create_string_buffer(256*256*4)
J=lambda n,v: json.dumps({n:{'type':'string','value':v}},ensure_ascii=False)
def fence(d,c='.uno:ModifiedStatus',to=2):
    for _ in range(2):
        t=time.time(); d.postUnoCommand(c,None,True); d.wait([16],t,to,lambda q:c in q)
w='/tmp/s%d.xlsx'%p; shutil.copy('/tmp/a.xlsx',w); d=Doc(o,w,'Language=ru-RU'); d.settle(0.3,3); d.setClientZoom(256,256,3840,3840); d.setClientVisibleArea(0,0,30000,15000); d.paintPartTile(C.cast(b,V),0,0,256,256,0,0,30000,15000)
u=C.c_void_p()
def shown():
    t=time.time(); x=d.getTextSelection('text/plain;charset=utf-8',C.byref(u)); return x,round((time.time()-t)*1e3,2)
def goto(a): d.uno('GoToCell',J('ToPoint',a)); fence(d)
def undo(): return len(json.loads(d.getCommandValues('.uno:Undo'))['actions'] or [])
def put(a,t):
    goto(a); n=undo(); k=len(d.ev); d.uno('EnterString',J('StringName',t)); fence(d); at=d.last(34); goto(a); fence(d); print('%-34r cursor after %s undo %+d formula %r shown %r'%(t,at,undo()-n,d.last(19),shown()),flush=True)
for t in ['5','','=1/0','=NOSUCH(1)','=WORKDAY(DATE(2026;1;1);10)','=NETWORKDAYS(DATE(2026;1;1);DATE(2026;1;31))','=EDATE(DATE(2026;1;31);1)','=EOMONTH(DATE(2026;1;1);0)','=CONVERT(1;"m";"cm")','=RANDBETWEEN(1;1)','=TRUE','=TRUE()','=IF(TRUE;1;2)','ИСТИНА','TRUE',"=Расходы.B2","=$Расходы.B2","=Расходы!B2","='Расходы'!B2","=Скрытый.A1","='Скрытый'!A1",'=IFERROR(1/0;"нет")','=SUMIFS(B2:B5;B2:B5;">1000")','=XLOOKUP("Статья 3";A2:A31;B2:B31)','=TEXT(1234,5;"0,00")','=VLOOKUP("нет";A2:B5;2;0)','=SQRT(-1)','=B2:B3','10%','01.02.2026','12:30','=A1048577','=CONCAT("а";"б")','=LEN("абв"']: put('F10',t)
goto('B2'); print('B2',d.last(19),shown(),'events 17/34/19 order',[e[1] for e in d.ev[-12:]])
goto('B2:B31'); print('range',shown()[0][:40],d.last(34))
goto('A1:XFD1048576'); print('all: ',shown()[1],'ms')
goto('F10'); d.type('=1+'); fence(d); print('while editing',shown(),d.last(19)); d.key(1281); fence(d); print('after esc',shown())
goto('E2'); print('E2',shown()); x=[e[2] for e in d.ev if e[1]==8 and ('StateTableCell' in e[2] or 'StatusBarFunc' in e[2])][-3:]; print(x)
os._exit(0)
