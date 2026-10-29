package com.foxcode.mymusik

import java.nio.ByteBuffer
import java.nio.ByteOrder

object EmbeddingCodec {
    fun encode(values: FloatArray?): ByteArray? {
        if (values == null) return null
        val buffer = ByteBuffer.allocate(values.size * Float.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
        values.forEach(buffer::putFloat)
        return buffer.array()
    }

    fun decode(bytes: ByteArray?): FloatArray? {
        if (bytes == null || bytes.isEmpty()) return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val result = FloatArray(bytes.size / Float.SIZE_BYTES)
        for (i in result.indices) {
            result[i] = buffer.getFloat()
        }
        return result
    }
}
