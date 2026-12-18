ALTER TABLE announcements
  ADD COLUMN audience VARCHAR(10) NOT NULL DEFAULT 'all',
  ADD COLUMN expires_on DATE NULL,
  ADD INDEX idx_ann_expiry (status, expires_on);

CREATE TABLE announcement_recipients (
  announcement_id BIGINT NOT NULL,
  agent_id BIGINT NOT NULL,
  PRIMARY KEY (announcement_id, agent_id),
  CONSTRAINT fk_announcement_recipient_announcement FOREIGN KEY (announcement_id)
    REFERENCES announcements(id) ON DELETE CASCADE,
  CONSTRAINT fk_announcement_recipient_agent FOREIGN KEY (agent_id)
    REFERENCES agents(id) ON DELETE CASCADE
);
