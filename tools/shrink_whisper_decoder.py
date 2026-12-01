"""Lưu token_embedding của decoder Whisper dưới dạng int8 (theo từng hàng) + DequantizeLinear.
File nhỏ đi ~60 MB; khi nạp, ONNX Runtime gập hằng số về lại fp32 nên kết quả gần như không đổi."""
import sys
import numpy as np, onnx
from onnx import helper, numpy_helper, TensorProto

src, dst = sys.argv[1], sys.argv[2]
m = onnx.load(src)
name = "textDecoder.token_embedding.weight"
init = next(i for i in m.graph.initializer if i.name == name)
w = numpy_helper.to_array(init).astype(np.float32)
scale = np.maximum(np.abs(w).max(axis=1), 1e-8) / 127.0
q = np.clip(np.round(w / scale[:, None]), -127, 127).astype(np.int8)
m.graph.initializer.remove(init)
m.graph.initializer.extend([
    numpy_helper.from_array(q, name + "_q"),
    numpy_helper.from_array(scale.astype(np.float32), name + "_scale"),
    numpy_helper.from_array(np.zeros_like(scale, dtype=np.int8), name + "_zp"),
])
m.graph.node.insert(0, helper.make_node(
    "DequantizeLinear", [name + "_q", name + "_scale", name + "_zp"], [name], axis=0))
if not any(o.domain in ("", "ai.onnx") and o.version >= 13 for o in m.opset_import):
    raise SystemExit("opset < 13: DequantizeLinear theo trục không hỗ trợ")
onnx.save(m, dst)
print("max err", float(np.abs(q * scale[:, None] - w).max()))
