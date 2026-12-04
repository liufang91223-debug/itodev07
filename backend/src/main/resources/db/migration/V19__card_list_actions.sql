CREATE TABLE card_action_jobs (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 request_key VARCHAR(100) NOT NULL,
 action VARCHAR(40) NOT NULL,
 parameters_json JSON NOT NULL,
 requested_by BIGINT NOT NULL,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 UNIQUE KEY uq_card_action_request(requested_by,request_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;
CREATE TABLE card_action_items (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 job_id BIGINT NOT NULL,
 card_id BIGINT NOT NULL,
 iccid VARCHAR(22) NOT NULL,
 state VARCHAR(20) NOT NULL DEFAULT 'queued',
 message VARCHAR(500) NULL,
 started_at DATETIME(6) NULL,
 finished_at DATETIME(6) NULL,
 UNIQUE KEY uq_card_action_item(job_id,card_id),
 KEY ix_card_action_state(state,id),
 KEY ix_card_action_card(card_id,state),
 CONSTRAINT fk_card_action_job FOREIGN KEY(job_id) REFERENCES card_action_jobs(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;
