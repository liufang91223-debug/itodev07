-- Nullable for historical entries. A client retry key may only be used once per wallet.
ALTER TABLE wallet_logs
  ADD COLUMN request_key VARCHAR(64) NULL,
  ADD COLUMN credit_used_before DECIMAL(12,2) NULL,
  ADD COLUMN credit_used_after DECIMAL(12,2) NULL,
  ADD UNIQUE KEY uq_wallet_log_request (wallet_id, request_key);
