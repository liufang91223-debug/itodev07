ALTER TABLE agents
  ADD COLUMN manager_id BIGINT NULL COMMENT '客户经理编号，关联商务人员' AFTER sales_person,
  ADD COLUMN legal_representative VARCHAR(100) NULL COMMENT '企业法人' AFTER manager_id,
  ADD COLUMN business_license_no VARCHAR(50) NULL COMMENT '营业执照编码或统一社会信用代码' AFTER legal_representative,
  ADD COLUMN registered_address VARCHAR(500) NULL COMMENT '企业注册地址' AFTER business_license_no,
  ADD COLUMN registered_capital DECIMAL(12,2) NULL COMMENT '注册资本，单位元' AFTER registered_address,
  ADD KEY ix_agents_manager_id (manager_id),
  ADD CONSTRAINT fk_agents_manager_id FOREIGN KEY (manager_id) REFERENCES business_persons(id);

-- 仅将能唯一匹配的历史销售姓名关联到人员，不凭空建立客户经理。
UPDATE agents a JOIN (SELECT name,MIN(id) id FROM business_persons WHERE status=1 GROUP BY name HAVING COUNT(*)=1) b
ON a.sales_person=b.name SET a.manager_id=b.id WHERE a.manager_id IS NULL;

CREATE TABLE administrative_regions (
  code VARCHAR(20) NOT NULL COMMENT '区划节点编码，虚拟联动节点使用带后缀的编码',
  parent_code VARCHAR(20) NULL COMMENT '上级节点编码，省级为空',
  name VARCHAR(100) NOT NULL COMMENT '行政区划名称',
  level TINYINT NOT NULL COMMENT '下拉联动层级：1省、2市、3区县',
  source_level TINYINT NULL COMMENT '来源实际行政层级，虚拟联动节点为空',
  is_virtual TINYINT NOT NULL DEFAULT 0 COMMENT '是否为直辖市或省直辖区县的联动分组节点',
  source_version VARCHAR(100) NOT NULL COMMENT '数据来源版本及采集日期',
  source_url VARCHAR(255) NOT NULL COMMENT '数据来源接口地址',
  retrieved_at DATETIME(6) NOT NULL COMMENT '数据采集时间',
  PRIMARY KEY (code),
  KEY ix_regions_parent_level (parent_code,level),
  CONSTRAINT fk_regions_parent FOREIGN KEY (parent_code) REFERENCES administrative_regions(code),
  CONSTRAINT ck_regions_level CHECK (level BETWEEN 1 AND 3),
  CONSTRAINT ck_regions_virtual CHECK (is_virtual IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='省市区行政区划字典及三级联动分组';

CREATE TABLE customer_contacts (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '客户联系人编号',
  customer_id BIGINT NOT NULL COMMENT '所属客户编号',
  name VARCHAR(100) NOT NULL COMMENT '联系人姓名，单行必填',
  phone VARCHAR(20) NULL COMMENT '联系电话',
  landline VARCHAR(30) NULL COMMENT '座机号码',
  department VARCHAR(100) NULL COMMENT '所在部门',
  email VARCHAR(100) NULL COMMENT '联系邮箱',
  province_code VARCHAR(20) NULL COMMENT '省级区划节点编码',
  city_code VARCHAR(20) NULL COMMENT '市级联动节点编码',
  district_code VARCHAR(20) NULL COMMENT '区县级区划节点编码',
  address VARCHAR(500) NULL COMMENT '详细地址',
  is_default TINYINT NOT NULL DEFAULT 0 COMMENT '是否默认联系人，同一客户最多一个',
  default_customer_id BIGINT GENERATED ALWAYS AS (CASE WHEN is_default=1 THEN customer_id ELSE NULL END) STORED COMMENT '默认联系人唯一约束辅助客户编号',
  sort_order INT NOT NULL DEFAULT 0 COMMENT '联系人展示顺序',
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间',
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY ix_contacts_customer_order (customer_id,sort_order,id),
  UNIQUE KEY uq_contacts_one_default (default_customer_id),
  KEY ix_contacts_province (province_code),
  KEY ix_contacts_city (city_code),
  KEY ix_contacts_district (district_code),
  CONSTRAINT fk_contacts_customer FOREIGN KEY (customer_id) REFERENCES agents(id),
  CONSTRAINT fk_contacts_province FOREIGN KEY (province_code) REFERENCES administrative_regions(code),
  CONSTRAINT fk_contacts_city FOREIGN KEY (city_code) REFERENCES administrative_regions(code),
  CONSTRAINT fk_contacts_district FOREIGN KEY (district_code) REFERENCES administrative_regions(code),
  CONSTRAINT ck_contacts_name CHECK (CHAR_LENGTH(TRIM(name))>0),
  CONSTRAINT ck_contacts_default CHECK (is_default IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='客户联系人，一位客户可维护多位联系人';

INSERT INTO customer_contacts(customer_id,name,phone,email,is_default,created_at,updated_at)
SELECT id,TRIM(contact_person),phone,email,1,created_at,updated_at FROM agents WHERE NULLIF(TRIM(contact_person),'') IS NOT NULL;
