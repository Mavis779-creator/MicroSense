"""Convert BFRBAnticipationDataset and manual Apple Watch clips into read-only test fixtures.
Original datasets are not redistributed. Call with paths to data/ and the manual CSV directory."""
import sys,struct
from pathlib import Path
import pandas as pd
import numpy as np
from collections import Counter

root=Path(sys.argv[1]) if len(sys.argv)>1 else Path('build/bfrb14/BFRB_Detection_Data/data')
apple=Path(sys.argv[2]) if len(sys.argv)>2 else Path('build/apple14')
def offset(v):return 60000*int(v)+round((v-int(v))*100)*1000
def read(f):
 a=pd.read_csv(f,usecols=['timestamp','x','y','z']).dropna()
 return a.groupby('timestamp').mean().sort_index()
def clip(signals,t,n):
 grid=t+np.arange(150*n)*20
 cols=[]
 for sensor in signals:
    tm=sensor.index.to_numpy()
    l=np.searchsorted(tm,grid[0],side='right')-1;r=np.searchsorted(tm,grid[-1])
    if l<0 or r>=len(tm) or np.diff(tm[l:r+1]).max()>240:return None
    for xyz in sensor.to_numpy()[l:r+1].T:cols.append(np.interp(grid,tm[l:r+1],xyz))
 arr=np.array(cols).T.copy();arr[:,:3]/=9.80665
 return arr
def write(i,tag,x):
 out.write(struct.pack('>iii',i,tag,len(x)//150))
 out.write(x.astype('>f4').tobytes());count[tag]+=1
count=Counter()
with open('build/ext14.bin','wb') as out:
 for path in sorted(root.glob('exp-*')):
    i=int(path.name.split('-')[1])
    data=pd.read_csv(path/'timestamps.csv')
    t0=int(data.start.iloc[0])
    signals=[read(path/f) for f in ['accLabeled.csv','gyrLabeled.csv']]
    periods=[(t0+offset(v.start),t0+offset(v.end),v.label,v.hand) for v in data.iloc[1:].itertuples()]
    for a,b,kind,hand in periods:
        if kind=='nail biting':
            controls=[]
            for start,end,k,_ in periods:
                if not pd.isna(k) or end>=a or end-start<15000:continue
                for t in range(start+2000,end-12000,3000):
                    if any(not pd.isna(kk) and s<t+12000 and e>t for s,e,kk,_ in periods):continue
                    x=clip(signals,t,4)
                    if x is not None:controls.append(x);break
                if len(controls)==3:break
            target=clip(signals,a,4)
            if target is None or len(controls)!=3:print('unusable calibration',i);continue
            write(i,0,np.vstack([target,*controls]))
            for t in range(a+12000,b-2999,3000):
                x=clip(signals,t,1)
                if x is not None:write(i,1,x)
            print(i,'nail seconds',(b-a)/1000)
    for a,b,kind,hand in periods:
        if kind!='face touching' or hand not in ('n','b'):continue
        if b-a<3000:continue
        x=clip(signals,a,(b-a)//3000)
        if x is not None:write(i,2,x)
 for path in sorted(apple.glob('*.csv')):
    df=pd.read_csv(path)
    if len(df)!=150:continue
    a=df.iloc[:,5:8].to_numpy();g=np.rad2deg(df.iloc[:,11:14].to_numpy())
    if np.isfinite(a).all() and np.isfinite(g).all():write(0,3,np.c_[a,g])
 print(count)
