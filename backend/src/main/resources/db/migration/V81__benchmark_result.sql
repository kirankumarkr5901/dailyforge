-- Benchmark tests entered by hand (knee-to-wall, deep squat hold); the lift, hang and
-- 5 km benchmarks are read from logged sets and runs instead. One result per test a day.
CREATE TABLE benchmark_result (
    id         UUID         NOT NULL,
    user_id    UUID         NOT NULL,
    test_key   VARCHAR(30)  NOT NULL,
    result_value NUMERIC(8, 2) NOT NULL,
    tested_on  DATE         NOT NULL,
    created_at TIMESTAMP    NOT NULL,
    CONSTRAINT pk_benchmark_result PRIMARY KEY (id),
    CONSTRAINT uq_benchmark_result_day UNIQUE (user_id, test_key, tested_on)
);
CREATE INDEX ix_benchmark_result_user ON benchmark_result (user_id, test_key, tested_on);
