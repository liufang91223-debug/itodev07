ALTER TABLE allocation_records
  ADD COLUMN import_result_json LONGTEXT NULL COMMENT 'ICCID导入结果及失败文件，供重试和历史下载';
