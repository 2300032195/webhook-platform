CREATE TABLE api_client (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  api_key_hash CHAR(64) NOT NULL UNIQUE
);

CREATE TABLE endpoint (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  client_id BIGINT NOT NULL,
  url VARCHAR(500) NOT NULL,
  secret VARCHAR(100) NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE',
  consecutive_failures INT NOT NULL DEFAULT 0,
  FOREIGN KEY (client_id) REFERENCES api_client(id)
);

CREATE TABLE subscription (
  endpoint_id BIGINT NOT NULL,
  event_type VARCHAR(100) NOT NULL,
  PRIMARY KEY (endpoint_id, event_type),
  FOREIGN KEY (endpoint_id) REFERENCES endpoint(id)
);

CREATE TABLE event (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  client_id BIGINT NOT NULL,
  type VARCHAR(100) NOT NULL,
  payload JSON NOT NULL,
  idempotency_key VARCHAR(100) NOT NULL,
  created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uq_event_idem (client_id, idempotency_key)
);

CREATE TABLE delivery (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  event_id BIGINT NOT NULL,
  endpoint_id BIGINT NOT NULL,
  status VARCHAR(12) NOT NULL,
  attempt_count INT NOT NULL DEFAULT 0,
  next_attempt_at TIMESTAMP(3) NOT NULL,
  locked_until TIMESTAMP(3) NULL,
  FOREIGN KEY (event_id) REFERENCES event(id),
  FOREIGN KEY (endpoint_id) REFERENCES endpoint(id),
  INDEX idx_delivery_due (status, next_attempt_at)
);

CREATE TABLE delivery_attempt (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  delivery_id BIGINT NOT NULL,
  attempt_no INT NOT NULL,
  response_code INT NULL,
  latency_ms INT NOT NULL,
  error VARCHAR(500) NULL,
  at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  FOREIGN KEY (delivery_id) REFERENCES delivery(id)
);
