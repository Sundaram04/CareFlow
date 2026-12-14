package com.careflow.ai;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class EmbeddingGateway {
    private static final Pattern WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Set<String> STOP = Set.of("a", "an", "and", "are", "at", "be", "can", "for", "from", "how",
            "is", "of", "on", "or", "should", "the", "to", "when", "who", "will", "with");
    private final EmbeddingModel model;
    private final String modelName;

    public EmbeddingGateway(ObjectProvider<EmbeddingModel> provider, @Value("${spring.ai.openai.embedding.options.model}") String modelName) {
        this.model = provider.getIfAvailable();
        this.modelName = modelName;
    }

    public float[] embed(String text) {
        if (model != null) return model.embed(text);
        float[] vector = new float[1024];
        for (String token : WORD.split(text.toLowerCase(Locale.ROOT))) {
            if (token.length() < 3 || STOP.contains(token)) continue;
            String term = canonical(token);
            int hash = term.hashCode();
            int index = Math.floorMod(hash ^ (hash >>> 13), vector.length);
            vector[index] += (hash & 1024) == 0 ? 1 : -1;
        }
        return vector;
    }

    private static String canonical(String token) {
        if (token.startsWith("escalat")) return "escalate";
        if (token.startsWith("approv")) return "approve";
        if (token.equals("caregivers")) return "caregiver";
        return token;
    }

    public boolean semanticModelConfigured() { return model != null; }

    String profile() { return model == null ? "demo-token-vector-v1" : "openai:" + modelName; }

    static String pgVector(float[] values) {
        StringBuilder output = new StringBuilder("[");
        for (float value : values) {
            if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid embedding");
            if (output.length() > 1) output.append(',');
            output.append(value);
        }
        return output.append(']').toString();
    }
}
