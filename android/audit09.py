"""Check both misses against the raw windows and archived v0.8 scores."""
from train_wrist import *
a = np.fromfile(ROOT / 'build/replay08.bin', dtype=[
    ('i','>i4'),('label','?'),('score','>f8'),('near','>f8'),('raw','>f4',(150,6))])
idx = a['i']
assert np.array_equal(w[idx],a['raw'])
assert np.array_equal(w[2427:2863], w[2863:3299])
assert np.array_equal(w[2554:2593], w[2990:3029])
for start,end in [(2554,2592),(2986,3028)]:
    part=a[(idx>=start)&(idx<=end)]
    assert len(part)==end-start+1 and part['label'].all()
    above=part['i'][part['score']>=.55]
    assert above.tolist()==[end]
    print(start,end,len(part),np.median(part['score']),max(part['score']),above)
for uid in np.unique(groups):
    data=w[groups==uid]
    print(uid,len(data),len(set(hashlib.sha256(v.tobytes()).digest() for v in data)))
