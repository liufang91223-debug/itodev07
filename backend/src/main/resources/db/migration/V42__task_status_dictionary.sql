CREATE TABLE IF NOT EXISTS task_status_dictionary (
  code VARCHAR(40) NOT NULL PRIMARY KEY,
  label VARCHAR(40) NOT NULL,
  sort_order INT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='任务记录与明细状态字典';

INSERT INTO task_status_dictionary (code, label, sort_order)
SELECT seed.code, seed.label, seed.sort_order
FROM (
  SELECT 'pending' AS code, '待处理' AS label, 10 AS sort_order
  UNION ALL SELECT '待处理', '待处理', 11
  UNION ALL SELECT 'queued', '排队中', 20
  UNION ALL SELECT 'running', '运行中', 30
  UNION ALL SELECT '处理中', '处理中', 31
  UNION ALL SELECT 'retry', '等待重试', 40
  UNION ALL SELECT 'succeeded', '执行成功', 50
  UNION ALL SELECT 'success', '成功', 51
  UNION ALL SELECT '成功', '成功', 52
  UNION ALL SELECT 'completed', '已完成', 60
  UNION ALL SELECT 'partial', '部分失败', 70
  UNION ALL SELECT 'failed', '执行失败', 80
  UNION ALL SELECT '失败', '失败', 81
  UNION ALL SELECT 'cancelled', '已取消', 90
) seed
WHERE NOT EXISTS (SELECT 1 FROM task_status_dictionary existing WHERE existing.code = seed.code);
