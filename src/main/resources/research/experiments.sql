CREATE TABLE IF NOT EXISTS training_runs (
    run_id VARCHAR(36) PRIMARY KEY,
    recorded_ms BIGINT NOT NULL,
    run_status VARCHAR(16) NOT NULL,
    model_name VARCHAR(64) NOT NULL,
    model_version INT,
    dataset_version BIGINT,
    example_count INT NOT NULL,
    config_json TEXT,
    steps_done INT NOT NULL,
    final_loss DOUBLE,
    loss_json TEXT NOT NULL,
    elapsed_ms BIGINT,
    parameter_count BIGINT,
    checks_passed INT,
    checks_total INT,
    peak_gpu_mib DOUBLE
);
