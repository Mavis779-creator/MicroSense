"""Synthetic transport fixtures only; never merged with participant data."""
import uuid, json, tempfile, sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from paired19 import evaluate
with tempfile.TemporaryDirectory() as d:
    f=Path(d)/'fixture.jsonl'
    with open(f,'w',encoding='utf8') as out:
        for i in range(3):
            pid=str(uuid.uuid4())
            for k in (0,7,8,15):
                row=dict(schema=1,id=str(uuid.uuid4()),participant=pid,side='L',label=k,
                    rttMs=80,imu=[(i*20+k+j)%101 for j in range(900)],faceFrames=11,handFrames=11,
                    frames=[[t,30,0,80,80,80,95,.5] for t in range(-3000,1,300)])
                print(json.dumps(row),file=out)
        print(json.dumps(row),file=out)
        print('{}',file=out)
    import io,contextlib
    buf=io.StringIO()
    with contextlib.redirect_stdout(buf):evaluate([f])
    assert 'accepted 12 invalid 1 duplicates 1' in buf.getvalue()
    assert 'wrist precision' in buf.getvalue() and 'paired precision' in buf.getvalue()
    print("PASS synthetic paired parser, deduplication and participant split")
