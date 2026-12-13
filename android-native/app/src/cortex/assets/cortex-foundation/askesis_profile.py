"""Owner-locked Maximum Scale architectures. Historic POC artifacts are not inputs."""
import os
PROFILE = os.environ.get("ASKESIS_PROFILE", "train_v1")
if PROFILE != "train_v1":
    raise ValueError("Maximum Scale uses train_v1 only")
ROWS = 125000
ARTIFACT_PROFILE = "maximum_v1"
HIDDEN = (0, 1024, 4096, 8096, 10256)
ARCHITECTURES = {
    0: (384, 1),
    1024: (384, 1024, 2056, 1),
    4096: (384, 4096, 2056, 1),
    8096: (384, 8096, 2056, 2056, 2056, 1),
    10256: (384, 10256, 2056, 2056, 2056, 2056, 1),
}
SPLIT_COUNTS = {"train":100000,"validation":10000,"test":10000,"adversarial":5000}

def layers(hidden):
    return ARCHITECTURES[hidden]

def name(hidden):
    layers(hidden)
    return "linear385" if hidden == 0 else "mlp"+str(hidden)+"_maximum"

def shapes(hidden):
    dims=layers(hidden)
    return {key:shape for i,(a,b) in enumerate(zip(dims,dims[1:]),1)
            for key,shape in ((f"W{i}",(a,b)),(f"b{i}",(b,)))}

def parameters(hidden):
    return sum((a+1)*b for a,b in zip(layers(hidden),layers(hidden)[1:]))
