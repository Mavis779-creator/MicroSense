"""StresSense V1 Qadir et al. CC BY 4.0 https://doi.org/10.17632/2dn3hpbm5m.1
Personal calibration prefix only, disjoint by subject from classifier development identifiers.
"""
import pandas as pd,numpy as np,struct,hashlib,sys
from pathlib import Path
f=Path(sys.argv[1]) if len(sys.argv)>1 else Path('build/stresSense.csv')
assert hashlib.sha256(f.read_bytes()).hexdigest()=='eb7c7e4f5b9a576894ac757f9a7ca6a61b30a92140d3b82f3db2984094ab5cd6'
d=pd.read_csv(f)
def chunks(x):
    return x[:len(x)//150*150].reshape(-1,150,6)
def key(x):return hashlib.sha256(x.astype('>f4').tobytes()).digest()
# Optional second argument points to the unchanged ADAM-Sense CSV.
sys.argv=sys.argv[:1]+sys.argv[2:3]
from train_wrist import w as adam
seen=set(map(key,adam))
codes=['Nail_Biting','Face_Touch','Eating','Staying_Still','Smoking']
n=dup=people=0
with open('build/stress16.bin','wb') as out:
    for u,person in d.groupby('User'):
        runs={}
        for name,group in person.groupby('Activity'):
            assert np.all(np.diff(group.index)==1)
            x=group.iloc[:,1:7].to_numpy(float)
            x[:,:3]/=9.80665
            x[:,3:]=np.rad2deg(x[:,3:])
            assert np.isfinite(x).all()
            runs[name]=chunks(x)
        if any(k not in runs or len(runs[k])<5 for k in codes[:4]):continue
        people+=1
        for j,k in enumerate(codes):
            if k not in runs:continue
            rows=runs[k]
            out.write(struct.pack('>iii',int(u),j,len(rows)))
            for x in rows:
                h=key(x);dup+=int(h in seen);seen.add(h);n+=1
                out.write(x.astype('>f4').tobytes())
print('people, windows, duplicate',people,n,dup)
