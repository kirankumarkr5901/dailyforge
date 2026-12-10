-- An ordinary run under 10 km (owner request): neither intervals nor tempo.
ALTER TABLE run DROP CONSTRAINT ck_run_type;
ALTER TABLE run ADD CONSTRAINT ck_run_type CHECK (type IN ('LONG', 'EASY', 'INTERVAL', 'TEMPO'));
