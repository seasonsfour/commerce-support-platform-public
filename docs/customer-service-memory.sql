-- Additive MySQL schema; run against the commerce application database.
CREATE TABLE IF NOT EXISTS customer_service_session (
  session_id VARCHAR(200) NOT NULL PRIMARY KEY,
  user_id VARCHAR(255) NOT NULL,
  version BIGINT,
  workflow_id VARCHAR(255), resume_token VARCHAR(255), pending_action VARCHAR(255),
  action_type VARCHAR(255), related_order_no VARCHAR(255), related_after_sale_no VARCHAR(255),
  expires_at DATETIME(6), handled BIT NOT NULL, memory_reset_required BIT NOT NULL,
  updated_at DATETIME(6), history_json LONGTEXT,
  INDEX idx_cs_owner_updated (user_id, updated_at)
);
CREATE TABLE IF NOT EXISTS customer_service_memory (
  id VARCHAR(255) NOT NULL PRIMARY KEY, user_id VARCHAR(255) NOT NULL,
  memory_key VARCHAR(255), memory_value VARCHAR(255), source VARCHAR(255),
  updated_at DATETIME(6), expires_at DATETIME(6),
  INDEX idx_memory_owner_expiry (user_id, expires_at)
);
