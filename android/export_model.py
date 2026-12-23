"""Export the supplied synthetic HabitNet only. Fold BatchNorm into each convolution."""
from pathlib import Path
import struct
import sys
import torch

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT.parent / "model/src"))
from microsense.export import load_checkpoint

torch.set_num_threads(1)
p = load_checkpoint(ROOT.parent / "model/artifacts/habit_smoke.pt")
net = p["model"].eval()
assert p["metadata"]["dataset"] == "synthetic_habit"
assert tuple(p["model_config"]["dilations"]) == (1,2,4,8)
assert p["labels"] == ["staying_still","nail_biting","face_touch","eating","smoking","hand_tapping"]
mean, std = [torch.tensor(p["channel_"+k]) for k in ("mean","std")]
assert torch.all(std > 0)

def put(out,*tensors):
    for tensor in tensors:
        out.write(tensor.detach().numpy().astype(">f4").tobytes())

def conv(out,layer,bn):
    fused = torch.nn.utils.fuse_conv_bn_eval(layer,bn)
    put(out,fused.weight, fused.bias)

with (ROOT / "assets/habit.bin").open("wb") as out:
    out.write(b"MSH1")
    put(out,mean,std)
    enc = net.encoder
    conv(out, enc.stem.conv, enc.stem.norm)
    for block in enc.blocks:
        conv(out,block.conv1,block.norm1)
        conv(out,block.conv2,block.norm2)
    for head in (net.activity_head,net.gate_head):
        for i in (0,3):
            put(out,head.layers[i].weight,head.layers[i].bias)

with torch.no_grad(), (ROOT / "tests/reference.bin").open("wb") as out:
    torch.manual_seed(321)
    x = torch.randn(10,150,6) * std + mean
    x[0] = 0
    x[1] = mean
    x[2,:,2] = 1
    output = net((x-mean)/std)
    for row,a,g in zip(x,output["activity_logits"],output["gate_logits"]):
        put(out,row,a.softmax(-1),g.softmax(-1))
print("Exported model and 10 PyTorch parity windows.")
