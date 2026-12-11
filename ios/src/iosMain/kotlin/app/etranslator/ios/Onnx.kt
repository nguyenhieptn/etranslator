@file:OptIn(ExperimentalForeignApi::class)

package app.etranslator.ios

import cnames.structs.OrtValue
import app.etranslator.ort.xo_floats
import app.etranslator.ort.xo_free
import app.etranslator.ort.xo_load
import app.etranslator.ort.xo_meta
import app.etranslator.ort.xo_model
import app.etranslator.ort.xo_output_name
import app.etranslator.ort.xo_release
import app.etranslator.ort.xo_run
import app.etranslator.ort.xo_tensor
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.NSBundle

/** Đầu vào của [OnnxModel.run]: tensor float hoặc int64. */
sealed class Tensor(val shape: LongArray) {
    class F32(val data: FloatArray?, shape: LongArray) : Tensor(shape)
    class I64(val data: LongArray, shape: LongArray) : Tensor(shape)
}

/** Lỗi của ONNX Runtime (thông báo nguyên văn). */
class OnnxError(message: String) : Exception(message)

/**
 * Một mô hình .onnx chạy bằng ONNX Runtime 1.28.0 (API C qua các hàm xo_* trong ort.def), cùng bản với Android
 * (com.microsoft.onnxruntime 1.28.0): ngưỡng của cổng ngôn ngữ chỉnh theo điểm của đúng bản này.
 * Không thread-safe: mỗi mô hình chỉ dùng trên một luồng tại một thời điểm (người gọi tự khóa).
 */
class OnnxModel(path: String, threads: Int) {
    private val model: CPointer<xo_model>

    init {
        model = memScoped {
            val err = allocArray<ByteVar>(ERR)
            err[0] = 0
            xo_load(path, threads, err, ERR.toULong()) ?: throw OnnxError(err.toKString().ifEmpty { "load failed" })
        }
    }

    fun meta(key: String): String? = memScoped {
        val out = allocArray<ByteVar>(META)
        val n = xo_meta(model, key.cstr.ptr, out, META.toULong())
        if (n < 0) null else out.readBytes(n).decodeToString()
    }

    fun outputName(i: Int): String = memScoped {
        val out = allocArray<ByteVar>(256)
        val n = xo_output_name(model, i, out, 256u)
        if (n < 0) throw OnnxError("no output $i")
        out.readBytes(n).decodeToString()
    }

    /**
     * Chạy mô hình, trả về dữ liệu float của từng đầu ra trong [outputs]. [extra]: đầu vào là OrtValue sẵn có
     * (người gọi vẫn giữ và tự giải phóng).
     */
    fun run(
        inputs: Map<String, Tensor>, outputs: List<String>, extra: Map<String, CPointer<OrtValue>> = emptyMap(),
    ): List<FloatArray> {
        val values = runRaw(inputs, outputs, extra)
        try {
            return values.map { floats(it) }
        } finally {
            values.forEach { xo_release(it) }
        }
    }

    /**
     * Như [run] nhưng trả về OrtValue (người gọi giải phóng bằng [release]) để đưa thẳng làm đầu vào mô hình khác
     * mà không chép ra Kotlin (vd. n_layer_cross_k/v từ encoder sang decoder của Whisper).
     */
    fun runRaw(inputs: Map<String, Tensor>, outputs: List<String>, extra: Map<String, CPointer<OrtValue>> = emptyMap()): List<CPointer<OrtValue>> {
        val made = ArrayList<CPointer<OrtValue>>()
        try {
            memScoped {
                val err = allocArray<ByteVar>(ERR)
                err[0] = 0
                for ((_, t) in inputs) made += tensor(t)
                val names = inputs.keys.toList() + extra.keys
                val vals = made + extra.values
                val inNames = allocArray<CPointerVar<ByteVar>>(names.size)
                names.forEachIndexed { i, n -> inNames[i] = n.cstr.ptr }
                val ins = allocArray<CPointerVar<OrtValue>>(vals.size)
                vals.forEachIndexed { i, v -> ins[i] = v }
                val outNames = allocArray<CPointerVar<ByteVar>>(outputs.size)
                outputs.forEachIndexed { i, n -> outNames[i] = n.cstr.ptr }
                val outs = allocArray<CPointerVar<OrtValue>>(outputs.size)
                if (xo_run(model, inNames, ins, names.size, outNames, outs, outputs.size, err, ERR.toULong()) != 0) {
                    throw OnnxError(err.toKString())
                }
                return outputs.indices.map { outs[it] ?: throw OnnxError("missing output ${outputs[it]}") }
            }
        } finally {
            made.forEach { xo_release(it) }
        }
    }

    fun close() = xo_free(model)

    companion object {
        private const val ERR = 512
        private const val META = 1 shl 16

        fun release(v: CPointer<OrtValue>) = xo_release(v)

        fun floats(v: CPointer<OrtValue>): FloatArray = memScoped {
            val count = alloc<LongVar>()
            val p = xo_floats(v, count.ptr) ?: throw OnnxError("output is not a float tensor")
            val n = count.value.toInt()
            FloatArray(n) { p[it] }
        }

        fun tensor(t: Tensor): CPointer<OrtValue> = memScoped {
            val err = allocArray<ByteVar>(ERR)
            err[0] = 0
            val rank = t.shape.size
            t.shape.usePinned { shape ->
                when (t) {
                    is Tensor.F32 -> {
                        val d = t.data
                        if (d == null || d.isEmpty()) xo_tensor(0, null, shape.addressOf(0), rank, err, ERR.toULong())
                        else d.usePinned { xo_tensor(0, it.addressOf(0), shape.addressOf(0), rank, err, ERR.toULong()) }
                    }
                    is Tensor.I64 -> t.data.usePinned {
                        xo_tensor(1, it.addressOf(0), shape.addressOf(0), rank, err, ERR.toULong())
                    }
                }
            } ?: throw OnnxError(err.toKString())
        }

        /** Đường dẫn của mô hình trong bundle app (vd. "lid/ecapa.fp16.onnx"), null nếu không có. */
        fun bundled(rel: String): String? {
            val dir = rel.substringBeforeLast('/', "")
            val file = rel.substringAfterLast('/')
            return NSBundle.mainBundle.pathForResource(
                file.substringBeforeLast('.'), ofType = file.substringAfterLast('.'),
                inDirectory = dir.ifEmpty { null },
            )
        }
    }
}
