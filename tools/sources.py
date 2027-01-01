# sources.py DEV FILE...: sources.txt for a volume: the B-trees' stretches (4 KiB pages, trailing empty ones cut) + packed pieces of FILES
import sys,struct,zlib
class Hfs:
    def __init__(s,path):
        s.f=open(path,'rb'); s.f.seek(1024); h=s.f.read(512); assert h[:2] in(b'H+',b'HX'),h[:8]
        s.bs=struct.unpack_from('>I',h,40)[0]
        s.cat=s.fork(h[272:352]); s.build()
    def fork(s,b):
        n=struct.unpack_from('>Q',b,0)[0]; return n,[e for e in (struct.unpack_from('>II',b,16+8*i) for i in range(8)) if e[1]]
    def read(s,fk):
        o=b''
        for a,c in fk[1]: s.f.seek(a*s.bs); o+=s.f.read(c*s.bs)
        return o[:fk[0]]
    def build(s):
        b=s.read(s.cat); ns=struct.unpack_from('>H',b,32)[0]; n=struct.unpack_from('>I',b,24)[0]; s.kids={}; s.files={}
        while n:
            p=b[n*ns:(n+1)*ns]; nx,=struct.unpack_from('>I',p,0); cnt,=struct.unpack_from('>H',p,10)
            for i in range(cnt):
                o,=struct.unpack_from('>H',p,ns-2*(i+1)); kl,par,nl=struct.unpack_from('>HIH',p,o); name=p[o+8:o+8+2*nl].decode('utf-16-be'); r=o+2+kl; t,=struct.unpack_from('>H',p,r)
                if t==1: s.kids.setdefault(par,{})[name]=('d',struct.unpack_from('>I',p,r+8)[0],None)
                elif t==2:
                    u,g,_,_,m=struct.unpack_from('>IIBBH',p,r+32); s.kids.setdefault(par,{})[name]=('f',struct.unpack_from('>I',p,r+8)[0],(s.fork(p[r+88:r+168]),u,g,m))
            n=nx
    def walk(s,d=2,p=''):
        for n,(t,i,x) in sorted(s.kids.get(d,{}).items()):
            yield p+'/'+n,t,x
            if t=='d': yield from s.walk(i,p+'/'+n)
class H(Hfs):
    def __init__(s,p):
        super().__init__(p); s.f.seek(1024); h=s.f.read(512); s.attr=s.fork(h[352:432]); s.ext=s.fork(h[192:272]); s.rs={}; s.at={}; s.rsrc(); s.attrs()
    def leaves(s,fk):
        b=s.read(fk); ns=struct.unpack_from('>H',b,32)[0]; n=struct.unpack_from('>I',b,24)[0]
        while n:
            p=b[n*ns:(n+1)*ns]; nx,=struct.unpack_from('>I',p,0)
            for i in range(struct.unpack_from('>H',p,10)[0]): yield p,struct.unpack_from('>H',p,ns-2*(i+1))[0]
            n=nx
    def rsrc(s):
        for p,o in s.leaves(s.cat):
            kl,=struct.unpack_from('>H',p,o); r=o+2+kl
            if struct.unpack_from('>H',p,r)[0]==2: s.rs[struct.unpack_from('>I',p,r+8)[0]]=s.fork(p[r+168:r+248])
        s.ov={}
        for p,o in s.leaves(s.ext):
            kl,ft,_,fid,sb=struct.unpack_from('>HBBII',p,o)
            s.ov.setdefault((fid,ft),[]).append((sb,[struct.unpack_from('>II',p,o+2+kl+8*i) for i in range(8)]))
    def attrs(s):
        for p,o in s.leaves(s.attr):
            kl,_,fid,sb,nl=struct.unpack_from('>HHIIH',p,o); nm=p[o+14:o+14+2*nl].decode('utf-16-be'); r=o+2+kl; t,=struct.unpack_from('>I',p,r)
            if t==0x10: n,=struct.unpack_from('>I',p,r+12); s.at[(fid,nm)]=p[r+16:r+16+n]
    def data(s,path):
        d=2
        parts=path.strip('/').split('/')
        for q in parts[:-1]: d=s.kids[d][q][1]
        t,i,x=s.kids[d][parts[-1]]; a=s.at.get((i,'com.apple.decmpfs'))
        if a is None: return s.read(x[0])
        mg,ty,n=struct.unpack_from('<IIQ',a,0)
        if ty==3: z=a[16:]; return zlib.decompress(z) if z[0]!=0xff else z[1:]
        n_,e=s.rs[i]; e=list(e)
        for sb,l in sorted(s.ov.get((i,0xff),[])): e+=[q for q in l if q[1]]
        r=s.read((n_,e)); off,=struct.unpack_from('>I',r,0); c,=struct.unpack_from('<I',r,off+4); o=b''
        for k in range(c):
            a_,l=struct.unpack_from('<II',r,off+8+8*k); z=r[off+4+a_:off+4+a_+l]; o+=z[1:] if z[0]&15==15 else zlib.decompress(z)
        assert len(o)==n,(len(o),n); return o
D=sys.argv[1]; files=sys.argv[2:]; h=H(D+'/rootfs.hfs'); f=open(D+'/rootfs.hfs','rb'); f.seek(1024); v=f.read(512); BS=struct.unpack_from('>I',v,40)[0]
out=[]
for o in(192,272,352):
    for s,n in struct.iter_unpack('>II',v[o+16:o+80]):
        if not n: continue
        f.seek(s*BS); d=f.read(n*BS).rstrip(b'\0'); p=-(-len(d)//4096)
        if p: out.append(f'{s*BS//4096} {p}')
for path in files:
    d=2; parts=path.strip('/').split('/')
    for q in parts[:-1]: d=h.kids[d][q][1]
    t,i,x=h.kids[d][parts[-1]]; a=h.at.get((i,'com.apple.decmpfs')); want=h.data(path); got=b''
    def add(off,z,raw):
        f.seek(off); assert f.read(len(z))==z; out.append(f'{-1-off} {len(z)} {raw}')
    if a is None: print('plain',path); continue
    ty=struct.unpack_from('<I',a,4)[0]
    if ty==3:
        z=a[16:]; whole=open(D+'/rootfs.hfs','rb').read(); off=whole.find(a); add(off+16,z,len(want)); got=zlib.decompress(z)
    else:
        n_,e=h.rs[i]; e=list(e)
        for sb,l in sorted(h.ov.get((i,0xff),[])): e+=[q for q in l if q[1]]
        e=[q for q in e if q[1]]; r=h.read((n_,e)); off,=struct.unpack_from('>I',r,0); c,=struct.unpack_from('<I',r,off+4)
        def phys(p,n):
            b=0
            for s,k in e:
                if b<=p<b+k*BS: assert p+n<=b+k*BS,'split'; return s*BS+p-b
                b+=k*BS
        for k in range(c):
            a_,l=struct.unpack_from('<II',r,off+8+8*k); z=r[off+4+a_:off+4+a_+l]; u=zlib.decompress(z); add(phys(off+4+a_,l),z,len(u)); got+=u
    assert got==want; print(path,len(want))
open(D+'/sources.txt','w').write('\n'.join(out)+'\n'); print(out)
