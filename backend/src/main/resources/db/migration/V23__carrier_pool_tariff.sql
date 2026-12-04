ALTER TABLE carrier_traffic_pools
  ADD COLUMN tariff_name VARCHAR(200) NULL COMMENT '手工维护的上游资费名称，未维护时展示关联运营商产品名称';
