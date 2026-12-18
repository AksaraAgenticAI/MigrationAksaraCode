#!/usr/bin/env python3
"""Verify actual APK payload and execute the packaged depth model using host ORT."""
import argparse, hashlib, pathlib, struct, tempfile, zipfile
MODELS={
 "assets/camera-neural/super-resolution-10.onnx":"85f36ff88cc504a24af5e0602148bc56a8aa09a58eca8c0da2756f3e8186035e",
 "assets/camera-raw/libraw/LibRaw-0.21.5.tar.gz.bin":"a74a2e68303d3b9219f82318f935b28c5c4abd7f2c9f7dbf8faa4997c9038305",
 "assets/camera-neural/Depth-Anything-V2.onnx":"fcd4fe05c792a3c2dd455618e69a9b2ec123b51c20125398b7dd2c03f916cbda",
 "assets/camera-accelerator/realesrgan-x4plus.bin":"713ee713b0353afaa27976f0563a64a5043bd70b9bd8936c2e26e25ebcdbcddf",
 "assets/camera-neural/Real-ESRGAN-General-x4v3.onnx":"bea98dff749104082449888501454b85a05ace135c89249599caec7ef2dace23",
 "assets/camera-neural/efficientdet-lite0-int8.tflite":"0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb",
}
def elf_check(data,name,abi,symbols):
    assert data[:6]==b"\x7fELF\x02\x01",name
    assert struct.unpack_from("<H",data,18)[0]=={"arm64-v8a":183,"x86_64":62}[abi],name
    phoff=struct.unpack_from("<Q",data,32)[0]
    entsize,count=struct.unpack_from("<HH",data,54)
    loads=[struct.unpack_from("<Q",data,phoff+i*entsize+48)[0] for i in range(count)
           if struct.unpack_from("<I",data,phoff+i*entsize)[0]==1]
    assert loads and min(loads)>=16384,(name,loads)
    for symbol in symbols: assert symbol.encode()+b"\0" in data,(name,symbol)
def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk")
    parser.add_argument("--payload-only",action="store_true",help="Verify packaged bytes and JNI without host inference dependencies")
    args=parser.parse_args()
    with zipfile.ZipFile(args.apk) as apk,tempfile.TemporaryDirectory() as tmp:
        root=pathlib.Path(tmp)
        files={}
        for name,expected in MODELS.items():
            path=root/pathlib.Path(name).name; digest=hashlib.sha256()
            with apk.open(name) as src,path.open("wb") as dst:
                while chunk:=src.read(1024*1024): digest.update(chunk);dst.write(chunk)
            assert digest.hexdigest()==expected,name
            files[name]=path
        for notice in ("assets/licenses/CAMERA-VISION-UPSTREAM.md","assets/camera-raw/libraw/COPYRIGHT","assets/camera-raw/libraw/LICENSE.CDDL"):
            assert apk.getinfo(notice).file_size>0,notice
        graph=apk.read("assets/camera-accelerator/realesrgan-x4plus.param").decode().splitlines()
        assert graph[0].strip()=="7767517"
        blobs=set()
        for line in graph[2:]:
            if not line.strip():continue
            f=line.split();bottoms,tops=map(int,f[2:4]);blobs.update(f[4+bottoms:4+bottoms+tops])
        assert {"data","output"}<=blobs
        for abi in ("arm64-v8a","x86_64"):
            prefix="lib/"+abi+"/"
            accel=prefix+"libaksara_camera_accelerator.so"
            if abi=="x86_64" and accel not in apk.namelist():
                assert not any(n.startswith(prefix) for n in apk.namelist()),"Partial x86_64 packaging"
                continue
            elf_check(apk.read(accel),accel,abi,["Java_my_aksara_nativeapp_feature_chat_CameraAccelerators_openVulkan","Java_my_aksara_nativeapp_feature_chat_CameraAccelerators_tileVulkan","Java_my_aksara_nativeapp_feature_chat_CameraAccelerators_halideDetail"])
            raw=prefix+"libaksara_camera_raw.so"
            elf_check(apk.read(raw),raw,abi,["Java_my_aksara_nativeapp_feature_chat_CameraRawDeveloper_decodeNative"])
        print("Packaged camera model/source hashes, required notices, NCNN blob graph, JNI symbols and ELF alignment passed.")
        if args.payload_only:
            print("Host inference not run (payload-only mode); device runtime remains unverified.")
            return
        import numpy as np
        import onnxruntime as ort
        opts=ort.SessionOptions();opts.intra_op_num_threads=2;opts.inter_op_num_threads=1
        session=ort.InferenceSession(str(files["assets/camera-neural/Depth-Anything-V2.onnx"]),sess_options=opts,providers=["CPUExecutionProvider"])
        inputs=session.get_inputs();assert len(inputs)==1
        shape=inputs[0].shape;assert shape in ([1,3,518,518],[1,518,518,3]),shape
        assert inputs[0].type=="tensor(float)",inputs[0].type
        y,x=np.mgrid[0:518,0:518].astype(np.float32)/517
        rgb=np.stack([x,y,(x+y)/2],axis=0)[None]
        if shape[-1]==3:rgb=np.transpose(rgb,(0,2,3,1)).copy()
        result=session.run(None,{inputs[0].name:rgb})[0]
        squeezed=np.squeeze(result)
        assert squeezed.ndim==2 and all(1<=v<=1024 for v in squeezed.shape),result.shape
        assert np.isfinite(result).all() and np.ptp(result)>1e-6,"Nonfinite or constant depth"
        print("Depth CPU inference passed:",shape,"->",result.shape,"range",float(result.min()),float(result.max()))
        print("Packaged camera model hashes, NCNN blob graph, JNI symbols and ELF alignment passed.")
        print("Physical Vulkan, Halide execution and Android Media3 export still require device tests.")
if __name__=="__main__":main()
