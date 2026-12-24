CREATE TABLE IF NOT EXISTS training_examples (
    dataset_version BIGINT NOT NULL,
    example_no INT NOT NULL,
    question VARCHAR(512) NOT NULL,
    label VARCHAR(10) NOT NULL CHECK (label IN ('price', 'stock', 'other')),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (dataset_version, example_no)
);
