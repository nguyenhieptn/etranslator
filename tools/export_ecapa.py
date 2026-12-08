"""Xuất bộ nhận diện ngôn ngữ VoxLingua107 ECAPA (SpeechBrain, Apache-2.0) sang ONNX cho app (lang/EcapaLid.kt).

Đầu vào mô hình: log-mel 60 kênh kiểu SpeechBrain `Fbank` [1, T, 60] (app tự tính ở lang/EcapaFbank.kt); trong mô hình:
trừ trung bình theo câu (InputNormalization "sentence") -> ECAPA-TDNN -> bộ phân loại -> log_softmax 107 ngôn ngữ.
Mã ngôn ngữ theo thứ tự đầu ra nằm trong metadata `language_codes`.

Trọng số lưu fp16 (85 MB -> ~43 MB) kèm nút Cast về fp32: khi nạp, ONNX Runtime gập hằng số nên vẫn tính bằng fp32,
tốc độ như bản fp32. Script in ra độ lệch so với PyTorch.

Chạy (cần mạng để tải mô hình từ Hugging Face lần đầu):
  uv run -q --no-project -p 3.12 --with torch==2.8.0 --with torchaudio==2.8.0 --with speechbrain==1.1.2 \
    --with onnx --with onnxruntime==1.28.0 --with numpy \
    python tools/export_ecapa.py app/src/main/assets/lid [--fixtures app/src/test/resources]
--fixtures: sinh số liệu cho EcapaFbankTest / EcapaLidTest (tín hiệu thử + vad_test.wav, không có dữ liệu riêng tư).
"""
import argparse, math, os, tempfile, time, wave
import numpy as np, onnx, onnxruntime as ort, torch
from onnx import TensorProto, helper, numpy_helper
from speechbrain.inference.classifiers import EncoderClassifier

ap = argparse.ArgumentParser()
ap.add_argument("out_dir")
ap.add_argument("--fixtures")
args = ap.parse_args()
cache = tempfile.mkdtemp(prefix="ecapa-")
ec = EncoderClassifier.from_hparams(source="speechbrain/lang-id-voxlingua107-ecapa", savedir=cache,
                                    run_opts={"device": "cpu"})
codes = [None] * len(ec.hparams.label_encoder.lab2ind)
for lab, i in ec.hparams.label_encoder.lab2ind.items():
    codes[i] = lab.split(":")[0].strip()


class Net(torch.nn.Module):
    def __init__(self):
        super().__init__()
        self.emb = ec.mods.embedding_model
        self.cls = ec.mods.classifier

    def forward(self, feats):  # [1, T, 60]
        x = feats - feats.mean(dim=1, keepdim=True)
        return torch.log_softmax(self.cls(self.emb(x)).squeeze(1), -1)


net = Net().eval()
torch.manual_seed(0)
probe = ec.mods.compute_features(torch.randn(1, 48000) * 0.05)
fp32 = os.path.join(cache, "ecapa.fp32.onnx")
torch.onnx.export(net, (probe,), fp32, input_names=["feats"], output_names=["logp"],
                  dynamic_axes={"feats": {1: "T"}}, opset_version=17, dynamo=False)

# Trọng số fp16 + Cast: chỉ các tensor float lớn (bias/tham số nhỏ giữ fp32).
m = onnx.load(fp32)
keep, casts = [], []
for init in m.graph.initializer:
    if init.data_type == TensorProto.FLOAT and math.prod(init.dims) >= 256:
        h = numpy_helper.from_array(numpy_helper.to_array(init).astype(np.float16), init.name + "__fp16")
        keep.append(h)
        casts.append(helper.make_node("Cast", [h.name], [init.name], to=TensorProto.FLOAT, name=init.name + "__cast"))
    else:
        keep.append(init)
del m.graph.initializer[:]
m.graph.initializer.extend(keep)
for i, n in enumerate(casts):
    m.graph.node.insert(i, n)
for k, v in {"language_codes": ",".join(codes), "n_mels": "60",
             "source": "speechbrain/lang-id-voxlingua107-ecapa (Apache-2.0), tools/export_ecapa.py"}.items():
    m.metadata_props.add(key=k, value=v)
onnx.checker.check_model(m)
dst = os.path.join(args.out_dir, "ecapa.fp16.onnx")
onnx.save(m, dst)

so = ort.SessionOptions()
so.intra_op_num_threads = 2
sess = ort.InferenceSession(dst, so, providers=["CPUExecutionProvider"])
ref32 = ort.InferenceSession(fp32, so, providers=["CPUExecutionProvider"])
worst = 0.0
for T in (101, 201, 301):
    x = np.random.RandomState(T).randn(1, T, 60).astype(np.float32) * 3 - 10
    with torch.no_grad():
        want = net(torch.from_numpy(x))[0].numpy()
    got = sess.run(None, {"feats": x})[0][0]
    worst = max(worst, float(np.abs(got - want).max()))
    t0 = time.time()
    for _ in range(10):
        sess.run(None, {"feats": x})
    t16 = (time.time() - t0) / 10
    t0 = time.time()
    for _ in range(10):
        ref32.run(None, {"feats": x})
    print(f"T={T}: fp16-lưu {1000 * t16:.1f} ms, fp32 {1000 * (time.time() - t0) / 10:.1f} ms (2 luồng)")
print(f"{dst}: {os.path.getsize(dst) / 1e6:.1f} MB (fp32 {os.path.getsize(fp32) / 1e6:.1f} MB), "
      f"lệch log-xác suất so với PyTorch tối đa {worst:.4f}")


def test_signal(n):
    """Giống testSignal() trong WhisperFbankTest.kt."""
    st, out = 12345, np.empty(n, np.float32)
    for i in range(n):
        st = (st * 1103515245 + 12345) % (1 << 31)
        t = i / 16000.0
        out[i] = np.float32(0.3 * math.sin(2 * math.pi * 440 * t)
                            + 0.2 * math.sin(2 * math.pi * (300 + 1500 * t) * t + 0.5)
                            + 0.05 * (st / float(1 << 31) - 0.5))
    return out


if args.fixtures:
    with torch.no_grad():
        f = ec.mods.compute_features(torch.from_numpy(test_signal(24000))[None])[0].numpy()
    rows = [0, 1, 2, 3, 75, 147, 148, 149, 150]
    with open(os.path.join(args.fixtures, "ecapa_fbank_expected.txt"), "w") as fh:
        fh.write("# SpeechBrain Fbank(n_mels=60) cho testSignal(24000) (WhisperFbankTest.kt); sinh bởi tools/export_ecapa.py\n")
        fh.write(f"frames {f.shape[0]}\n")
        for r in rows:
            fh.write(f"{r} " + " ".join(f"{v:.5f}" for v in f[r]) + "\n")
    with wave.open(os.path.join(args.fixtures, "vad_test.wav")) as w:
        pcm = np.frombuffer(w.readframes(w.getnframes()), "<i2").astype(np.float32) / 32768
    with open(os.path.join(args.fixtures, "ecapa_lid_expected.txt"), "w") as fh:
        fh.write("# log-xác suất ECAPA (assets/lid/ecapa.fp16.onnx, onnxruntime 1.28.0) cho các cửa sổ của vad_test.wav,\n")
        fh.write("# đặc trưng SpeechBrain; dòng 'window <bắt đầu ms> <dài ms>' rồi '<mã> <log-xác suất>' giảm dần.\n")
        for start, ms in ((0, 3000), (3000, 3000), (6000, 3000), (8000, 1000)):
            a = pcm[start * 16:(start + ms) * 16]
            with torch.no_grad():
                feats = ec.mods.compute_features(torch.from_numpy(a)[None]).numpy()
            lp = sess.run(None, {"feats": feats})[0][0]
            fh.write(f"window {start} {ms}\n")
            for i in np.argsort(-lp):
                fh.write(f"{codes[i]} {lp[i]:.5f}\n")
            print(f"vad_test.wav {start}+{ms} ms: top {[codes[i] for i in np.argsort(-lp)[:3]]}")
