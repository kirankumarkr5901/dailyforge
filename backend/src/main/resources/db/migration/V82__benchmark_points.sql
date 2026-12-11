-- Benchmark rewards (owner decision): a test's target reached once (100), a re-test that
-- beats the 4 weeks before (20) and a re-test done on time (10), each at most once a window.
INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-000000000b01', NULL, 'BENCHMARK_TARGET',
 '{"points":100}', TRUE,
 'Paid once per benchmark test, the first time a result reaches the plan doc''s target.',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000b02', NULL, 'BENCHMARK_BEST',
 '{"points":20}', TRUE,
 'A benchmark window whose best beats the window before; once per test per window.',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000b03', NULL, 'BENCHMARK_ON_TIME',
 '{"points":10}', TRUE,
 'A benchmark tested again in the window after the last one (4 weeks, 8 for the 5 km).',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
