ALTER TABLE roles ADD COLUMN code VARCHAR(50) NULL, ADD UNIQUE KEY uq_roles_code (code);
UPDATE roles SET code = 'SUPER_ADMIN' WHERE id = (SELECT id FROM (SELECT MIN(id) AS id FROM roles WHERE name = '超级管理员') r);
CREATE TABLE audit_events (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  actor_id BIGINT NOT NULL,
  actor_type VARCHAR(20) NOT NULL,
  action VARCHAR(100) NOT NULL,
  target_type VARCHAR(100) NOT NULL,
  target_id BIGINT NULL,
  details LONGTEXT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  KEY ix_audit_actor (actor_type, actor_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;
