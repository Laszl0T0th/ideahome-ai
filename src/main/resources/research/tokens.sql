CREATE TABLE IF NOT EXISTS ai_token_usage (
    event_id VARCHAR(36) PRIMARY KEY,
    recorded_sec BIGINT NOT NULL,
    model_name VARCHAR(255) NOT NULL,
    activity VARCHAR(24) NOT NULL,
    input_tokens BIGINT,
    output_tokens BIGINT,
    run_id VARCHAR(36),
    UNIQUE (recorded_sec, event_id),
    CHECK (input_tokens >= 0 AND output_tokens >= 0)
);
