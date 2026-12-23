package com.example.demo.service.ai.rag;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.testcontainers.mysql.MySQLContainer;

import static org.assertj.core.api.Assertions.*;

class MySqlStorageTest {
    @Test
    @EnabledIfSystemProperty(named = "rag.mysql", matches = "true")
    void migratesAndIsolatesModelRevisions() {
        try (var mysql = new MySQLContainer("mysql:8.0.46")) {
            mysql.start();
            var source = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            var jdbc = new JdbcTemplate(source);
            jdbc.execute("CREATE TABLE demo_products(id BIGINT PRIMARY KEY)");
            jdbc.update("INSERT INTO demo_products VALUES (1)");
            var migration = new ResourceDatabasePopulator(new FileSystemResource("db/001-rag.sql"),
                    new FileSystemResource("db/002-demo-evaluation.sql"),
                    new FileSystemResource("db/003-evaluation-products.sql"),
                    new FileSystemResource("db/004-rag-evaluation-runs.sql"));
            migration.setSqlScriptEncoding("UTF-8");
            migration.execute(source);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM rag_evaluation_cases", Integer.class)).isEqualTo(185);
            String insert = """
                    INSERT INTO product_embeddings(product_id,model_name,revision,dimensions,content_hash,embedding)
                    VALUES (1,'local',?,?,?,?)
                    """;
            for (int size : new int[]{384,768,1024}) {
                float[] vector = new float[size];
                vector[0] = 1;
                var bytes = Vectors.encode(vector);
                jdbc.update(insert, "v1", size, new byte[32], bytes);
                assertThat(jdbc.queryForObject("SELECT embedding FROM product_embeddings WHERE dimensions=?",
                        byte[].class, size)).isEqualTo(bytes);
                assertThatThrownBy(() -> jdbc.update(insert,"v2",size,new byte[32],new byte[1]))
                        .isInstanceOf(DataAccessException.class);
            }
            jdbc.update("DELETE FROM demo_products WHERE id=1");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_embeddings", Integer.class)).isZero();
        }
    }
}
