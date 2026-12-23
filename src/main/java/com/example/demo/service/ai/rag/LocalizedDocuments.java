package com.example.demo.service.ai.rag;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Search-only documents. Neither labels nor evaluation questions are used for indexing. */
final class LocalizedDocuments {
    static final List<String> LANGUAGES = List.of("en", "de", "hu");

    private LocalizedDocuments() {}

    static String revision(String modelRevision, String language) {
        return HexFormat.of().formatHex(Vectors.digest().digest(
                (modelRevision + ":localized-v1:" + language).getBytes(UTF_8)));
    }

    static Map<String, Map<Long, String>> load(JdbcTemplate jdbc, String prefix) {
        var texts = new HashMap<String, Map<Long, String>>();
        jdbc.query("""
                SELECT t.product_id, t.language_code, t.description, t.search_terms
                FROM product_search_texts t JOIN demo_products p ON p.id=t.product_id
                WHERE t.source_hash=UNHEX(SHA2(JSON_ARRAY(p.name,p.category,p.description),256))
                """, rs -> {
            var text = prefix + rs.getString(3) + " " + rs.getString(4);
            texts.computeIfAbsent(rs.getString(2), key -> new HashMap<>()).put(rs.getLong(1), text);
        });
        return texts;
    }
}
