INSERT INTO external_api_categories(code,name,handler,account_type,sort_order,builtin,description)
VALUES ('SHANGHAI_YIXI','上海伊息','SHANGHAI_YIXI','第三方API',110,1,
  '伊息v2.29：API_ID/API_KEY/API_PWD独立鉴权，卡资料、状态、流量、套餐及流量池只读查询');

ALTER TABLE cards
  ADD COLUMN carrier_package_code VARCHAR(64) NULL COMMENT '供应商返回的套餐标识，与客户套餐分离',
  ADD COLUMN carrier_package_name VARCHAR(200) NULL COMMENT '供应商返回的套餐名称',
  ADD COLUMN carrier_expire_time DATETIME(6) NULL COMMENT '供应商服务到期时间，与客户到期时间分离';
