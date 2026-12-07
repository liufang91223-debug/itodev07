CREATE TABLE user_list_preferences (
  id BIGINT NOT NULL AUTO_INCREMENT,
  actor_type VARCHAR(10) NOT NULL COMMENT '账号类型：admin / client',
  user_id BIGINT NOT NULL COMMENT '当前登录账号ID',
  list_key VARCHAR(180) NOT NULL COMMENT '页面和列表唯一标识',
  columns_json LONGTEXT NOT NULL COMMENT '有序列配置：key、visible',
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uq_user_list_preferences (actor_type, user_id, list_key),
  CONSTRAINT chk_list_preferences_json CHECK (JSON_VALID(columns_json))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs
  COMMENT='管理端和客户端按账号保存的列表列设置';
