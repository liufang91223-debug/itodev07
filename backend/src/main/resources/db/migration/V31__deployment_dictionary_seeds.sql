-- Deployment baseline captured on 2026-12-07.
-- Match natural keys, never local numeric IDs. Preserve existing records and references.
-- Only fill missing entries; do not reset names, disabled states, configuration or timestamps.

-- Existing local material plus the five materials used by inbound validation and pricing.
INSERT INTO card_types (name)
SELECT seed.name FROM (
  SELECT '插拔卡' AS name
  UNION ALL SELECT '普通插拔卡'
  UNION ALL SELECT '工业级插拔卡'
  UNION ALL SELECT '普通贴片卡'
  UNION ALL SELECT '工业级贴片卡'
  UNION ALL SELECT '车规级贴片卡'
) seed
WHERE NOT EXISTS (SELECT 1 FROM card_types existing WHERE existing.name=seed.name);

-- Product form business modes. This table is retained for dictionary consumers.
INSERT INTO user_business_types (name)
SELECT seed.name FROM (
  SELECT '自然月' AS name
  UNION ALL SELECT '自定义'
) seed
WHERE NOT EXISTS (SELECT 1 FROM user_business_types existing WHERE existing.name=seed.name);

-- Local operator records, not supplier API categories (CTCC and CMTE have different uses).
-- No supplier credentials, URLs or local configuration are copied into deployment seeds.
INSERT INTO operator_configs (code,name,adapter_class,config,status)
SELECT seed.code,seed.name,seed.adapter_class,JSON_OBJECT(),1 FROM (
  SELECT 'CMCC' AS code,'中国移动' AS name,'cmcc' AS adapter_class
  UNION ALL SELECT 'CUCC','中国联通','cucc'
  UNION ALL SELECT 'CTCC','中国电信','ctcc'
) seed
WHERE NOT EXISTS (SELECT 1 FROM operator_configs existing WHERE existing.code=seed.code);

-- V15/V16 initialize these on fresh databases; also restore absent built-ins on upgrades.
INSERT INTO external_api_categories
  (code,name,handler,account_type,carrier_type,sort_order,builtin,description)
SELECT seed.code,seed.name,seed.handler,seed.account_type,seed.carrier_type,
  seed.sort_order,1,seed.description
FROM (
  SELECT 'CMCC' AS code,'中国移动' AS name,'CMCC' AS handler,'运营商API' AS account_type,
    '移动' AS carrier_type,10 AS sort_order,'移动直连：鉴权、卡资料、流量、状态及已内置接口' AS description
  UNION ALL SELECT 'CMTE','中国电信','CMTE','运营商API','电信',20,'电信直连：AK/SK鉴权及已内置接口'
  UNION ALL SELECT 'CTBOSS','CTBOSS','CTBOSS','第三方API',NULL,30,'旧供应商CTBOSS协议'
  UNION ALL SELECT 'SHUORUAN_CMCC','硕软移动','SHUORUAN_CMCC','第三方API',NULL,40,'旧供应商硕软移动协议'
  UNION ALL SELECT 'SHUORUAN_CT','硕软电信','SHUORUAN_CT','第三方API',NULL,50,'旧供应商硕软电信协议'
  UNION ALL SELECT 'SHUORUAN_CU','硕软联通','SHUORUAN_CU','第三方API',NULL,60,'旧供应商硕软联通协议'
  UNION ALL SELECT 'XUNZHONG','讯众','XUNZHONG','第三方API',NULL,70,'旧供应商讯众协议'
  UNION ALL SELECT 'SUNMAO','孙茂','SUNMAO','第三方API',NULL,80,'支持卡资料及状态；无流量查询'
  UNION ALL SELECT 'HUAWEI_CT','华为电信','HUAWEI_CT','第三方API',NULL,90,'旧华为电信协议'
  UNION ALL SELECT 'JASPER','Jasper','JASPER','第三方API',NULL,100,'旧Jasper SOAP协议'
  UNION ALL SELECT 'SHANGHAI_YIXI','上海伊息','SHANGHAI_YIXI','第三方API',NULL,110,
    '伊息v2.29：API_ID/API_KEY/API_PWD独立鉴权，卡资料、状态、流量、套餐及流量池只读查询'
) seed
WHERE NOT EXISTS (SELECT 1 FROM external_api_categories existing WHERE existing.code=seed.code);
