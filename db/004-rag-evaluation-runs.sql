CREATE TABLE rag_evaluation_runs (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    recorded_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    dataset_version VARCHAR(32) NOT NULL,
    partition_name ENUM('development','test') NOT NULL,
    model_name VARCHAR(191) NOT NULL,
    dimensions INT NOT NULL,
    revision CHAR(64) NOT NULL,
    catalog_digest CHAR(64) NOT NULL,
    code_revision VARCHAR(64) NOT NULL,
    threshold DOUBLE NOT NULL,
    cases JSON NOT NULL,
    CHECK (JSON_TYPE(cases) = 'ARRAY' AND JSON_LENGTH(cases) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
