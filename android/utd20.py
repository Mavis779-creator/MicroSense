"""Read only complete CRC-verified UTD-MHAD entries. No archive extraction to disk."""
import struct,zlib,io,re
from pathlib import Path
import numpy as np
from scipy.io import loadmat
from collections import Counter

def load(kind):
    blob=Path('build/'+kind+'20.zip').read_bytes()
    at=0;records={}
    while blob[at:at+4]==b'PK\x03\x04' and at+30<=len(blob):
        _,_,flags,method,_,_,crc,n,m,nlen,extra=struct.unpack_from('<4s5H3I2H',blob,at)
        assert not flags&8
        name=blob[at+30:at+30+nlen].decode()
        start=at+30+nlen+extra
        at=start+n
        if at>len(blob):break
        match=re.search(r'/a(\d+)_s(\d+)_t(\d+)_',name)
        if not match:continue
        key=tuple(map(int,match.groups()))
        if not 10<=key[0]<=15:continue
        b=blob[start:at]
        if method==8:b=zlib.decompress(b,-15)
        assert len(b)==m and zlib.crc32(b)==crc
        mat=loadmat(io.BytesIO(b))
        records[key]=next(v for k,v in mat.items() if not k.startswith('_'))
    return records
if __name__=='__main__':
    for kind in ('inertial','skeleton'):
        x=load(kind)
        v=next(iter(x.values()))
        print(kind,len(x),Counter(k[0] for k in x),v.shape,v.min(),v.max())
