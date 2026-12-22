package com.example.demo.service.ai.rag;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

final class Vectors {
    private Vectors() {}

    static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static double dot(float[] a, float[] b) {
        if (a.length != b.length || a.length == 0) throw new IllegalArgumentException("Dimension mismatch");
        double sum = 0;
        for (int i = 0; i < a.length; i++) sum += (double) a[i] * b[i];
        return sum;
    }

    static float[] normalize(float[] vector) {
        double norm = Math.sqrt(dot(vector, vector));
        if (!Double.isFinite(norm) || norm == 0) throw new IllegalArgumentException("Invalid vector");
        for (int i = 0; i < vector.length; i++) vector[i] /= norm;
        return vector;
    }

    static byte[] encode(float[] vector) {
        var bytes = ByteBuffer.allocate(vector.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        bytes.asFloatBuffer().put(vector);
        return bytes.array();
    }

    static float[] decode(byte[] bytes, int dimensions) {
        if (bytes.length != dimensions * Float.BYTES) throw new IllegalArgumentException("Invalid vector size");
        float[] values = new float[dimensions];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(values);
        return normalize(values);
    }
}
