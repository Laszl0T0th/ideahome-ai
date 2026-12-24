package com.example.demo.service.ai.rag;

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.*;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.*;

import java.io.IOException;
import java.nio.file.Files;
import java.security.DigestInputStream;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;

final class LocalModel implements EmbeddingModel, AutoCloseable {
    private final OrtEnvironment environment;
    private final OrtSession session;
    private final HuggingFaceTokenizer tokenizer;
    private final int dimensions;
    final String revision;
    private final java.util.function.IntConsumer tokenCounter;

    LocalModel(RagProperties config) throws IOException, OrtException {
        this(config, count -> {});
    }

    LocalModel(RagProperties config, java.util.function.IntConsumer tokenCounter) throws IOException, OrtException {
        this.tokenCounter = tokenCounter;
        dimensions = config.getDimensions();
        if (dimensions < 1 || dimensions > 8192) throw new IllegalArgumentException("Invalid dimension");
        var model = config.getDirectory().resolve("model.onnx");
        var tokens = config.getDirectory().resolve("tokenizer.json");
        var digest = Vectors.digest();
        digest.update(("mean-v1\0" + config.getQueryPrefix() + "\0" + config.getPassagePrefix()).getBytes(UTF_8));
        for (var file : List.of(model, tokens)) {
            try (var in = new DigestInputStream(Files.newInputStream(file), digest)) {
                in.transferTo(java.io.OutputStream.nullOutputStream());
            }
        }
        revision = HexFormat.of().formatHex(digest.digest());
        environment = OrtEnvironment.getEnvironment();
        tokenizer = HuggingFaceTokenizer.newInstance(tokens, Map.of("maxLength", "512"));
        try (var options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(2);
            session = environment.createSession(model.toString(), options);
        } catch (OrtException | RuntimeException failure) {
            tokenizer.close();
            throw failure;
        }
    }

    @Override public int dimensions() { return dimensions; }

    @Override public float[] embed(Document document) {
        return embed(Objects.requireNonNull(document.getText()));
    }

    @Override public EmbeddingResponse call(EmbeddingRequest request) {
        var embeddings = new ArrayList<Embedding>();
        for (var text : request.getInstructions()) {
            embeddings.add(new Embedding(infer(text), embeddings.size()));
        }
        return new EmbeddingResponse(embeddings);
    }

    private float[] infer(String text) {
        var encoding = tokenizer.encode(text);
        long[] mask = encoding.getAttentionMask();
        try (var ids = tensor(encoding.getIds());
             var attention = tensor(mask);
             var types = tensor(encoding.getTypeIds())) {
            var inputs = new HashMap<>(Map.of("input_ids", ids, "attention_mask", attention));
            if (session.getInputNames().contains("token_type_ids")) inputs.put("token_type_ids", types);
            try (var output = session.run(inputs)) {
                var hidden = ((float[][][]) output.get(0).getValue())[0];
                if (hidden.length != mask.length || hidden[0].length != dimensions)
                    throw new IllegalArgumentException("Unexpected model output");
                // L2 normalization cancels the mean pooling divisor.
                var sum = new float[dimensions];
                for (int i = 0; i < mask.length; i++) {
                    if (mask[i] == 0) continue;
                    for (int j = 0; j < dimensions; j++) sum[j] += hidden[i][j];
                }
                tokenCounter.accept((int) Arrays.stream(mask).sum());
                return Vectors.normalize(sum);
            }
        } catch (OrtException failure) {
            throw new IllegalStateException("Local inference failed", failure);
        }
    }

    private OnnxTensor tensor(long[] values) throws OrtException {
        return OnnxTensor.createTensor(environment, new long[][] {values});
    }

    @Override public void close() throws OrtException {
        tokenizer.close();
        session.close();
    }
}
