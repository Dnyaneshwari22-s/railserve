-- Idempotency records. bookings.idempotency_key (V1) is superseded by this table and no longer used.
CREATE TABLE idempotency_keys (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  endpoint VARCHAR(60) NOT NULL,
  idem_key VARCHAR(100) NOT NULL,
  request_hash CHAR(64) NOT NULL,
  status VARCHAR(12) NOT NULL,
  response_json TEXT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT uq_idem UNIQUE (user_id, endpoint, idem_key));
CREATE INDEX idx_idem_created ON idempotency_keys(created_at);
