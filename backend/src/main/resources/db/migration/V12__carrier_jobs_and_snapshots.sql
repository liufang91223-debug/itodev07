ALTER TABLE carrier_accounts ADD COLUMN api_adapter VARCHAR(40) NULL COMMENT '显式供应商协议';
CREATE TABLE carrier_query_jobs (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 account_id BIGINT NOT NULL, request_key VARCHAR(100) NOT NULL,
 mode VARCHAR(80) NOT NULL, parameters_json JSON NOT NULL, sync_local TINYINT NOT NULL,
 priority INT NOT NULL DEFAULT 2, requested_by BIGINT NOT NULL DEFAULT 0,
 state VARCHAR(20) NOT NULL DEFAULT 'queued', cancel_requested TINYINT NOT NULL DEFAULT 0,
 total_count BIGINT NOT NULL DEFAULT 0, next_run_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6), updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 UNIQUE KEY uq_carrier_job_request(account_id,request_key), KEY ix_carrier_job_ready(state,next_run_at,priority)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE carrier_query_items (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,job_id BIGINT NOT NULL,iccid VARCHAR(22) NOT NULL,
 state VARCHAR(20) NOT NULL DEFAULT 'queued',attempts INT NOT NULL DEFAULT 0,
 reading_json JSON NULL,errors_json JSON NULL,completed_json JSON NULL,synced TINYINT NOT NULL DEFAULT 0,
 next_run_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 UNIQUE KEY uq_carrier_job_card(job_id,iccid),KEY ix_carrier_item_ready(job_id,state,next_run_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE carrier_account_leases (
 account_id BIGINT PRIMARY KEY,owner VARCHAR(36) NOT NULL,expires_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE carrier_schedule_runs (
 account_id BIGINT NOT NULL,rule_key VARCHAR(64) NOT NULL,next_run_at DATETIME(6) NOT NULL,
 last_job_id BIGINT NULL,last_error VARCHAR(100) NULL,updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 PRIMARY KEY(account_id,rule_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE carrier_remote_snapshots (
 account_id BIGINT NOT NULL,iccid VARCHAR(22) NOT NULL,endpoint_key VARCHAR(80) NOT NULL,
 payload JSON NOT NULL,received_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 PRIMARY KEY(account_id,iccid,endpoint_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE carrier_api_buckets (
 account_id BIGINT PRIMARY KEY,next_start_at DATETIME(6) NOT NULL,cooldown_until DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE carrier_api_permits (
 owner VARCHAR(36) PRIMARY KEY,account_id BIGINT NOT NULL,expires_at DATETIME(6) NOT NULL,
 KEY ix_carrier_permit(account_id,expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE supplier_api_tokens (
 account_id BIGINT PRIMARY KEY,token_value VARCHAR(2000) NOT NULL,expires_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
