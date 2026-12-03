CREATE TABLE external_api_categories (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '分类主键',
  code VARCHAR(40) NOT NULL COMMENT '外部分类编码',
  name VARCHAR(100) NOT NULL COMMENT '分类名称',
  handler VARCHAR(40) NOT NULL COMMENT '已接入协议处理器编码',
  account_type VARCHAR(20) NOT NULL COMMENT '适用账户类型',
  carrier_type VARCHAR(20) NULL COMMENT '直连运营商种类',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '状态：1启用0停用',
  sort_order INT NOT NULL DEFAULT 0 COMMENT '显示排序',
  builtin TINYINT NOT NULL DEFAULT 0 COMMENT '是否内置分类',
  description VARCHAR(500) NULL COMMENT '分类说明',
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间',
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间',
  PRIMARY KEY(id), UNIQUE KEY uq_external_api_category_code(code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='外部API分类字典与协议路由';

INSERT INTO external_api_categories(code,name,handler,account_type,carrier_type,sort_order,builtin,description) VALUES
('CMCC','中国移动','CMCC','运营商API','移动',10,1,'移动直连：鉴权、卡资料、流量、状态及已内置接口'),
('CMTE','中国电信','CMTE','运营商API','电信',20,1,'电信直连：AK/SK鉴权及已内置接口'),
('CTBOSS','CTBOSS','CTBOSS','第三方API',NULL,30,1,'旧供应商CTBOSS协议'),
('SHUORUAN_CMCC','硕软移动','SHUORUAN_CMCC','第三方API',NULL,40,1,'旧供应商硕软移动协议'),
('SHUORUAN_CT','硕软电信','SHUORUAN_CT','第三方API',NULL,50,1,'旧供应商硕软电信协议'),
('SHUORUAN_CU','硕软联通','SHUORUAN_CU','第三方API',NULL,60,1,'旧供应商硕软联通协议'),
('XUNZHONG','讯众','XUNZHONG','第三方API',NULL,70,1,'旧供应商讯众协议'),
('SUNMAO','孙茂','SUNMAO','第三方API',NULL,80,1,'支持卡资料及状态；无流量查询'),
('HUAWEI_CT','华为电信','HUAWEI_CT','第三方API',NULL,90,1,'旧华为电信协议'),
('JASPER','Jasper','JASPER','第三方API',NULL,100,1,'旧Jasper SOAP协议');

ALTER TABLE carrier_accounts
  ADD COLUMN external_api_category VARCHAR(40) NULL COMMENT '外部API分类字典编码',
  ADD KEY ix_carrier_external_category(external_api_category),
  ADD CONSTRAINT fk_carrier_external_category FOREIGN KEY(external_api_category) REFERENCES external_api_categories(code);

UPDATE carrier_accounts SET external_api_category=CASE
  WHEN account_type='第三方API' AND api_adapter IN ('CTBOSS','SHUORUAN_CMCC','SHUORUAN_CT','SHUORUAN_CU','XUNZHONG','SUNMAO','HUAWEI_CT','JASPER') THEN api_adapter
  WHEN account_type='运营商API' AND carrier_type IN ('移动','中国移动','中国移动集团') THEN 'CMCC'
  WHEN account_type='运营商API' AND carrier_type IN ('电信','中国电信','中国电信集团') THEN 'CMTE'
  ELSE NULL END;
