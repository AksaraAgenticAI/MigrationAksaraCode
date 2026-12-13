import os
from pathlib import Path

PROFILE = os.environ.get("ASKESIS_PROFILE", "train_20k")
if PROFILE not in ("train_20k", "train_v1"):
    raise ValueError("Unknown Askesis profile")
ROWS = 20000 if PROFILE == "train_20k" else 125000
HIDDEN = (0, 256, 512, 1024, 2056)
SPLIT_COUNTS = {"train":100000,"validation":10000,"test":10000,"adversarial":5000}

def name(hidden):
    if hidden not in HIDDEN: raise ValueError("Unsupported architecture")
    return "linear385" if hidden == 0 else "mlp" + str(386*hidden+1)

def shapes(hidden):
    return {"W":(384,1),"b":(1,)} if hidden==0 else {"W1":(384,hidden),"b1":(hidden,),"W2":(hidden,1),"b2":(1,)}
