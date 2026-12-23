"""Extract right forearm drinking intervals plus natural context from UCI OPPORTUNITY."""
import zipfile,sys,struct
from pathlib import Path
import numpy as np
import pandas as pd
src=Path(sys.argv[1]) if len(sys.argv)>1 else Path('build/opp.zip')
total=valid=0
with zipfile.ZipFile(src) as z,open('build/drink13.bin','wb') as out:
 for path in sorted(z.namelist()):
    if not path.endswith('.dat') or '/dataset/S' not in path:continue
    with z.open(path) as f:
        data=pd.read_csv(f,sep=' ',header=None,usecols=[0,*range(63,69),249]).to_numpy()
    times=data[:,0];label=data[:,-1]==407521
    edges=np.diff(np.r_[0,label.astype(int),0])
    for i,j in zip(np.where(edges==1)[0],np.where(edges==-1)[0]):
        total+=1
        if j>=len(data) or times[j]-times[i]<500: continue
        duration=times[j]-times[i]
        # Require 12 s of actual prior activity. Anchor the first fresh decision 3 s after onset.
        grid=np.arange(-12000,3000*np.ceil(duration/3000)+3000,20)+times[i]
        t=times.searchsorted(grid)
        if min(t)<1 or max(t)>=len(times): continue
        x=data[t[0]-1:t[-1]+1,:7]
        x=x[np.isfinite(x).all(1)]
        if len(x)<2 or x[0,0]>grid[0] or x[-1,0]<grid[-1] or np.max(np.diff(x[:,0]))>100 or np.min(np.diff(x[:,0]))<=0:continue
        raw=np.stack([np.interp(grid,x[:,0],col) for col in x[:,1:].T],axis=1)/1000
        out.write(struct.pack('>iii',int(path.split('/')[-1][1]),int(duration),len(raw)//150))
        out.write(raw.astype('>f4').tobytes())
        valid+=1
print(total,valid)
