#!/usr/bin/env python3
"""mkmacho.py SRC.c OUT [ident [entitlements.plist]]: a small armv7 Mach-O executable for iOS 4 from freestanding C, no Apple tools."""
import subprocess,sys,struct,hashlib,os,tempfile
src,out=sys.argv[1:3]; ident=(sys.argv[3] if len(sys.argv)>3 else os.path.basename(out)).encode()+b'\0'
t=tempfile.mkdtemp(); o=t+'/a.o'; e=t+'/a.elf'; TEXT=0x1000; HDR=0x800
subprocess.check_call(['clang','-target','armv7-none-eabi','-mcpu=cortex-a8','-marm','-mfloat-abi=soft','-ffreestanding','-fno-builtin','-fno-pic','-ffixed-r9','-fno-stack-protector','-O1','-c',src,'-o',o])
open(t+'/l.ld','w').write('SECTIONS{ . = %#x; .text : { *(.text*) *(.rodata*) } . = ALIGN(0x1000); .data : { *(.imp) *(.data*) } .bss : { *(.bss*) *(COMMON) } /DISCARD/ : { *(.ARM*) *(.comment) } }'%(TEXT+HDR))
subprocess.check_call(['ld.lld','-T',t+'/l.ld','-e','entry','-o',e,o])
def sec(n): 
    f=t+'/s'; subprocess.call(['llvm-objcopy','-O','binary','--only-section='+n,e,f]); return open(f,'rb').read() if os.path.exists(f) else b''
syms={}
for l in subprocess.check_output(['llvm-nm',e],text=True).split('\n'):
    p=l.split()
    if len(p)==3: syms[p[2]]=int(p[0],16)
text=sec('.text'); data=sec('.data'); imps=sorted((a,n[4:]) for n,a in syms.items() if n.startswith('imp_'))
bss=max([a for a in syms.values()])+0x1000
pad=lambda b,n:b+b'\0'*(-len(b)%n)
tseg=(HDR+len(text)+0xfff)&~0xfff; daddr=TEXT+tseg; assert not imps or imps[0][0]==daddr,(hex(imps[0][0]),hex(daddr))
def uleb(v):
    r=b''
    while True:
        b=v&127; v>>=7
        if v: r+=bytes([b|128])
        else: return r+bytes([b])
bind=b'\x11\x51'   # dylib ordinal 1, type pointer
for a,n in imps: bind+=b'\x40_'+n.encode()+b'\0'+b'\x72'+uleb(a-daddr)+b'\x90'
bind=pad(bind+b'\0',4)
strs=b'\0'; nl=b''
for a,n in imps: nl+=struct.pack('<IBBHI',len(strs),1,0,0x100,0); strs+=b'_'+n.encode()+b'\0'
strs=pad(strs,16)
dfile=pad(data,0x1000); le=tseg+len(dfile); dvm=max(0x1000,(bss-daddr+0xfff)&~0xfff,len(dfile)); lev=daddr+dvm
link=bind+nl+strs; symo=le+len(bind); stro=symo+len(nl); sigo=(le+len(link)+15)&~15; link=pad(link,16)
ent=open(sys.argv[4],'rb').read() if len(sys.argv)>4 else b''; ent=ent and struct.pack('>II',0xfade7171,8+len(ent))+ent; sp=5 if ent else 0
npages=(sigo+0xfff)>>12; cdlen=44+len(ident)+20*(sp+npages); sigsz=(12+(16 if ent else 8)+cdlen+len(ent)+15)&~15
def seg(n,va,vs,fo,fs,mp,ip,secs=[]):
    c=struct.pack('<II16sIIIIiiII',1,56+68*len(secs),n,va,vs,fo,fs,mp,ip,len(secs),0)
    for s in secs: c+=struct.pack('<16s16sIIIIIIIII',s[0],n,s[1],s[2],s[3],2,0,0,s[4],0,0)
    return c
def strc(cmd,fix,s): b=pad(s+b'\0',4); return struct.pack('<II',cmd,8+len(fix)+len(b))+fix+b
C=[seg(b'__PAGEZERO',0,TEXT,0,0,0,0),
 seg(b'__TEXT',TEXT,tseg,0,tseg,5,5,[(b'__text',TEXT+HDR,len(text),HDR,0x80000400)]),
 seg(b'__DATA',daddr,dvm,tseg,len(dfile),3,3,[(b'__data',daddr,len(data),tseg,0)]),
 seg(b'__LINKEDIT',lev,(len(link)+sigsz+0xfff)&~0xfff,le,len(link)+sigsz,1,1),
 struct.pack('<12I',0x80000022,48,0,0,le,len(bind),0,0,0,0,0,0),
 struct.pack('<6I',2,24,symo,len(imps),stro,len(strs)),
 struct.pack('<20I',0xb,80,0,0,0,0,0,len(imps),*([0]*12)),
 strc(0xe,struct.pack('<I',12),b'/usr/lib/dyld'),
 struct.pack('<IIII17I',5,16+68,1,17,*([0]*15),syms['entry'],0),
 strc(0xc,struct.pack('<IIII',24,2,0x10000,0x10000),b'/usr/lib/libSystem.B.dylib'),
 struct.pack('<4I',0x1d,16,sigo,sigsz)]
cm=b''.join(C); h=struct.pack('<7I',0xfeedface,12,9,2,len(C),len(cm),0x85)+cm; assert len(h)<=HDR
MARK=b'iOS4Droid guest\0'; assert len(h)<=HDR-16
img=pad(h+b'\0'*(HDR-16-len(h))+MARK+text,0x1000)+dfile+link; assert len(img)==sigo,(len(img),sigo)
cd=struct.pack('>IIIIIIIIIBBBBI',0xfade0c02,cdlen,0x20001,2,44+len(ident)+20*sp,44,sp,npages,sigo,20,1,0,12,0)+ident+(hashlib.sha1(ent).digest()+bytes(80) if ent else b'')+b''.join(hashlib.sha1(img[i*4096:(i+1)*4096]).digest() for i in range(npages))
sig=struct.pack('>IIIIIII',0xfade0cc0,28+len(cd)+len(ent),2,0,28,5,28+len(cd))+cd+ent if ent else struct.pack('>IIIII',0xfade0cc0,20+len(cd),1,0,20)+cd
open(out,'wb').write(img+pad(sig,16)[:sigsz].ljust(sigsz,b'\0')); print(out,len(img)+sigsz)
