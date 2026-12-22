CREATE TABLE product_embeddings (
    product_id BIGINT NOT NULL,
    model_name VARCHAR(191) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision CHAR(64) CHARACTER SET ascii NOT NULL,
    dimensions INT NOT NULL,
    content_hash BINARY(32) NOT NULL,
    embedding BLOB NOT NULL,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (model_name, revision, dimensions, product_id),
    FOREIGN KEY (product_id) REFERENCES demo_products(id) ON DELETE CASCADE,
    CHECK (dimensions BETWEEN 1 AND 8192),
    CHECK (OCTET_LENGTH(embedding) = dimensions * 4)
) ENGINE=InnoDB;

CREATE TABLE rag_evaluation_cases (
    case_id VARCHAR(64) PRIMARY KEY,
    dataset_version VARCHAR(32) NOT NULL,
    language_code ENUM('en','de','hu') NOT NULL,
    scenario ENUM('semantic','price','comparison','followup','negative') NOT NULL,
    partition_name ENUM('development','test') NOT NULL,
    question VARCHAR(1000) NOT NULL,
    previous_products JSON NOT NULL,
    expected_products JSON NOT NULL,
    CHECK (JSON_TYPE(previous_products) = 'ARRAY'),
    CHECK (JSON_TYPE(expected_products) = 'ARRAY'),
    INDEX dataset_split (dataset_version, partition_name, language_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
