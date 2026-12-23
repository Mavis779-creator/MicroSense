from pathlib import Path
import numpy as np,pandas as pd,struct,collections,hashlib
seen=set()
labels=collections.Counter()
with open('build/hold15.bin','wb') as out, open("hold15-inputs.txt","w",encoding="utf8") as log:
    for f in sorted(Path('build/hold15').glob('*/*.csv')):
        df=pd.read_csv(f)
        values=np.c_[df.iloc[:,5:8].values,np.rad2deg(df.iloc[:,11:14].values)].astype('>f4')
        if values.shape!=(150,6) or not np.isfinite(values).all():continue
        blob=values.tobytes()
        digest=hashlib.sha256(blob).hexdigest()
        if digest in seen:continue
        seen.add(digest)
        labels[df.label.iloc[0]]+=1
        out.write(struct.pack('>i',int(f.parent.name))+blob)
        print(f.parent.name,f.name,digest,file=log)
print(labels)
