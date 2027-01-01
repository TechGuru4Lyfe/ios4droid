# layout.py NAND DEV: head.bin, p2.txt, written.txt and version.bin for MakeRecipe, read back from the prepared store
import numpy as np,struct,sys
A,D=sys.argv[1:3]; REC=4224
L=[];v=0x50F4546A
for i in range(256):
    for k in range(763): v=(v*0x19660D+0x3C6EF35F)&0xffffffff
    L.append(v)
m={}; multi=0
for cs in range(8):
    f=np.memmap(f'{A}/bus{cs//4}-ce{cs%4}.pages',dtype=np.uint8,mode='r'); n=len(f)//REC; f=f[:n*REC].reshape(n,REC)
    s=~np.array(f[:,4096:4108]).copy().view('<u4').reshape(n,3); pp=np.arange(n); X=np.array(L,dtype=np.uint32)
    lpn=s[:,0]^X[pp%256]; usn=s[:,1]^X[(pp+1)%256]; t=(s[:,2]&0xffff)^(X[(pp+2)%256]&0xffff)
    for p in np.nonzero((t>>8==16)&(s[:,0]!=0)&(pp//128>1)&(pp//128<4091)&(lpn<4000000))[0]:
        k=int(lpn[p]); multi+=k in m; m[k]=(cs,int(p))
    if cs==0:
        for p in range(4091*128,4091*128+1): print('sign',(~f[p][:0x160]).tobytes())
def pg(k): cs,p=m[k]; f=open(f'{A}/bus{cs//4}-ce{cs%4}.pages','rb'); f.seek(p*REC); return bytes(255-b for b in f.read(4096))
ks=sorted(m); print(len(ks),'multi',multi,ks[:3],ks[-1])
runs=[];
for k in ks:
    if runs and runs[-1][1]==k: runs[-1][1]=k+1
    else: runs.append([k,k+1])
print(len(runs),runs[:6],runs[-3:])
import pickle; pickle.dump(m,open(D+'/map.pkl','wb'))
P2=struct.unpack_from('<I',pg(0),446+16+8)[0]   # the second partition's first page, from the MBR
open(D+'/head.bin','wb').write(b''.join(pg(k) for k in range(63)))
open(D+'/p2.txt','w').write(str(P2)); w=[k-P2 for k in ks if k>=P2]; open(D+'/written.txt','w').write('\n'.join(map(str,w))+'\n'); print('data pages',len(w),'sys',sum(63<=k<P2 for k in ks))
f=open(f'{A}/bus0-ce0.pages','rb'); f.seek(4091*128*REC); s=bytes(255-b for b in f.read(4096)); v=s[0x38+8:0x38+0x108]; open(D+'/version.bin','wb').write(v[:v.index(0)]); 
