# Sheets of a workbook: which arguments the engine takes
import sys,shutil,json; sys.path.insert(0,'/probe'); from lok import *
o=start(); o.setOptionalFeatures(7); w='/tmp/t%d.xlsx'%os.getpid(); shutil.copy('/tmp/a.xlsx',w); d=Doc(o,w,'Language=ru-RU'); d.settle(0.3,4); d.tile(256,256,0,0,20000,15000)
J=lambda **k: json.dumps({a:{'type':t,'value':v} for a,(t,v) in k.items()},ensure_ascii=False)
def show(t): d.settle(0.3,2); print(t,[(d.getPartName(i),json.loads(d.getPartInfo(i)).get('visible')) for i in range(d.getParts())],'at',d.getPart(),flush=True)
def do(c,**k): r=d.uno(c,J(**k) if k else None,3); show(c+' '+str({a:v[1] for a,v in k.items()})+(' ' if r else ' NO ANSWER'))
S,L,B='string','long','boolean'
show('start'); do('Insert',Name=(S,'Новый'),Index=(L,2)); do('Move',DocName=(S,os.path.basename(w)),Index=(L,1),Copy=(B,'true')); do('Move',DocName=(S,os.path.basename(w)),Index=(L,1),Copy=(B,'false'))
d.setPart(0); do('Move',Copy=(B,'true'),UseCurrentDocument=(B,'true'),Index=(L,3)); do('Move',Copy=(B,'false'),UseCurrentDocument=(B,'true'),Index=(L,1)); do('DuplicateSheet'); do('Remove',Index=(L,1)); do('Undo'); do('Hide',aTableName=(S,'Новый')); do('Hide'); do('Show',aTableName=(S,'Скрытый')); do('Undo'); do('Name',Name=(S,'Имя'),Index=(L,1)); do('Undo')
sys.stdout.flush(); os._exit(0)
