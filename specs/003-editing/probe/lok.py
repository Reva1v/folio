import ctypes as C, re, os, time, threading
P='/opt/libreoffice26.2/program'
h=open('/opt/LibreOfficeKit.h').read()
def names(st):
    b=h[h.index('struct _'+st+'\n'):]; b=b[b.index('{'):]; b=b[:b.index('\n};')]
    b=re.sub(r'/\*.*?\*/','',b,flags=re.S); b=re.sub(r'//.*','',b)
    return re.findall(r'\(\s*\*\s*(\w+)\s*\)\s*\((?:LibreOfficeKit|char\* pFree)',b)
ON,DN=names('LibreOfficeKitClass'),names('LibreOfficeKitDocumentClass')
I,S,V,L=C.c_int,C.c_char_p,C.c_void_p,C.c_long
SIG={'documentLoadWithOptions':(V,[S,S]),'getError':(V,[]),'registerCallback':(None,[V,V]),'setOptionalFeatures':(None,[C.c_ulonglong]),
'saveAs':(I,[S,S,S]),'getDocumentType':(I,[]),'getParts':(I,[]),'getPart':(I,[]),'setPart':(None,[I]),'getPartPageRectangles':(V,[]),'getPartName':(V,[I]),'getPartInfo':(V,[I]),
'paintTile':(None,[V,I,I,I,I,I,I]),'getDocumentSize':(None,[V,V]),'initializeForRendering':(None,[S]),'postKeyEvent':(None,[I,I,I]),
'postMouseEvent':(None,[I,I,I,I,I,I]),'postUnoCommand':(None,[S,S,C.c_bool]),'setTextSelection':(None,[I,I,I]),'getTextSelection':(V,[S,V]),
'paste':(C.c_bool,[S,S,C.c_size_t]),'setGraphicSelection':(None,[I,I,I]),'resetSelection':(None,[]),'getCommandValues':(V,[S]),'setClientZoom':(None,[I,I,I,I]),
'setClientVisibleArea':(None,[I,I,I,I]),'destroy':(None,[]),'postWindowExtTextInputEvent':(None,[C.c_uint,I,S]),'removeTextContext':(None,[C.c_uint,I,I]),
'moveSelectedParts':(None,[I,C.c_bool]),'selectPart':(None,[I,I]),'setViewLanguage':(None,[I,S]),'getView':(I,[]),'setPartMode':(None,[I]),'getTileMode':(I,[]),'getEditMode':(I,[])}
libc=C.CDLL(None); libc.free.argtypes=[V]
class Obj:
    def __init__(s,p,n): s.p=p; s.n=n; s.t=C.cast(p,C.POINTER(C.POINTER(V)))[0]
    def __getattr__(s,k):
        r,a=SIG[k]; f=C.CFUNCTYPE(r,V,*a)(s.t[1+s.n.index(k)])
        def g(*x):
            v=f(s.p,*[q.encode() if isinstance(q,str) else q for q in x])
            if r is V and k not in('documentLoadWithOptions',):
                if not v: return None
                o=C.string_at(v).decode('utf8','replace'); libc.free(v); return o
            return v
        return g
CB=C.CFUNCTYPE(None,I,S,V)
def start(prof='/tmp/prof%d'%os.getpid()):
    os.environ['SAL_LOK_OPTIONS']=os.environ.get('SAL_LOK_OPTIONS','')
    lib=C.CDLL(P+'/libmergedlo.so',mode=C.RTLD_GLOBAL)
    f=lib.libreofficekit_hook_2; f.restype=V; f.argtypes=[S,S]
    return Obj(f(P.encode(),('file://'+prof).encode()),ON)
class Doc(Obj):
    def __init__(s,office,path,opt=''):
        t=time.time(); p=office.documentLoadWithOptions('file://'+path,opt)
        if not p: raise SystemExit('load failed '+str(office.getError()))
        super().__init__(p,DN); s.load=time.time()-t; s.ev=[]; s.cv=threading.Condition()
        def cb(t,pl,d):
            with s.cv: s.ev.append((time.time(),t,(pl or b'').decode('utf8','replace'))); s.cv.notify_all()
        s._cb=CB(cb); s.initializeForRendering('{".uno:SpellOnline":{"type":"boolean","value":"false"}}'); s.registerCallback(C.cast(s._cb,V),None)
    def wait(s,types,since,to=5,pred=lambda p:True):
        end=time.time()+to
        with s.cv:
            while True:
                for e in s.ev:
                    if e[0]>=since and e[1] in types and pred(e[2]): return e
                r=end-time.time()
                if r<=0 or not s.cv.wait(r): 
                    if time.time()>=end: return None
    def settle(s,q=0.25,to=8):
        end=time.time()+to
        while time.time()<end:
            n=len(s.ev); time.sleep(q)
            if n==len(s.ev): return
    def uno(s,c,a=None,to=8):
        t=time.time(); s.postUnoCommand('.uno:'+c,a,True); e=s.wait([16],t,to,lambda p:'.uno:'+c.split('?')[0] in p); return e and e[2].replace('\n','')
    def type(s,txt):
        for ch in txt: s.postKeyEvent(0,ord(ch),0); s.postKeyEvent(1,ord(ch),0)
    def key(s,k): s.postKeyEvent(0,0,k); s.postKeyEvent(1,0,k)
    def last(s,t):
        return next((e[2] for e in reversed(s.ev) if e[1]==t),None)
    def tile(s,w,h,x,y,tw,th):
        b=C.create_string_buffer(w*h*4); t=time.time(); s.paintTile(C.cast(b,V),w,h,x,y,tw,th); return b,time.time()-t
def png(b,w,h,name):
    from PIL import Image
    im=Image.frombuffer('RGBA',(w,h),b.raw,'raw','BGRA',0,1); bg=Image.new('RGB',(w,h),'white'); bg.paste(im,mask=im.split()[3]); bg.save(name)
def rss():
    return int(re.search(r'VmRSS:\s+(\d+)',open('/proc/self/status').read())[1])//1024
