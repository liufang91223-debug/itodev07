-- MySQL 8.4 schema baseline. Generated from the delivery model inventory; runtime startup does not alter schema.

-- Exact identifier comparison: utf8mb4_0900_as_cs. Source-model baseline only; production schema reconciliation remains required.

CREATE TABLE `admin_operation_logs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `admin_user_id` BIGINT NULL,
  `admin_name` VARCHAR(100) NULL DEFAULT '',
  `login_account` VARCHAR(100) NULL DEFAULT '',
  `role_id` BIGINT NULL,
  `role_name` VARCHAR(64) NULL DEFAULT '',
  `module` VARCHAR(64) NULL DEFAULT '',
  `action_name` VARCHAR(128) NULL DEFAULT '',
  `method` VARCHAR(8) NULL DEFAULT '',
  `route` VARCHAR(255) NULL DEFAULT '',
  `path` VARCHAR(255) NULL DEFAULT '',
  `target` VARCHAR(300) NULL DEFAULT '',
  `status_code` BIGINT NULL DEFAULT 0,
  `success` SMALLINT NULL DEFAULT 1,
  `error_message` VARCHAR(500) NULL DEFAULT '',
  `result_summary` VARCHAR(500) NULL DEFAULT '',
  `request_summary` LONGTEXT NULL,
  `duration_ms` BIGINT NULL DEFAULT 0,
  `request_id` VARCHAR(64) NULL DEFAULT '',
  `request_ip` VARCHAR(64) NULL DEFAULT '',
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_aol_created` (`created_at`),
  KEY `idx_aol_user` (`admin_user_id`),
  KEY `idx_aol_module` (`module`),
  KEY `idx_aol_success` (`success`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `admin_users` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `login_account` VARCHAR(100) NOT NULL,
  `name` VARCHAR(100) NOT NULL,
  `password` VARCHAR(500) NOT NULL,
  `phone` VARCHAR(20) NULL,
  `email` VARCHAR(200) NULL,
  `role_id` BIGINT NOT NULL,
  `agent_sales_id` VARCHAR(100) NULL,
  `tracking_auth` SMALLINT NULL DEFAULT 0,
  `login_count` BIGINT NULL DEFAULT 0,
  `last_login_time` DATETIME(6) NULL,
  `status` SMALLINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_au_role` (`role_id`),
  KEY `idx_au_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `admin_user_prefs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `admin_user_id` BIGINT NOT NULL,
  `page_key` VARCHAR(50) NOT NULL,
  `columns_json` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_aup_user_page` (`admin_user_id`,`page_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agents` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(64) NOT NULL,
  `phone` VARCHAR(20) NULL,
  `agent_level` SMALLINT NOT NULL,
  `parent_id` BIGINT NULL,
  `path` VARCHAR(255) NOT NULL,
  `status` SMALLINT NULL DEFAULT 1,
  `remark` VARCHAR(256) NULL,
  `city` VARCHAR(50) NULL,
  `login_account` VARCHAR(100) NULL,
  `login_password` VARCHAR(255) NULL,
  `contact_person` VARCHAR(50) NULL,
  `email` VARCHAR(100) NULL,
  `sales_person` VARCHAR(50) NULL,
  `signing_entity` VARCHAR(100) NULL,
  `finance_id` VARCHAR(50) NULL,
  `service_hotline` VARCHAR(20) NULL,
  `credit_limit` DECIMAL(12,2) NULL,
  `balance` DECIMAL(12,2) NULL,
  `vpdn_group_count` BIGINT NULL DEFAULT 0,
  `postpaid_permission` BOOLEAN NULL DEFAULT 0,
  `enterprise_count` BIGINT NULL DEFAULT 0,
  `overage_exempt` SMALLINT NULL DEFAULT 0,
  `status_display` VARCHAR(4) NULL,
  `postpaid_permission_display` VARCHAR(4) NULL,
  `agent_level_display` VARCHAR(8) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `deleted_at` DATETIME(6) NULL,
  PRIMARY KEY (`id`),
  KEY `ix_agents_phone` (`phone`),
  KEY `ix_agents_parent_id` (`parent_id`),
  UNIQUE KEY `uq_agents_login_account` (`login_account`),
  KEY `ix_agents_path` (`path`),
  KEY `ix_agents_level_status` (`agent_level`,`status`),
  KEY `ix_agents_city` (`city`),
  KEY `ix_agents_sales_person` (`sales_person`),
  KEY `ix_agents_signing_entity` (`signing_entity`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_addresses` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `receiver_name` VARCHAR(100) NOT NULL,
  `phone` VARCHAR(20) NOT NULL,
  `region` VARCHAR(200) NOT NULL,
  `zipcode` VARCHAR(20) NULL,
  `detail_address` VARCHAR(500) NOT NULL,
  `is_default` SMALLINT NOT NULL DEFAULT 0,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_aa_agent` (`agent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_api_info` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `api_enabled` SMALLINT NOT NULL DEFAULT 1,
  `api_id` VARCHAR(100) NOT NULL,
  `api_secret` VARCHAR(500) NOT NULL,
  `ip_whitelist_1` VARCHAR(50) NULL,
  `ip_whitelist_2` VARCHAR(50) NULL,
  `ip_whitelist_3` VARCHAR(50) NULL,
  `ip_whitelist_4` VARCHAR(50) NULL,
  `ip_whitelist_5` VARCHAR(50) NULL,
  `ip_whitelist_6` VARCHAR(50) NULL,
  `ip_whitelist_7` VARCHAR(50) NULL,
  `ip_whitelist_8` VARCHAR(50) NULL,
  `ip_whitelist_9` VARCHAR(50) NULL,
  `ip_whitelist_10` VARCHAR(50) NULL,
  `whitelist_exempt` SMALLINT NOT NULL DEFAULT 0,
  `query_rate_limit` VARCHAR(50) NULL DEFAULT '20次/秒',
  `operation_rate_limit` VARCHAR(50) NULL DEFAULT '20次/秒',
  `batch_limit` BIGINT NOT NULL DEFAULT 1000,
  `api_base_url` LONGTEXT NULL,
  `callback_url` LONGTEXT NULL,
  `callback_secret` LONGTEXT NULL,
  `renewal_auto_approve` SMALLINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_aai_agent` (`agent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_api_interfaces` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `api_interface_id` BIGINT NOT NULL,
  `is_enabled` SMALLINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_aai_agent_api` (`agent_id`,`api_interface_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_customizations` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `company_name` VARCHAR(200) NULL,
  `custom_domain` VARCHAR(200) NULL,
  `page_title` VARCHAR(200) NULL,
  `home_page_url` VARCHAR(500) NULL,
  `logo_url` VARCHAR(500) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_ac_agent` (`agent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_files` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `file_name` VARCHAR(255) NOT NULL,
  `file_type` VARCHAR(50) NULL,
  `file_path` VARCHAR(500) NOT NULL,
  `file_size` BIGINT NULL DEFAULT 0,
  `category` VARCHAR(50) NULL,
  `status` SMALLINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_af_agent` (`agent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_notify_settings` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `notify_url` VARCHAR(500) NULL,
  `push_allocation` SMALLINT NULL DEFAULT 0,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_ans_agent` (`agent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_products` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `base_product_id` BIGINT NOT NULL,
  `carrier_product_id` BIGINT NULL,
  `price` DECIMAL(12,2) NULL,
  `standard_price` DECIMAL(12,2) NULL,
  `floor_price` DECIMAL(12,2) NULL,
  `status` VARCHAR(10) NOT NULL DEFAULT '有效',
  `imported_at` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_ap_agent` (`agent_id`),
  KEY `idx_ap_status` (`status`),
  UNIQUE KEY `idx_ap_agent_product` (`agent_id`,`base_product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_product_card_prices` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_product_id` BIGINT NOT NULL,
  `card_type_id` BIGINT NOT NULL,
  `card_type_name` VARCHAR(50) NULL,
  `is_enabled` BOOLEAN NULL DEFAULT 0,
  `distributor_price` DECIMAL(10,2) NULL,
  `floor_price` DECIMAL(10,2) NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_product_excess_pricings` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_product_id` BIGINT NOT NULL,
  `excess_rate_quantity` BIGINT NULL,
  `excess_rate_unit` VARCHAR(4) NULL DEFAULT 'MB',
  `excess_distributor_price` DECIMAL(10,2) NULL,
  `excess_floor_price` DECIMAL(10,2) NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_agent_product_excess_pricings_agent_product_id` (`agent_product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_product_favorable_prices` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_product_id` BIGINT NOT NULL,
  `cycles` BIGINT NOT NULL,
  `distributor_price` DECIMAL(10,2) NOT NULL,
  `floor_price` DECIMAL(10,2) NOT NULL,
  `topup_price` DECIMAL(10,2) NULL,
  `keep_number_price` DECIMAL(10,2) NULL,
  `effective_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_product_function_fees` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_product_id` BIGINT NOT NULL,
  `function_cycle` BIGINT NULL DEFAULT 1,
  `function_distributor_price` DECIMAL(10,2) NULL,
  `function_floor_price` DECIMAL(10,2) NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_agent_product_function_fees_agent_product_id` (`agent_product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_qualifications` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `company_full_name` VARCHAR(200) NULL,
  `business_license_no` VARCHAR(100) NULL,
  `business_license_file` VARCHAR(500) NULL,
  `registered_address` VARCHAR(500) NULL,
  `registered_capital` DECIMAL(12,2) NULL,
  `business_term_start` DATE NULL,
  `business_term_end` DATE NULL,
  `legal_person_name` VARCHAR(100) NULL,
  `legal_person_phone` VARCHAR(20) NULL,
  `legal_person_id_no` VARCHAR(50) NULL,
  `id_photo_front` VARCHAR(500) NULL,
  `id_photo_back` VARCHAR(500) NULL,
  `device_name` VARCHAR(200) NULL,
  `device_photo` VARCHAR(500) NULL,
  `status` VARCHAR(20) NULL DEFAULT '未提交',
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_aq_agent` (`agent_id`),
  KEY `idx_aq_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_sim_cards` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `sim_inventory_id` BIGINT NOT NULL,
  `agent_id` BIGINT NOT NULL,
  `iccid` VARCHAR(50) NOT NULL,
  `imsi` VARCHAR(50) NULL,
  `msisdn` VARCHAR(50) NULL,
  `carrier_account_id` BIGINT NULL,
  `carrier_type` VARCHAR(10) NULL,
  `base_product_id` BIGINT NULL,
  `carrier_product_id` BIGINT NULL,
  `user_business_type` VARCHAR(100) NULL,
  `vpdn_group_id` VARCHAR(100) NULL,
  `lifecycle` VARCHAR(20) NULL,
  `network_status` VARCHAR(20) NULL,
  `activation_time` DATETIME(6) NULL,
  `real_name_required` SMALLINT NULL DEFAULT 0,
  `real_name_status` VARCHAR(10) NULL DEFAULT '未实名',
  `card_group` VARCHAR(100) NULL,
  `device_name` VARCHAR(200) NULL,
  `remarks` LONGTEXT NULL,
  `service_start_time` DATETIME(6) NULL,
  `service_end_time` DATETIME(6) NULL,
  `cycle_start_time` DATETIME(6) NULL,
  `cycle_end_time` DATETIME(6) NULL,
  `cycle_capacity` DECIMAL(12,2) NULL,
  `cycle_used` DECIMAL(12,2) NULL DEFAULT 0,
  `cycle_remaining` DECIMAL(12,2) NULL,
  `subsequent_cycles` BIGINT NULL DEFAULT 0,
  `subsequent_products` BIGINT NULL DEFAULT 0,
  `data_update_time` DATETIME(6) NULL,
  `status` VARCHAR(10) NOT NULL DEFAULT '正常',
  `allocated_at` DATETIME(6) NULL,
  `sharing_type` VARCHAR(20) NULL,
  `agent_pool_id` BIGINT NULL,
  `current_holder_agent_id` BIGINT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_agent_sim_cards_iccid` (`iccid`),
  KEY `ix_agent_sim_cards_current_holder_agent_id` (`current_holder_agent_id`),
  KEY `idx_asc_agent` (`agent_id`),
  KEY `idx_asc_inventory` (`sim_inventory_id`),
  KEY `idx_asc_imsi` (`imsi`),
  KEY `idx_asc_msisdn` (`msisdn`),
  KEY `idx_asc_lifecycle` (`lifecycle`),
  KEY `idx_asc_network_status` (`network_status`),
  KEY `idx_asc_carrier` (`carrier_type`),
  KEY `idx_asc_service_end` (`service_end_time`),
  KEY `idx_asc_real_name` (`real_name_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_traffic_pools` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `base_product_id` BIGINT NOT NULL,
  `pool_name` VARCHAR(50) NOT NULL,
  `package_code` VARCHAR(32) NOT NULL,
  `package_capacity` DECIMAL(10,2) NOT NULL,
  `capacity_unit` VARCHAR(10) NOT NULL DEFAULT 'MB',
  `status` VARCHAR(10) NULL DEFAULT '正常',
  `total_cards` BIGINT NULL DEFAULT 0,
  `activated_cards` BIGINT NULL DEFAULT 0,
  `overage_exempt` SMALLINT NULL DEFAULT 0,
  `pool_topup_mb` DECIMAL(12,2) NOT NULL DEFAULT 0,
  `pool_topup_month` VARCHAR(10) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_agent_traffic_pools_agent_id` (`agent_id`),
  KEY `idx_atp_agent_package` (`agent_id`,`base_product_id`),
  KEY `idx_atp_agent_name` (`agent_id`,`pool_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agent_vpdn_groups` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `name` VARCHAR(100) NOT NULL,
  `apn` VARCHAR(100) NOT NULL DEFAULT 'cmnet',
  `description` VARCHAR(500) NULL,
  `status` SMALLINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_avg_agent` (`agent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `agreements` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `subject` VARCHAR(200) NOT NULL,
  `name` VARCHAR(200) NOT NULL,
  `version` VARCHAR(50) NOT NULL,
  `file_path` VARCHAR(500) NULL,
  `is_active` SMALLINT NULL DEFAULT 0,
  `description` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `allocation_details` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `allocation_id` BIGINT NOT NULL,
  `sim_inventory_id` BIGINT NOT NULL,
  `iccid` VARCHAR(50) NOT NULL,
  `agent_id` BIGINT NOT NULL,
  `status` VARCHAR(8) NOT NULL,
  `fail_reason` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_ad_allocation` (`allocation_id`),
  KEY `ix_ad_iccid` (`iccid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `allocation_records` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `batch_no` VARCHAR(100) NOT NULL,
  `order_id` BIGINT NULL,
  `project_no` VARCHAR(100) NULL,
  `total_count` BIGINT NOT NULL,
  `success_count` BIGINT NULL DEFAULT 0,
  `fail_count` BIGINT NULL DEFAULT 0,
  `allocator` VARCHAR(100) NULL,
  `remarks` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_ar_batch` (`batch_no`),
  KEY `ix_ar_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `announcements` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `title` VARCHAR(200) NOT NULL,
  `content` LONGTEXT NOT NULL,
  `status` VARCHAR(10) NOT NULL DEFAULT '草稿',
  `creator` VARCHAR(100) NULL,
  `published_at` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_ann_status` (`status`),
  KEY `idx_ann_published` (`published_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `api_call_logs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `iccid` VARCHAR(50) NULL,
  `msisdn` VARCHAR(50) NULL,
  `carrier_type` VARCHAR(10) NULL,
  `carrier_account_id` BIGINT NULL,
  `serial_no` VARCHAR(200) NULL,
  `carrier_serial_no` VARCHAR(200) NULL,
  `event_name` VARCHAR(200) NULL,
  `event_content` LONGTEXT NULL,
  `status` VARCHAR(10) NOT NULL DEFAULT '待处理',
  `retry_count` BIGINT NULL DEFAULT 0,
  `fail_reason` LONGTEXT NULL,
  `plan_start_time` DATETIME(6) NULL,
  `actual_start_time` DATETIME(6) NULL,
  `actual_end_time` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_acl_iccid` (`iccid`),
  KEY `idx_acl_serial` (`serial_no`),
  KEY `idx_acl_status` (`status`),
  KEY `idx_acl_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `api_call_rules` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `carrier_account_id` BIGINT NOT NULL,
  `rule_key` VARCHAR(64) NOT NULL,
  `rule_name` VARCHAR(128) NOT NULL,
  `rule_value` VARCHAR(256) NOT NULL,
  `unit` VARCHAR(32) NULL DEFAULT '',
  `start_time` VARCHAR(16) NULL DEFAULT '',
  `description` VARCHAR(512) NULL DEFAULT '',
  `sort_order` BIGINT NULL DEFAULT 0,
  `status` SMALLINT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `api_interfaces` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `code` VARCHAR(64) NULL,
  `name` VARCHAR(200) NOT NULL,
  `interface_type` VARCHAR(10) NOT NULL,
  `default_enabled` SMALLINT NOT NULL DEFAULT 1,
  `enabled_count` BIGINT NULL DEFAULT 0,
  `description` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `async_tasks` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `task_type` VARCHAR(64) NOT NULL,
  `status` VARCHAR(16) NOT NULL DEFAULT 'pending',
  `progress` BIGINT NOT NULL DEFAULT 0,
  `total` BIGINT NOT NULL DEFAULT 0,
  `completed_count` BIGINT NOT NULL DEFAULT 0,
  `fail_count` BIGINT NOT NULL DEFAULT 0,
  `result_message` LONGTEXT NULL,
  `result_data` LONGTEXT NULL,
  `started_at` DATETIME(6) NULL,
  `finished_at` DATETIME(6) NULL,
  `parent_task_id` BIGINT NULL,
  `step_no` BIGINT NULL,
  `step_name` VARCHAR(64) NULL,
  `last_progress_at` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_async_tasks_parent_task_id` (`parent_task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `balance_logs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `event_batch` VARCHAR(100) NULL,
  `event_type` VARCHAR(200) NOT NULL,
  `amount` DECIMAL(12,2) NOT NULL,
  `balance_after` DECIMAL(12,2) NOT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_bl_agent` (`agent_id`),
  KEY `ix_bl_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `base_products` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(100) NOT NULL,
  `carrier_type` VARCHAR(20) NOT NULL,
  `traffic_property` VARCHAR(20) NOT NULL,
  `user_business_type` VARCHAR(20) NOT NULL,
  `service_cycle` BIGINT NOT NULL,
  `remark` LONGTEXT NULL,
  `product_category` VARCHAR(10) NOT NULL DEFAULT 'main',
  `topup_scope` VARCHAR(20) NULL,
  `additional_function` VARCHAR(500) NULL,
  `is_has_voice_function` BOOLEAN NULL DEFAULT 0,
  `billing_mode` VARCHAR(20) NOT NULL,
  `billing_rule` VARCHAR(30) NULL,
  `sharing_type` VARCHAR(20) NULL,
  `package_capacity` DECIMAL(10,2) NOT NULL,
  `capacity_unit` VARCHAR(10) NOT NULL DEFAULT 'MB',
  `is_allow_retail` BOOLEAN NULL DEFAULT 0,
  `status` VARCHAR(10) NULL DEFAULT '有效',
  `sharing_type_display` VARCHAR(20) NULL,
  `billing_mode_display` VARCHAR(20) NULL,
  `billing_rule_display` VARCHAR(30) NULL,
  `is_allow_retail_display` VARCHAR(4) NULL,
  `is_has_voice_function_display` VARCHAR(4) NULL,
  `status_display` VARCHAR(4) NULL,
  `created_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `base_product_card_prices` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `base_product_id` BIGINT NULL,
  `card_type_id` BIGINT NOT NULL,
  `card_type_name` VARCHAR(50) NULL,
  `is_enabled` BOOLEAN NULL DEFAULT 0,
  `distributor_price` DECIMAL(10,2) NULL,
  `floor_price` DECIMAL(10,2) NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `base_product_excess_pricings` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `base_product_id` BIGINT NULL,
  `excess_rate_quantity` BIGINT NULL,
  `excess_rate_unit` VARCHAR(4) NULL DEFAULT 'MB',
  `excess_distributor_price` DECIMAL(10,2) NULL,
  `excess_floor_price` DECIMAL(10,2) NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_base_product_excess_pricings_base_product_id` (`base_product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `base_product_favorable_prices` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `base_product_id` BIGINT NULL,
  `cycles` BIGINT NOT NULL,
  `distributor_price` DECIMAL(10,2) NOT NULL,
  `floor_price` DECIMAL(10,2) NOT NULL,
  `effective_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `base_product_function_fees` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `base_product_id` BIGINT NULL,
  `function_cycle` BIGINT NULL DEFAULT 1,
  `function_distributor_price` DECIMAL(10,2) NULL,
  `function_floor_price` DECIMAL(10,2) NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_base_product_function_fees_base_product_id` (`base_product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `base_product_tiers` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `base_product_id` BIGINT NOT NULL,
  `period_count` BIGINT NOT NULL DEFAULT 1,
  `price` DECIMAL(12,2) NOT NULL,
  `overspeed_fee` DECIMAL(12,2) NULL,
  `overspeed_unit` VARCHAR(50) NULL,
  `function_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `card_price` DECIMAL(12,2) NULL DEFAULT 0,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_bpt_product` (`base_product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `batch_operations` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `batch_no` VARCHAR(100) NOT NULL,
  `operation_type` VARCHAR(10) NOT NULL,
  `total_count` BIGINT NOT NULL DEFAULT 0,
  `success_count` BIGINT NULL DEFAULT 0,
  `fail_count` BIGINT NULL DEFAULT 0,
  `progress` DECIMAL(5,2) NULL DEFAULT 0,
  `status` VARCHAR(10) NOT NULL DEFAULT '待处理',
  `operator` VARCHAR(100) NULL,
  `operator_id` BIGINT NULL,
  `remarks` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_bo_batch_no` (`batch_no`),
  KEY `idx_bo_type` (`operation_type`),
  KEY `idx_bo_status` (`status`),
  KEY `idx_bo_operator` (`operator_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `batch_operation_details` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `batch_operation_id` BIGINT NOT NULL,
  `iccid` VARCHAR(50) NOT NULL,
  `status` VARCHAR(8) NOT NULL,
  `fail_reason` LONGTEXT NULL,
  `retry_count` BIGINT NULL DEFAULT 0,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_batch_op_dtl_batch` (`batch_operation_id`),
  KEY `ix_batch_op_dtl_iccid` (`iccid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `business_persons` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(100) NOT NULL,
  `phone` VARCHAR(20) NULL,
  `email` VARCHAR(200) NULL,
  `payee` VARCHAR(100) NULL,
  `bank_type` VARCHAR(100) NULL,
  `bank_account` VARCHAR(100) NULL,
  `remarks` LONGTEXT NULL,
  `status` SMALLINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_bp_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `cards` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `iccid` VARCHAR(20) NULL,
  `msisdn` VARCHAR(20) NULL,
  `imsi` VARCHAR(20) NULL,
  `operator_id` BIGINT NOT NULL,
  `status` VARCHAR(16) NULL DEFAULT 'inventory',
  `package_name` VARCHAR(64) NULL,
  `package_code` VARCHAR(32) NULL,
  `activate_time` DATETIME(6) NULL,
  `customer_activate_time` DATETIME(6) NULL,
  `open_date` DATETIME(6) NULL,
  `expire_time` DATETIME(6) NULL,
  `agent_id` BIGINT NULL,
  `current_holder_agent_id` BIGINT NULL,
  `base_product_id` BIGINT NULL,
  `pool_id` BIGINT NULL,
  `carrier_card_status` VARCHAR(10) NULL,
  `group_name` VARCHAR(128) NULL DEFAULT '',
  `apn_info` VARCHAR(500) NULL DEFAULT '',
  `pcc_code` VARCHAR(128) NULL DEFAULT '',
  `communication_status` VARCHAR(10) NULL DEFAULT '',
  `disconnect_reason` VARCHAR(20) NULL DEFAULT '',
  `last_platform_disconnect_reason` VARCHAR(20) NULL,
  `carrier_frozen_status` VARCHAR(4) NULL,
  `carrier_frozen_reason` VARCHAR(64) NULL,
  `carrier_frozen_checked_at` DATETIME(6) NULL,
  `carrier_frozen_at` DATETIME(6) NULL,
  `carrier_missing_at` DATETIME(6) NULL,
  `carrier_missing_code` VARCHAR(16) NULL,
  `carrier_missing_hits` BIGINT NOT NULL DEFAULT 0,
  `carrier_status_changed_at` DATETIME(6) NULL,
  `disconnect_fail_count` BIGINT NOT NULL DEFAULT 0,
  `disconnect_fail_code` VARCHAR(16) NULL,
  `disconnect_fail_msg` VARCHAR(256) NULL,
  `disconnect_fail_first_at` DATETIME(6) NULL,
  `disconnect_fail_last_at` DATETIME(6) NULL,
  `disconnect_manual_state` VARCHAR(16) NULL,
  `disconnect_manual_at` DATETIME(6) NULL,
  `disconnect_manual_by` VARCHAR(64) NULL,
  `reconnect_fail_count` BIGINT NOT NULL DEFAULT 0,
  `reconnect_fail_code` VARCHAR(16) NULL,
  `reconnect_fail_msg` VARCHAR(256) NULL,
  `reconnect_fail_first_at` DATETIME(6) NULL,
  `reconnect_fail_last_at` DATETIME(6) NULL,
  `reconnect_manual_state` VARCHAR(16) NULL,
  `reconnect_manual_at` DATETIME(6) NULL,
  `reconnect_manual_by` VARCHAR(64) NULL,
  `sharing_type` VARCHAR(20) NULL,
  `agent_pool_id` BIGINT NULL,
  `package_capacity` DECIMAL(10,2) NULL,
  `capacity_unit` VARCHAR(10) NULL DEFAULT 'MB',
  `remark` VARCHAR(256) NULL,
  `pretty_number` VARCHAR(50) NULL,
  `customer_open_card_date` DATETIME(6) NULL,
  `customer_open_card_date_manual` BOOLEAN NOT NULL DEFAULT 0,
  `customer_activate_time_manual` BOOLEAN NOT NULL DEFAULT 0,
  `keep_number_start_at` DATETIME(6) NULL,
  `keep_number_end_at` DATETIME(6) NULL,
  `keep_number_prev_status` VARCHAR(16) NULL,
  `keep_number_method` VARCHAR(16) NULL,
  `status_changed_at` DATETIME(6) NULL,
  `status_before_change` VARCHAR(16) NULL,
  `renewed_months` BIGINT NOT NULL DEFAULT 0,
  `flow_total` BIGINT NULL DEFAULT 0,
  `flow_used` DECIMAL(14,2) NULL DEFAULT 0,
  `customer_flow_used` DECIMAL(14,2) NULL,
  `month_topup_mb` DECIMAL(12,2) NULL DEFAULT 0,
  `topup_month` VARCHAR(7) NULL DEFAULT '',
  `sms_total` BIGINT NULL DEFAULT 0,
  `sms_used` BIGINT NULL DEFAULT 0,
  `voice_total` BIGINT NULL DEFAULT 0,
  `voice_used` BIGINT NULL DEFAULT 0,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `deleted_at` DATETIME(6) NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_cards_iccid` (`iccid`),
  KEY `ix_cards_msisdn` (`msisdn`),
  KEY `ix_cards_status` (`status`),
  KEY `ix_cards_agent_id` (`agent_id`),
  KEY `ix_cards_current_holder_agent_id` (`current_holder_agent_id`),
  KEY `ix_cards_base_product_id` (`base_product_id`),
  KEY `ix_cards_operator_status` (`operator_id`,`status`),
  `_uq_8_0` VARCHAR(20) GENERATED ALWAYS AS (CASE WHEN msisdn IS NOT NULL AND msisdn <> '' THEN `msisdn` ELSE NULL END) VIRTUAL,
  UNIQUE KEY `uq_cards_msisdn` (`_uq_8_0`),
  `_uq_9_0` VARCHAR(20) GENERATED ALWAYS AS (CASE WHEN imsi IS NOT NULL AND imsi <> '' THEN `imsi` ELSE NULL END) VIRTUAL,
  UNIQUE KEY `uq_cards_imsi` (`_uq_9_0`),
  KEY `ix_cards_agent_pool_id` (`agent_pool_id`),
  KEY `ix_cards_disconnect_manual_state` (`disconnect_manual_state`),
  KEY `ix_cards_reconnect_manual_state` (`reconnect_manual_state`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `card_field_confirmations` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `card_id` BIGINT NULL,
  `iccid` VARCHAR(50) NOT NULL,
  `dim` VARCHAR(20) NOT NULL,
  `source` VARCHAR(30) NOT NULL DEFAULT 'carrier_empty',
  `confirmed_at` DATETIME(6) NOT NULL,
  `remark` VARCHAR(200) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_card_field_confirmations_card_id` (`card_id`),
  KEY `ix_card_field_confirmations_iccid` (`iccid`),
  KEY `ix_card_field_confirmations_confirmed_at` (`confirmed_at`),
  UNIQUE KEY `uq_cfc_iccid_dim` (`iccid`,`dim`),
  KEY `ix_cfc_dim_confirmed` (`dim`,`confirmed_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `card_logs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `card_id` BIGINT NOT NULL,
  `log_type` VARCHAR(20) NOT NULL,
  `content` JSON NULL,
  `operator_id` BIGINT NULL,
  `remark` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_card_logs_card_id` (`card_id`),
  KEY `ix_card_logs_log_type` (`log_type`),
  KEY `ix_card_logs_card_type` (`card_id`,`log_type`),
  KEY `ix_card_logs_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `realname_records` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `card_id` BIGINT NOT NULL,
  `real_name` VARCHAR(64) NOT NULL,
  `id_card` VARCHAR(20) NOT NULL,
  `photo_front` VARCHAR(255) NULL,
  `photo_back` VARCHAR(255) NULL,
  `photo_handheld` VARCHAR(255) NULL,
  `status` VARCHAR(16) NULL DEFAULT 'pending',
  `reject_reason` VARCHAR(255) NULL,
  `reviewer_id` BIGINT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_realname_records_card_id` (`card_id`),
  KEY `ix_realname_records_status` (`status`),
  KEY `ix_realname_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `card_prices` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `base_product_id` BIGINT NOT NULL,
  `card_price` DECIMAL(12,2) NULL DEFAULT 0,
  `overspeed_fee` DECIMAL(12,2) NULL,
  `overspeed_unit` VARCHAR(50) NULL,
  `period_count` BIGINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `card_transfer_records` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `batch_no` VARCHAR(64) NOT NULL,
  `iccid` VARCHAR(50) NOT NULL,
  `card_id` BIGINT NULL,
  `from_agent_id` BIGINT NULL,
  `from_agent_name` VARCHAR(64) NULL,
  `to_agent_id` BIGINT NULL,
  `to_agent_name` VARCHAR(64) NULL,
  `operator_agent_id` BIGINT NULL,
  `operator_name` VARCHAR(64) NULL,
  `transfer_type` VARCHAR(10) NOT NULL DEFAULT 'transfer',
  `deep_confirm` SMALLINT NULL DEFAULT 0,
  `remark` VARCHAR(256) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_card_transfer_records_batch_no` (`batch_no`),
  KEY `ix_card_transfer_records_iccid` (`iccid`),
  KEY `ix_card_transfer_records_from_agent_id` (`from_agent_id`),
  KEY `ix_card_transfer_records_to_agent_id` (`to_agent_id`),
  KEY `ix_card_transfer_records_operator_agent_id` (`operator_agent_id`),
  KEY `ix_ctr_operator_time` (`operator_agent_id`,`created_at`),
  KEY `ix_ctr_iccid_time` (`iccid`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `card_types` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(200) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `card_monthly_usage` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `iccid` VARCHAR(20) NOT NULL,
  `agent_id` BIGINT NOT NULL,
  `usage_month` VARCHAR(6) NOT NULL,
  `flow_used_mb` DECIMAL(14,2) NOT NULL DEFAULT 0,
  `source` VARCHAR(20) NOT NULL DEFAULT 'carrier',
  `collected_at` VARCHAR(19) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_card_monthly_usage_iccid` (`iccid`),
  KEY `ix_card_monthly_usage_agent_id` (`agent_id`),
  UNIQUE KEY `uq_cmu_iccid_month` (`iccid`,`usage_month`),
  KEY `ix_cmu_month` (`usage_month`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `card_daily_usage` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `iccid` VARCHAR(20) NOT NULL,
  `agent_id` BIGINT NOT NULL,
  `usage_date` VARCHAR(8) NOT NULL,
  `flow_used_mb` DECIMAL(14,2) NOT NULL DEFAULT 0,
  `source` VARCHAR(20) NOT NULL DEFAULT 'carrier',
  `collected_at` VARCHAR(19) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_card_daily_usage_iccid` (`iccid`),
  KEY `ix_card_daily_usage_agent_id` (`agent_id`),
  UNIQUE KEY `uq_cdu_iccid_date` (`iccid`,`usage_date`),
  KEY `ix_cdu_date` (`usage_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `carrier_accounts` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `supplier_id` BIGINT NOT NULL,
  `name` VARCHAR(200) NOT NULL,
  `carrier_type` VARCHAR(20) NOT NULL DEFAULT '移动',
  `province_city` VARCHAR(100) NULL,
  `contact_person` VARCHAR(100) NULL,
  `contact_email` VARCHAR(200) NULL,
  `contact_phone` VARCHAR(20) NULL,
  `sms_enabled` SMALLINT NOT NULL DEFAULT 0,
  `sms_interface` VARCHAR(100) NULL,
  `platform_url` VARCHAR(500) NULL,
  `platform_account` VARCHAR(200) NULL,
  `platform_password` VARCHAR(500) NULL,
  `user_key` VARCHAR(200) NULL,
  `secret_key` VARCHAR(500) NULL,
  `api_enabled` SMALLINT NOT NULL DEFAULT 0,
  `token_enabled` SMALLINT NOT NULL DEFAULT 0,
  `auth_method` VARCHAR(20) NOT NULL DEFAULT 'appid_password',
  `api_access_key` VARCHAR(200) NULL,
  `api_secret_key` VARCHAR(500) NULL,
  `cust_nbr` VARCHAR(50) NULL,
  `billing_cycle_day` SMALLINT NOT NULL DEFAULT 27,
  `suspend_duration_normal` BIGINT NOT NULL DEFAULT 3,
  `suspend_duration_nb` BIGINT NOT NULL DEFAULT 3,
  `cancel_card_day` SMALLINT NOT NULL DEFAULT 1,
  `remarks` LONGTEXT NULL,
  `account_type` VARCHAR(20) NOT NULL DEFAULT '运营商API',
  `api_server_domain` VARCHAR(500) NULL,
  `use_cmcc_api` SMALLINT NULL DEFAULT 0,
  `cmcc_api_version` VARCHAR(50) NULL,
  `api_access_path` VARCHAR(500) NULL,
  `api_app_code` VARCHAR(200) NULL,
  `api_password` VARCHAR(500) NULL,
  `api_rate_limit` BIGINT NULL,
  `use_local_cmcc_api` SMALLINT NULL DEFAULT 0,
  `local_api_region` VARCHAR(100) NULL,
  `local_api_params` LONGTEXT NULL,
  `local_api_rate` BIGINT NULL,
  `settlement_method` VARCHAR(20) NULL DEFAULT '月结30天',
  `settlement_currency` VARCHAR(10) NULL DEFAULT 'CNY',
  `tax_rate` DECIMAL(5,2) NULL DEFAULT 13.0,
  `invoice_type` VARCHAR(20) NULL DEFAULT '增值税专用发票',
  `credit_limit` DECIMAL(12,2) NULL DEFAULT 0,
  `payment_terms` VARCHAR(200) NULL DEFAULT '',
  `business_person_id` BIGINT NULL,
  `status` SMALLINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `carrier_account_logs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `carrier_account_id` BIGINT NOT NULL,
  `operator` VARCHAR(100) NOT NULL,
  `action` VARCHAR(50) NOT NULL,
  `detail` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_carrier_account_logs_carrier_account_id` (`carrier_account_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `carrier_account_product_bindings` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `seq` BIGINT NOT NULL DEFAULT 1,
  `carrier_account_id` BIGINT NOT NULL,
  `carrier_product_id` BIGINT NOT NULL,
  `operator_product_id` VARCHAR(100) NULL,
  `traffic_attribute` VARCHAR(20) NULL,
  `suspend_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `status` SMALLINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_capb_account` (`carrier_account_id`),
  KEY `idx_capb_product` (`carrier_product_id`),
  UNIQUE KEY `idx_capb_account_product` (`carrier_account_id`,`carrier_product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `carrier_products` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `carrier_account_id` BIGINT NULL,
  `traffic_pool_id` BIGINT NULL,
  `name` VARCHAR(200) NOT NULL,
  `tags` VARCHAR(100) NULL,
  `share_type` VARCHAR(20) NULL DEFAULT '单卡',
  `billing_mode` VARCHAR(20) NULL DEFAULT '预付',
  `billing_rule` VARCHAR(20) NULL DEFAULT '单档位计费',
  `capacity` BIGINT NULL DEFAULT 0,
  `service_cycle_type` VARCHAR(20) NULL DEFAULT '自然月',
  `service_cycle_value` BIGINT NULL DEFAULT 1,
  `status` SMALLINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `carrier_product_tiers` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `carrier_product_id` BIGINT NULL,
  `binding_id` BIGINT NULL,
  `period_count` BIGINT NOT NULL DEFAULT 1,
  `price` DECIMAL(12,2) NOT NULL,
  `overspeed_fee` DECIMAL(12,2) NULL,
  `overspeed_unit` VARCHAR(50) NULL,
  `function_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_cpt_product` (`carrier_product_id`),
  KEY `idx_cpt_binding` (`binding_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `carrier_traffic_pools` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `supplier_id` BIGINT NOT NULL,
  `carrier_account_id` BIGINT NOT NULL,
  `name` VARCHAR(200) NOT NULL,
  `pool_code` VARCHAR(100) NOT NULL,
  `capacity` DECIMAL(12,2) NOT NULL,
  `oversell_ratio_book` DECIMAL(5,2) NULL DEFAULT 1.0,
  `oversell_ratio_pool` DECIMAL(5,2) NULL DEFAULT 1.0,
  `status` VARCHAR(10) NOT NULL DEFAULT '正常',
  `monthly_limit` SMALLINT NOT NULL DEFAULT 1,
  `billing_mode` VARCHAR(10) NOT NULL DEFAULT '预付',
  `billing_rule` VARCHAR(50) NULL DEFAULT '-',
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_ctp_supplier` (`supplier_id`),
  KEY `idx_ctp_account` (`carrier_account_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `contracting_parties` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(200) NOT NULL,
  `credit_code` VARCHAR(18) NULL,
  `contact_person` VARCHAR(100) NULL,
  `phone` VARCHAR(20) NULL,
  `agent_party_id` VARCHAR(100) NULL,
  `status` SMALLINT NOT NULL DEFAULT 1,
  `supplier_ref` VARCHAR(50) NULL DEFAULT '缺省值规则1',
  `carrier_account_ref` VARCHAR(50) NULL DEFAULT '缺省值规则2',
  `customer_ref` VARCHAR(50) NULL DEFAULT '缺省值规则3',
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `credit_records` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `push_amount` DECIMAL(12,2) NULL,
  `credit_limit` DECIMAL(12,2) NOT NULL,
  `available_balance` DECIMAL(12,2) NULL,
  `allocator` VARCHAR(100) NULL,
  `remarks` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_cr_agent` (`agent_id`),
  KEY `ix_cr_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `drafts` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `data` LONGTEXT NOT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `group_unit_mappings` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `group_name` VARCHAR(128) NOT NULL,
  `carrier_account_id` BIGINT NULL,
  `group_id` VARCHAR(40) NULL,
  `agent_id` BIGINT NULL,
  `unit_name` VARCHAR(128) NULL,
  `match_type` VARCHAR(16) NOT NULL DEFAULT 'pending',
  `matched_at` DATETIME(6) NULL,
  `remark` VARCHAR(200) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_group_unit_mappings_group_name` (`group_name`),
  KEY `ix_group_unit_mappings_carrier_account_id` (`carrier_account_id`),
  KEY `ix_group_unit_mappings_agent_id` (`agent_id`),
  KEY `ix_gum_agent` (`agent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `idempotency_records` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `idempotency_key` VARCHAR(128) NOT NULL,
  `result_hash` VARCHAR(64) NULL,
  `expired_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_idempotency_records_idempotency_key` (`idempotency_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `warehouses` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(128) NOT NULL,
  `location` VARCHAR(256) NULL,
  `contact_person` VARCHAR(64) NULL,
  `contact_phone` VARCHAR(20) NULL,
  `status` BIGINT NOT NULL DEFAULT 1,
  `remark` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_warehouse_name` (`name`),
  KEY `ix_warehouse_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `inbound_records` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `warehouse_id` BIGINT NOT NULL,
  `supplier_id` BIGINT NULL,
  `batch_no` VARCHAR(64) NOT NULL,
  `product_name` VARCHAR(128) NOT NULL,
  `quantity` BIGINT NOT NULL,
  `unit_price` BIGINT NOT NULL DEFAULT 0,
  `total_amount` BIGINT NOT NULL DEFAULT 0,
  `operator` VARCHAR(64) NULL,
  `remark` LONGTEXT NULL,
  `status` BIGINT NOT NULL DEFAULT 1,
  `inbound_at` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_inbound_records_batch_no` (`batch_no`),
  KEY `ix_inbound_warehouse` (`warehouse_id`),
  KEY `ix_inbound_supplier` (`supplier_id`),
  KEY `ix_inbound_batch_no` (`batch_no`),
  KEY `ix_inbound_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `outbound_records` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `warehouse_id` BIGINT NOT NULL,
  `machine_id` BIGINT NULL,
  `batch_no` VARCHAR(64) NOT NULL,
  `product_name` VARCHAR(128) NOT NULL,
  `quantity` BIGINT NOT NULL,
  `recipient` VARCHAR(64) NULL,
  `remark` LONGTEXT NULL,
  `status` BIGINT NOT NULL DEFAULT 1,
  `outbound_at` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_outbound_records_batch_no` (`batch_no`),
  KEY `ix_outbound_warehouse` (`warehouse_id`),
  KEY `ix_outbound_machine` (`machine_id`),
  KEY `ix_outbound_batch_no` (`batch_no`),
  KEY `ix_outbound_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `stock_takes` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `warehouse_id` BIGINT NOT NULL,
  `take_no` VARCHAR(64) NOT NULL,
  `product_name` VARCHAR(128) NOT NULL,
  `expected_qty` BIGINT NOT NULL DEFAULT 0,
  `actual_qty` BIGINT NOT NULL DEFAULT 0,
  `difference` BIGINT NOT NULL DEFAULT 0,
  `status` BIGINT NOT NULL DEFAULT 0,
  `remark` LONGTEXT NULL,
  `taken_by` VARCHAR(64) NULL,
  `taken_at` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_stock_takes_take_no` (`take_no`),
  KEY `ix_stock_take_warehouse` (`warehouse_id`),
  KEY `ix_stock_take_no` (`take_no`),
  KEY `ix_stock_take_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `inventory_batches` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `batch_no` VARCHAR(100) NOT NULL,
  `supplier_id` BIGINT NOT NULL,
  `carrier_account_id` BIGINT NOT NULL,
  `carrier_product_id` BIGINT NOT NULL,
  `carrier_product_tier_id` BIGINT NULL,
  `card_type_id` BIGINT NULL,
  `billing_mode` VARCHAR(10) NOT NULL,
  `service_cycle` VARCHAR(50) NOT NULL,
  `apn_params` VARCHAR(500) NULL,
  `flow_attribute` VARCHAR(100) NULL,
  `cycle_quantity` BIGINT NULL DEFAULT 1,
  `other_services` LONGTEXT NULL,
  `open_card_date` DATE NOT NULL,
  `silence_period` BIGINT NULL,
  `test_enabled` SMALLINT NULL DEFAULT 0,
  `test_days` BIGINT NULL,
  `test_traffic` DECIMAL(12,2) NULL,
  `card_price` DECIMAL(12,2) NULL,
  `total_card_price` DECIMAL(12,2) NULL,
  `total_count` BIGINT NOT NULL,
  `success_count` BIGINT NULL DEFAULT 0,
  `fail_count` BIGINT NULL DEFAULT 0,
  `operator` VARCHAR(100) NULL,
  `status` VARCHAR(10) NOT NULL DEFAULT '待处理',
  `remarks` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_ib_batch_no` (`batch_no`),
  KEY `idx_ib_supplier` (`supplier_id`),
  KEY `idx_ib_account` (`carrier_account_id`),
  KEY `idx_ib_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `monthly_bills` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `bill_month` VARCHAR(6) NOT NULL,
  `bill_type` VARCHAR(20) NOT NULL DEFAULT 'postpaid',
  `purchase_order_id` BIGINT NULL,
  `bill_status` VARCHAR(8) NOT NULL DEFAULT '未出',
  `payment_status` VARCHAR(8) NULL DEFAULT '待支付',
  `auto_deduct` BIGINT NOT NULL DEFAULT 1,
  `purchase_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `renewal_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `terminal_order_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `traffic_detail_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `postpaid_package_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `postpaid_function_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `postpaid_excess_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `postpaid_card_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `postpaid_suspend_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `overdue_months` BIGINT NULL DEFAULT 0,
  `total_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `pay_time` BIGINT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_mb_agent` (`agent_id`),
  KEY `ix_mb_month` (`bill_month`),
  `_uq_3_0` BIGINT GENERATED ALWAYS AS (CASE WHEN bill_type = 'postpaid' THEN `agent_id` ELSE NULL END) VIRTUAL,
  `_uq_3_1` VARCHAR(6) GENERATED ALWAYS AS (CASE WHEN bill_type = 'postpaid' THEN `bill_month` ELSE NULL END) VIRTUAL,
  UNIQUE KEY `uq_mb_postpaid` (`_uq_3_0`,`_uq_3_1`),
  `_uq_4_0` BIGINT GENERATED ALWAYS AS (CASE WHEN bill_type = 'prepaid' THEN `agent_id` ELSE NULL END) VIRTUAL,
  `_uq_4_1` VARCHAR(6) GENERATED ALWAYS AS (CASE WHEN bill_type = 'prepaid' THEN `bill_month` ELSE NULL END) VIRTUAL,
  `_uq_4_2` BIGINT GENERATED ALWAYS AS (CASE WHEN bill_type = 'prepaid' THEN `purchase_order_id` ELSE NULL END) VIRTUAL,
  UNIQUE KEY `uq_mb_prepaid` (`_uq_4_0`,`_uq_4_1`,`_uq_4_2`),
  `_uq_5_0` BIGINT GENERATED ALWAYS AS (CASE WHEN bill_type = 'suspend_keep' THEN `agent_id` ELSE NULL END) VIRTUAL,
  `_uq_5_1` VARCHAR(6) GENERATED ALWAYS AS (CASE WHEN bill_type = 'suspend_keep' THEN `bill_month` ELSE NULL END) VIRTUAL,
  UNIQUE KEY `uq_mb_suspend_keep` (`_uq_5_0`,`_uq_5_1`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `monthly_bill_details` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `bill_id` BIGINT NOT NULL,
  `agent_id` BIGINT NOT NULL,
  `card_id` BIGINT NULL,
  `msisdn` VARCHAR(20) NOT NULL,
  `order_no` VARCHAR(50) NOT NULL,
  `order_item_id` BIGINT NULL,
  `package_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `function_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `excess_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `suspend_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `flow_used_mb` DECIMAL(14,2) NULL DEFAULT 0,
  `package_capacity_mb` DECIMAL(14,2) NULL DEFAULT 0,
  `excess_flow_mb` DECIMAL(14,2) NULL DEFAULT 0,
  `package_unit_price` DECIMAL(12,2) NULL DEFAULT 0,
  `function_unit_price` DECIMAL(12,2) NULL DEFAULT 0,
  `excess_unit_price` DECIMAL(12,2) NULL DEFAULT 0,
  `bill_status` VARCHAR(8) NOT NULL DEFAULT '已出',
  `created_at_ts` BIGINT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_mbd_bill` (`bill_id`),
  KEY `ix_mbd_agent` (`agent_id`),
  KEY `ix_mbd_card` (`card_id`),
  UNIQUE KEY `ix_mbd_bill_card` (`bill_id`,`card_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `monthly_revenue_costs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `month` VARCHAR(6) NOT NULL,
  `package_fee_card_count` BIGINT NULL DEFAULT 0,
  `package_fee_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `traffic_overtime_card_count` BIGINT NULL DEFAULT 0,
  `traffic_overtime_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `voice_overtime_card_count` BIGINT NULL DEFAULT 0,
  `voice_overtime_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `function_fee_card_count` BIGINT NULL DEFAULT 0,
  `function_fee_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `card_fee_card_count` BIGINT NULL DEFAULT 0,
  `card_fee_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `total_revenue` DECIMAL(12,2) NULL DEFAULT 0,
  `carrier_package_fee_card_count` BIGINT NULL DEFAULT 0,
  `carrier_package_fee_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `carrier_voice_fee_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `carrier_traffic_overtime_card_count` BIGINT NULL DEFAULT 0,
  `carrier_traffic_overtime_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `carrier_voice_overtime_card_count` BIGINT NULL DEFAULT 0,
  `carrier_voice_overtime_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `carrier_function_fee_card_count` BIGINT NULL DEFAULT 0,
  `carrier_function_fee_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `carrier_card_fee_card_count` BIGINT NULL DEFAULT 0,
  `carrier_card_fee_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `suspend_card_count` BIGINT NULL DEFAULT 0,
  `suspend_fee_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `total_cost` DECIMAL(12,2) NULL DEFAULT 0,
  `customer_count` BIGINT NULL DEFAULT 0,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_monthly_revenue_costs_month` (`month`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `notifications` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `target_type` VARCHAR(10) NOT NULL,
  `target_id` BIGINT NOT NULL,
  `notify_type` VARCHAR(100) NULL,
  `content` LONGTEXT NOT NULL,
  `is_read` SMALLINT NOT NULL DEFAULT 0,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_notif_target` (`target_type`,`target_id`),
  KEY `idx_notif_read` (`is_read`),
  KEY `idx_notif_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `one_link_tokens` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `carrier_account_id` BIGINT NOT NULL,
  `token` VARCHAR(500) NULL,
  `expires_at` DATETIME(6) NULL,
  `next_refresh_at` DATETIME(6) NULL,
  `last_success_at` DATETIME(6) NULL,
  `refresh_fail_count` BIGINT NOT NULL DEFAULT 0,
  `last_error` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_one_link_tokens_carrier_account_id` (`carrier_account_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `open_api_call_logs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `api_id` VARCHAR(100) NOT NULL,
  `interface_code` VARCHAR(64) NOT NULL,
  `interface_name` VARCHAR(100) NULL DEFAULT '',
  `request_id` VARCHAR(64) NULL DEFAULT '',
  `request_ip` VARCHAR(64) NULL DEFAULT '',
  `request_body` LONGTEXT NULL,
  `result_code` BIGINT NULL DEFAULT 0,
  `result_message` VARCHAR(500) NULL DEFAULT '',
  `success` SMALLINT NULL DEFAULT 1,
  `duration_ms` BIGINT NULL DEFAULT 0,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_oacl_agent` (`agent_id`),
  KEY `idx_oacl_api` (`api_id`),
  KEY `idx_oacl_code` (`interface_code`),
  KEY `idx_oacl_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `operation_histories` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `base_product_id` BIGINT NOT NULL,
  `action` VARCHAR(50) NOT NULL,
  `operator` VARCHAR(100) NULL,
  `detail` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `operation_logs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `target_type` VARCHAR(50) NOT NULL,
  `target_id` BIGINT NOT NULL,
  `action` VARCHAR(200) NOT NULL,
  `operator` VARCHAR(100) NULL,
  `operator_id` BIGINT NULL,
  `details` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_ol_target` (`target_type`,`target_id`),
  KEY `idx_ol_operator` (`operator_id`),
  KEY `idx_ol_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `operator_configs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `code` VARCHAR(32) NOT NULL,
  `name` VARCHAR(64) NOT NULL,
  `adapter_class` VARCHAR(128) NOT NULL,
  `config` JSON NOT NULL,
  `status` SMALLINT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_operator_configs_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `orders` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `order_no` VARCHAR(32) NOT NULL,
  `card_id` BIGINT NOT NULL,
  `agent_id` BIGINT NOT NULL,
  `package_code` VARCHAR(32) NOT NULL,
  `package_name` VARCHAR(64) NOT NULL,
  `total_amount` DECIMAL(12,2) NOT NULL,
  `sharing_type` VARCHAR(20) NULL,
  `status` VARCHAR(16) NULL DEFAULT 'pending',
  `pay_time` DATETIME(6) NULL,
  `complete_time` DATETIME(6) NULL,
  `operator_order_id` VARCHAR(64) NULL,
  `remark` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_orders_order_no` (`order_no`),
  KEY `ix_orders_agent_id` (`agent_id`),
  KEY `ix_orders_agent_status` (`agent_id`,`status`),
  KEY `ix_orders_create_time` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `order_items` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `order_id` BIGINT NOT NULL,
  `base_product_id` BIGINT NOT NULL,
  `product_name` VARCHAR(200) NULL,
  `carrier_type` VARCHAR(16) NULL,
  `user_business_type` VARCHAR(100) NULL,
  `billing_mode` VARCHAR(255) NULL,
  `billing_rule` VARCHAR(100) NULL,
  `service_cycle` VARCHAR(50) NULL,
  `iccid` VARCHAR(50) NULL,
  `msisdn` VARCHAR(50) NULL,
  `imsi` VARCHAR(50) NULL,
  `capacity` DECIMAL(12,2) NULL,
  `card_type_desc` VARCHAR(200) NULL,
  `period_count` BIGINT NOT NULL DEFAULT 1,
  `quantity` BIGINT NOT NULL,
  `unit_price` DECIMAL(12,2) NOT NULL,
  `agent_pool_id` BIGINT NULL,
  `sharing_type` VARCHAR(20) NULL,
  `card_price` DECIMAL(12,2) NULL DEFAULT 0,
  `function_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `package_fee` DECIMAL(12,2) NULL,
  `card_fee` DECIMAL(12,2) NULL,
  `card_cost` DECIMAL(12,2) NULL,
  `function_fee_total` DECIMAL(12,2) NULL,
  `subtotal` DECIMAL(12,2) NOT NULL,
  `remarks` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_oi_order` (`order_id`),
  KEY `ix_oi_product` (`base_product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `package_prices` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `base_product_id` BIGINT NOT NULL,
  `package_fee` DECIMAL(12,2) NOT NULL,
  `function_fee` DECIMAL(12,2) NULL DEFAULT 0,
  `period_count` BIGINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `plan_change_orders` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `order_no` VARCHAR(50) NOT NULL,
  `total_old_refund` DECIMAL(14,2) NOT NULL DEFAULT 0,
  `total_new_charge` DECIMAL(14,2) NOT NULL DEFAULT 0,
  `final_amount` DECIMAL(14,2) NOT NULL DEFAULT 0,
  `card_count` BIGINT NOT NULL DEFAULT 0,
  `status` VARCHAR(16) NOT NULL DEFAULT 'pending',
  `remark` LONGTEXT NULL,
  `reject_reason` VARCHAR(500) NULL,
  `approver_id` BIGINT NULL,
  `approved_at` DATETIME(6) NULL,
  `completed_at` DATETIME(6) NULL,
  `effective_at` DATETIME(6) NULL,
  `paid_at` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_plan_change_orders_agent_id` (`agent_id`),
  UNIQUE KEY `uq_plan_change_orders_order_no` (`order_no`),
  KEY `ix_plan_change_orders_agent_status` (`agent_id`,`status`),
  KEY `ix_plan_change_orders_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `plan_change_order_items` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `plan_change_order_id` BIGINT NOT NULL,
  `card_id` BIGINT NOT NULL,
  `iccid` VARCHAR(50) NULL,
  `old_base_product_id` BIGINT NOT NULL,
  `old_product_name` VARCHAR(100) NOT NULL,
  `old_unit_price` DECIMAL(12,2) NOT NULL,
  `old_total_months` BIGINT NOT NULL,
  `old_used_months` BIGINT NOT NULL,
  `old_unused_months` BIGINT NOT NULL,
  `old_refund_amount` DECIMAL(12,2) NOT NULL,
  `new_base_product_id` BIGINT NOT NULL,
  `new_product_name` VARCHAR(100) NOT NULL,
  `new_unit_price` DECIMAL(12,2) NOT NULL,
  `new_purchase_months` BIGINT NOT NULL,
  `new_charge_amount` DECIMAL(12,2) NOT NULL,
  `pool_handle_method` VARCHAR(20) NULL,
  `sharing_type` VARCHAR(20) NULL,
  `agent_pool_id` BIGINT NULL,
  `new_pool_name` VARCHAR(100) NULL,
  `subtotal` DECIMAL(14,2) NOT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_plan_change_order_items_plan_change_order_id` (`plan_change_order_id`),
  KEY `ix_plan_change_order_items_order` (`plan_change_order_id`),
  KEY `ix_plan_change_order_items_card` (`card_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `pool_usage_snapshots` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `pool_id` BIGINT NOT NULL,
  `month` VARCHAR(10) NOT NULL,
  `total_cards` BIGINT NOT NULL DEFAULT 0,
  `activated_cards` BIGINT NOT NULL DEFAULT 0,
  `total_capacity_mb` DECIMAL(16,2) NOT NULL DEFAULT 0,
  `actual_capacity_mb` DECIMAL(16,2) NOT NULL DEFAULT 0,
  `topup_capacity_mb` DECIMAL(16,2) NOT NULL DEFAULT 0,
  `used_capacity_mb` DECIMAL(16,2) NOT NULL DEFAULT 0,
  `remaining_capacity_mb` DECIMAL(16,2) NOT NULL DEFAULT 0,
  `computed_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_pool_usage_snapshot_pool` (`pool_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `profit_rules` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(64) NOT NULL,
  `source_level` SMALLINT NOT NULL,
  `target_level` SMALLINT NOT NULL,
  `calc_type` VARCHAR(20) NOT NULL,
  `calc_config` JSON NOT NULL,
  `priority` BIGINT NULL DEFAULT 100,
  `status` SMALLINT NULL DEFAULT 1,
  `remark` VARCHAR(256) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_profit_rules_levels` (`source_level`,`target_level`),
  KEY `ix_profit_rules_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `profit_settlements` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `batch_no` VARCHAR(32) NULL,
  `order_id` BIGINT NOT NULL,
  `source_agent_id` BIGINT NOT NULL,
  `target_agent_id` BIGINT NOT NULL,
  `rule_id` BIGINT NULL,
  `order_amount` DECIMAL(12,2) NOT NULL,
  `profit_amount` DECIMAL(12,2) NOT NULL,
  `calc_detail` JSON NULL,
  `status` VARCHAR(16) NULL DEFAULT 'pending',
  `settle_time` DATETIME(6) NULL,
  `remark` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_profit_settlements_batch_no` (`batch_no`),
  KEY `ix_profit_settlements_order_id` (`order_id`),
  KEY `ix_profit_settlements_target_agent_id` (`target_agent_id`),
  KEY `ix_profit_settlements_status` (`status`),
  KEY `ix_settlement_agent_status` (`target_agent_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `purchase_orders` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `order_no` VARCHAR(100) NOT NULL,
  `idempotency_key` VARCHAR(64) NULL,
  `agent_id` BIGINT NOT NULL,
  `sales_person_id` BIGINT NULL,
  `status` VARCHAR(16) NOT NULL DEFAULT '待审核',
  `return_reason` LONGTEXT NULL,
  `returned_at` DATETIME(6) NULL,
  `delivery_method` VARCHAR(100) NULL DEFAULT '商家邮寄',
  `express_company` VARCHAR(100) NULL,
  `tracking_no` VARCHAR(100) NULL,
  `auto_deduct` BIGINT NOT NULL DEFAULT 1,
  `total_quantity` BIGINT NOT NULL,
  `total_amount` DECIMAL(12,2) NOT NULL,
  `card_fee_deducted` BIGINT NOT NULL DEFAULT 0,
  `card_fee_bill_id` BIGINT NULL,
  `version` BIGINT NOT NULL DEFAULT 0,
  `projects` LONGTEXT NULL,
  `project_no` VARCHAR(100) NULL,
  `project_status` VARCHAR(100) NULL,
  `project_config` LONGTEXT NULL,
  `extra_projects` LONGTEXT NULL,
  `delivery_address_id` BIGINT NULL,
  `remarks` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_purchase_orders_order_no` (`order_no`),
  KEY `ix_po_agent` (`agent_id`),
  KEY `ix_po_sales` (`sales_person_id`),
  KEY `ix_po_status` (`status`),
  KEY `ix_po_created` (`created_at`),
  `_uq_6_0` BIGINT GENERATED ALWAYS AS (CASE WHEN idempotency_key IS NOT NULL THEN `agent_id` ELSE NULL END) VIRTUAL,
  `_uq_6_1` VARCHAR(64) GENERATED ALWAYS AS (CASE WHEN idempotency_key IS NOT NULL THEN `idempotency_key` ELSE NULL END) VIRTUAL,
  UNIQUE KEY `uq_po_idempotency` (`_uq_6_0`,`_uq_6_1`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `rate_plans` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `operator_id` BIGINT NOT NULL,
  `code` VARCHAR(32) NOT NULL,
  `name` VARCHAR(64) NOT NULL,
  `plan_type` VARCHAR(20) NOT NULL DEFAULT 'data',
  `description` LONGTEXT NULL,
  `price` DOUBLE NULL DEFAULT 0.0,
  `flow_quota` BIGINT NULL DEFAULT 0,
  `voice_quota` BIGINT NULL DEFAULT 0,
  `sms_quota` BIGINT NULL DEFAULT 0,
  `validity_days` BIGINT NULL DEFAULT 30,
  `status` SMALLINT NULL DEFAULT 1,
  `sort_order` BIGINT NULL DEFAULT 0,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_rate_plans_operator` (`operator_id`,`status`),
  UNIQUE KEY `ix_rate_plans_code` (`operator_id`,`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `recharge_orders` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `trade_no` VARCHAR(50) NOT NULL,
  `amount_type` VARCHAR(20) NOT NULL,
  `amount` DECIMAL(12,2) NOT NULL,
  `voucher_url` VARCHAR(500) NULL,
  `promised_time` DATETIME(6) NULL,
  `status` VARCHAR(20) NOT NULL DEFAULT 'pending',
  `remark` LONGTEXT NULL,
  `approver_id` BIGINT NULL,
  `approved_at` DATETIME(6) NULL,
  `agent_name` VARCHAR(100) NULL,
  `creator_name` VARCHAR(100) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_recharge_orders_agent_id` (`agent_id`),
  UNIQUE KEY `uq_recharge_orders_trade_no` (`trade_no`),
  KEY `ix_recharge_orders_status` (`status`),
  KEY `ix_recharge_orders_agent_status` (`agent_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `renewal_orders` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `order_no` VARCHAR(50) NOT NULL,
  `total_amount` DECIMAL(12,2) NOT NULL DEFAULT 0,
  `card_count` BIGINT NOT NULL DEFAULT 0,
  `status` VARCHAR(16) NOT NULL DEFAULT 'pending',
  `remark` LONGTEXT NULL,
  `reject_reason` VARCHAR(500) NULL,
  `approver_id` BIGINT NULL,
  `approved_at` DATETIME(6) NULL,
  `completed_at` DATETIME(6) NULL,
  `reversed_at` DATETIME(6) NULL,
  `reverse_reason` VARCHAR(500) NULL,
  `source` VARCHAR(16) NOT NULL DEFAULT 'client',
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_renewal_orders_agent_id` (`agent_id`),
  UNIQUE KEY `uq_renewal_orders_order_no` (`order_no`),
  KEY `ix_renewal_orders_agent_status` (`agent_id`,`status`),
  KEY `ix_renewal_orders_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `renewal_order_items` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `renewal_order_id` BIGINT NOT NULL,
  `base_product_id` BIGINT NOT NULL,
  `product_name` VARCHAR(100) NOT NULL,
  `unit_price` DECIMAL(12,2) NOT NULL,
  `total_period_months` BIGINT NOT NULL,
  `service_cycle` BIGINT NOT NULL DEFAULT 1,
  `purchase_period_count` BIGINT NOT NULL DEFAULT 1,
  `card_count` BIGINT NOT NULL,
  `renewal_months` BIGINT NOT NULL,
  `iccid_list` LONGTEXT NULL,
  `subtotal` DECIMAL(14,2) NOT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_renewal_order_items_renewal_order_id` (`renewal_order_id`),
  KEY `ix_renewal_order_items_order` (`renewal_order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `roles` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(50) NOT NULL,
  `description` VARCHAR(500) NULL,
  `status` SMALLINT NOT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `role_menu_permissions` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `role_id` BIGINT NOT NULL,
  `menu_key` VARCHAR(100) NOT NULL,
  `sub_menu_keys` LONGTEXT NULL,
  `permissions` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `rollover_states` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `job_key` VARCHAR(64) NOT NULL,
  `last_success_month` VARCHAR(6) NULL,
  `last_success_at` DATETIME(6) NULL,
  `last_run_at` DATETIME(6) NULL,
  `last_updated_rows` BIGINT NULL DEFAULT 0,
  `last_message` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_rollover_states_job_key` (`job_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `sales_monthly_performances` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `month` VARCHAR(6) NOT NULL,
  `sales_person_id` BIGINT NULL,
  `total_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `new_card_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `new_package_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `new_function_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `existing_package_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `existing_traffic_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `existing_voice_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `existing_function_amount` DECIMAL(12,2) NULL DEFAULT 0,
  `new_card_count` BIGINT NULL DEFAULT 0,
  `new_customer_count` BIGINT NULL DEFAULT 0,
  `total_customer_count` BIGINT NULL DEFAULT 0,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `ix_smp_month_sales` (`month`,`sales_person_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `shopping_cart_items` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `agent_product_id` BIGINT NOT NULL,
  `base_product_id` BIGINT NOT NULL,
  `quantity` BIGINT NOT NULL DEFAULT 1,
  `period_count` BIGINT NOT NULL DEFAULT 1,
  `card_material` VARCHAR(50) NULL DEFAULT '普通插拔卡',
  `card_size` VARCHAR(50) NULL DEFAULT '标准卡',
  `remark` VARCHAR(200) NULL,
  `unit_price` DECIMAL(12,2) NULL,
  `sharing_type` VARCHAR(20) NULL,
  `agent_pool_id` BIGINT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_cart_agent` (`agent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `sim_card_inventories` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `card_id` BIGINT NOT NULL,
  `batch_id` BIGINT NULL,
  `supplier_id` BIGINT NOT NULL,
  `carrier_account_id` BIGINT NOT NULL,
  `pool_id` BIGINT NULL,
  `carrier_product_id` BIGINT NULL,
  `carrier_product_tier_id` BIGINT NULL,
  `card_type_id` BIGINT NULL,
  `billing_mode` VARCHAR(10) NOT NULL,
  `apn_params` VARCHAR(500) NULL,
  `vpdn_group_id` VARCHAR(100) NULL,
  `carrier_status` VARCHAR(50) NULL,
  `card_material` VARCHAR(100) NULL,
  `card_size` VARCHAR(100) NULL,
  `overspeed_stop` SMALLINT NULL DEFAULT 0,
  `silence_period` BIGINT NULL,
  `test_period` DATE NULL,
  `test_months` BIGINT NULL,
  `activation_time` DATETIME(6) NULL,
  `inbound_time` DATETIME(6) NULL,
  `data_update_time` DATETIME(6) NULL,
  `flow_attribute` VARCHAR(100) NULL,
  `cycle_quantity` BIGINT NULL DEFAULT 1,
  `other_services` VARCHAR(500) NULL,
  `remarks` LONGTEXT NULL,
  `status` VARCHAR(10) NOT NULL DEFAULT '在库',
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_sim_card_inventories_card_id` (`card_id`),
  KEY `idx_sci_batch` (`batch_id`),
  KEY `idx_sci_supplier` (`supplier_id`),
  KEY `idx_sci_account` (`carrier_account_id`),
  KEY `idx_sci_carrier_status` (`carrier_status`),
  KEY `idx_sci_status` (`status`),
  KEY `idx_sci_activation` (`activation_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `sms_interface_rules` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `carrier_account_id` BIGINT NOT NULL,
  `rule_key` VARCHAR(64) NOT NULL,
  `rule_name` VARCHAR(128) NOT NULL,
  `rule_value` VARCHAR(256) NOT NULL DEFAULT '',
  `unit` VARCHAR(32) NULL DEFAULT '',
  `start_time` VARCHAR(5) NULL DEFAULT '',
  `description` VARCHAR(512) NULL DEFAULT '',
  `sort_order` BIGINT NULL DEFAULT 0,
  `status` SMALLINT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `sms_records` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `msg_id` VARCHAR(64) NULL,
  `direction` VARCHAR(10) NOT NULL,
  `sender` VARCHAR(100) NULL,
  `iccid` VARCHAR(50) NULL,
  `msisdn` VARCHAR(50) NULL,
  `imsi` VARCHAR(50) NULL,
  `content` LONGTEXT NOT NULL,
  `submit_status` VARCHAR(50) NULL,
  `receipt_status` VARCHAR(50) NULL,
  `receipt_detail` VARCHAR(200) NULL,
  `submit_time` DATETIME(6) NULL,
  `receipt_time` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `idx_sms_iccid` (`iccid`),
  KEY `idx_sms_direction` (`direction`),
  KEY `idx_sms_submit_time` (`submit_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `sms_templates` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NULL,
  `name` VARCHAR(128) NOT NULL,
  `content` LONGTEXT NOT NULL,
  `signature_id` BIGINT NULL,
  `carrier_account_id` BIGINT NULL,
  `description` VARCHAR(512) NULL DEFAULT '',
  `status` SMALLINT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `sms_signatures` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NULL,
  `name` VARCHAR(64) NOT NULL,
  `content` VARCHAR(64) NOT NULL,
  `carrier_account_id` BIGINT NULL,
  `description` VARCHAR(256) NULL DEFAULT '',
  `status` SMALLINT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `suppliers` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(200) NOT NULL,
  `code` VARCHAR(50) NULL,
  `status` SMALLINT NULL DEFAULT 1,
  `contracting_party_id` BIGINT NULL,
  `contact_person` VARCHAR(100) NULL,
  `contact_phone` VARCHAR(20) NULL,
  `contact_email` VARCHAR(200) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `topup_orders` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `order_no` VARCHAR(50) NOT NULL,
  `total_amount` DECIMAL(12,2) NOT NULL DEFAULT 0,
  `scope` VARCHAR(16) NOT NULL,
  `status` VARCHAR(16) NOT NULL DEFAULT 'pending',
  `remark` LONGTEXT NULL,
  `reject_reason` VARCHAR(500) NULL,
  `approver_id` BIGINT NULL,
  `approved_at` DATETIME(6) NULL,
  `completed_at` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_topup_orders_agent_id` (`agent_id`),
  UNIQUE KEY `uq_topup_orders_order_no` (`order_no`),
  KEY `ix_topup_orders_agent_status` (`agent_id`,`status`),
  KEY `ix_topup_orders_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `topup_order_items` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `topup_order_id` BIGINT NOT NULL,
  `card_id` BIGINT NULL,
  `iccid` VARCHAR(50) NULL,
  `agent_pool_id` BIGINT NULL,
  `topup_product_id` BIGINT NULL,
  `product_name` VARCHAR(100) NOT NULL,
  `capacity` DECIMAL(10,2) NOT NULL,
  `price` DECIMAL(12,2) NOT NULL,
  `count` BIGINT NOT NULL DEFAULT 1,
  `subtotal` DECIMAL(12,2) NOT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_topup_order_items_topup_order_id` (`topup_order_id`),
  KEY `ix_topup_order_items_order` (`topup_order_id`),
  KEY `ix_topup_order_items_card` (`card_id`),
  KEY `ix_topup_order_items_pool` (`agent_pool_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `transfers` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `event_batch` VARCHAR(100) NOT NULL,
  `transaction_no` VARCHAR(200) NULL,
  `transfer_type` VARCHAR(16) NOT NULL,
  `amount` DECIMAL(12,2) NOT NULL,
  `balance_after` DECIMAL(12,2) NULL,
  `payment_method` VARCHAR(100) NULL,
  `recorder` VARCHAR(100) NULL,
  `remarks` LONGTEXT NULL,
  `push_status` VARCHAR(50) NULL,
  `push_params` LONGTEXT NULL,
  `push_to_agent_time` DATETIME(6) NULL,
  `transfer_date` DATE NOT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_tr_agent` (`agent_id`),
  KEY `ix_tr_batch` (`event_batch`),
  KEY `ix_tr_type` (`transfer_type`),
  KEY `ix_tr_date` (`transfer_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `usage_collect_state` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `job` VARCHAR(20) NOT NULL,
  `target_date` VARCHAR(8) NOT NULL,
  `carrier_account_id` BIGINT NOT NULL,
  `shard_index` BIGINT NULL,
  `status` VARCHAR(16) NOT NULL,
  `total_cards` BIGINT NOT NULL DEFAULT 0,
  `written_count` BIGINT NOT NULL DEFAULT 0,
  `no_agent_count` BIGINT NOT NULL DEFAULT 0,
  `orphan_count` BIGINT NOT NULL DEFAULT 0,
  `failed_count` BIGINT NOT NULL DEFAULT 0,
  `batch_total` BIGINT NOT NULL DEFAULT 0,
  `batch_failed` BIGINT NOT NULL DEFAULT 0,
  `attempt` BIGINT NOT NULL DEFAULT 0,
  `skip_kind` VARCHAR(20) NOT NULL,
  `error_message` LONGTEXT NULL,
  `started_at` DATETIME(6) NULL,
  `finished_at` DATETIME(6) NULL,
  `last_heartbeat` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_usage_collect_state_target_date` (`target_date`),
  KEY `ix_usage_collect_state_carrier_account_id` (`carrier_account_id`),
  KEY `ix_usage_collect_state_status` (`status`),
  UNIQUE KEY `uq_ucs_job_date_account` (`job`,`target_date`,`carrier_account_id`),
  KEY `ix_ucs_job_date` (`job`,`target_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `user_business_types` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(100) NOT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `wallets` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `agent_id` BIGINT NOT NULL,
  `balance` DECIMAL(12,2) NOT NULL DEFAULT 0,
  `frozen_amount` DECIMAL(12,2) NOT NULL DEFAULT 0,
  `credit_limit` DECIMAL(12,2) NOT NULL DEFAULT 0,
  `credit_used` DECIMAL(12,2) NOT NULL DEFAULT 0,
  `total_recharged` DECIMAL(14,2) NULL DEFAULT 0,
  `total_withdrawn` DECIMAL(14,2) NULL DEFAULT 0,
  `total_profit` DECIMAL(14,2) NULL DEFAULT 0,
  `status` SMALLINT NULL DEFAULT 1,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_wallets_agent_id` (`agent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE `wallet_logs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `wallet_id` BIGINT NOT NULL,
  `amount` DECIMAL(12,2) NOT NULL,
  `balance_before` DECIMAL(12,2) NOT NULL,
  `balance_after` DECIMAL(12,2) NOT NULL,
  `log_type` VARCHAR(20) NOT NULL,
  `ref_id` BIGINT NULL,
  `remark` LONGTEXT NULL,
  `created_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updated_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`id`),
  KEY `ix_wallet_logs_wallet_id` (`wallet_id`),
  KEY `ix_wallet_logs_log_type` (`log_type`),
  KEY `ix_wallet_logs_wallet_type` (`wallet_id`,`log_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

ALTER TABLE `agents` ADD CONSTRAINT `fk_agents_parent_id` FOREIGN KEY (`parent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `agent_products` ADD CONSTRAINT `fk_agent_products_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `agent_products` ADD CONSTRAINT `fk_agent_products_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `agent_products` ADD CONSTRAINT `fk_agent_products_carrier_product_id` FOREIGN KEY (`carrier_product_id`) REFERENCES `carrier_products` (`id`);

ALTER TABLE `agent_product_card_prices` ADD CONSTRAINT `fk_agent_product_card_prices_agent_product_id` FOREIGN KEY (`agent_product_id`) REFERENCES `agent_products` (`id`);

ALTER TABLE `agent_product_excess_pricings` ADD CONSTRAINT `fk_agent_product_excess_pricings_agent_product_id` FOREIGN KEY (`agent_product_id`) REFERENCES `agent_products` (`id`);

ALTER TABLE `agent_product_favorable_prices` ADD CONSTRAINT `fk_agent_product_favorable_prices_agent_product_id` FOREIGN KEY (`agent_product_id`) REFERENCES `agent_products` (`id`);

ALTER TABLE `agent_product_function_fees` ADD CONSTRAINT `fk_agent_product_function_fees_agent_product_id` FOREIGN KEY (`agent_product_id`) REFERENCES `agent_products` (`id`);

ALTER TABLE `agent_sim_cards` ADD CONSTRAINT `fk_agent_sim_cards_sim_inventory_id` FOREIGN KEY (`sim_inventory_id`) REFERENCES `sim_card_inventories` (`id`);

ALTER TABLE `agent_sim_cards` ADD CONSTRAINT `fk_agent_sim_cards_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `agent_sim_cards` ADD CONSTRAINT `fk_agent_sim_cards_carrier_account_id` FOREIGN KEY (`carrier_account_id`) REFERENCES `carrier_accounts` (`id`);

ALTER TABLE `agent_sim_cards` ADD CONSTRAINT `fk_agent_sim_cards_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `agent_sim_cards` ADD CONSTRAINT `fk_agent_sim_cards_carrier_product_id` FOREIGN KEY (`carrier_product_id`) REFERENCES `carrier_products` (`id`);

ALTER TABLE `agent_sim_cards` ADD CONSTRAINT `fk_agent_sim_cards_agent_pool_id` FOREIGN KEY (`agent_pool_id`) REFERENCES `agent_traffic_pools` (`id`);

ALTER TABLE `agent_traffic_pools` ADD CONSTRAINT `fk_agent_traffic_pools_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `agent_traffic_pools` ADD CONSTRAINT `fk_agent_traffic_pools_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `allocation_details` ADD CONSTRAINT `fk_allocation_details_allocation_id` FOREIGN KEY (`allocation_id`) REFERENCES `allocation_records` (`id`);

ALTER TABLE `allocation_details` ADD CONSTRAINT `fk_allocation_details_sim_inventory_id` FOREIGN KEY (`sim_inventory_id`) REFERENCES `sim_card_inventories` (`id`);

ALTER TABLE `allocation_details` ADD CONSTRAINT `fk_allocation_details_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `allocation_records` ADD CONSTRAINT `fk_allocation_records_order_id` FOREIGN KEY (`order_id`) REFERENCES `purchase_orders` (`id`);

ALTER TABLE `api_call_rules` ADD CONSTRAINT `fk_api_call_rules_carrier_account_id` FOREIGN KEY (`carrier_account_id`) REFERENCES `carrier_accounts` (`id`);

ALTER TABLE `balance_logs` ADD CONSTRAINT `fk_balance_logs_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `base_product_card_prices` ADD CONSTRAINT `fk_base_product_card_prices_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `base_product_excess_pricings` ADD CONSTRAINT `fk_base_product_excess_pricings_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `base_product_favorable_prices` ADD CONSTRAINT `fk_base_product_favorable_prices_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `base_product_function_fees` ADD CONSTRAINT `fk_base_product_function_fees_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `base_product_tiers` ADD CONSTRAINT `fk_base_product_tiers_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `batch_operation_details` ADD CONSTRAINT `fk_batch_operation_details_batch_operation_id` FOREIGN KEY (`batch_operation_id`) REFERENCES `batch_operations` (`id`);

ALTER TABLE `cards` ADD CONSTRAINT `fk_cards_operator_id` FOREIGN KEY (`operator_id`) REFERENCES `operator_configs` (`id`);

ALTER TABLE `cards` ADD CONSTRAINT `fk_cards_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `cards` ADD CONSTRAINT `fk_cards_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `cards` ADD CONSTRAINT `fk_cards_pool_id` FOREIGN KEY (`pool_id`) REFERENCES `carrier_traffic_pools` (`id`);

ALTER TABLE `cards` ADD CONSTRAINT `fk_cards_agent_pool_id` FOREIGN KEY (`agent_pool_id`) REFERENCES `agent_traffic_pools` (`id`);

ALTER TABLE `card_logs` ADD CONSTRAINT `fk_card_logs_card_id` FOREIGN KEY (`card_id`) REFERENCES `cards` (`id`);

ALTER TABLE `realname_records` ADD CONSTRAINT `fk_realname_records_card_id` FOREIGN KEY (`card_id`) REFERENCES `cards` (`id`);

ALTER TABLE `card_prices` ADD CONSTRAINT `fk_card_prices_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `carrier_accounts` ADD CONSTRAINT `fk_carrier_accounts_supplier_id` FOREIGN KEY (`supplier_id`) REFERENCES `suppliers` (`id`);

ALTER TABLE `carrier_accounts` ADD CONSTRAINT `fk_carrier_accounts_business_person_id` FOREIGN KEY (`business_person_id`) REFERENCES `business_persons` (`id`);

ALTER TABLE `carrier_account_logs` ADD CONSTRAINT `fk_carrier_account_logs_carrier_account_id` FOREIGN KEY (`carrier_account_id`) REFERENCES `carrier_accounts` (`id`);

ALTER TABLE `carrier_account_product_bindings` ADD CONSTRAINT `fk_carrier_account_product_bindings_carrier_account_id` FOREIGN KEY (`carrier_account_id`) REFERENCES `carrier_accounts` (`id`);

ALTER TABLE `carrier_account_product_bindings` ADD CONSTRAINT `fk_carrier_account_product_bindings_carrier_product_id` FOREIGN KEY (`carrier_product_id`) REFERENCES `carrier_products` (`id`) ON DELETE CASCADE;

ALTER TABLE `carrier_products` ADD CONSTRAINT `fk_carrier_products_carrier_account_id` FOREIGN KEY (`carrier_account_id`) REFERENCES `carrier_accounts` (`id`);

ALTER TABLE `carrier_products` ADD CONSTRAINT `fk_carrier_products_traffic_pool_id` FOREIGN KEY (`traffic_pool_id`) REFERENCES `carrier_traffic_pools` (`id`);

ALTER TABLE `credit_records` ADD CONSTRAINT `fk_credit_records_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `inbound_records` ADD CONSTRAINT `fk_inbound_records_warehouse_id` FOREIGN KEY (`warehouse_id`) REFERENCES `warehouses` (`id`);

ALTER TABLE `inbound_records` ADD CONSTRAINT `fk_inbound_records_supplier_id` FOREIGN KEY (`supplier_id`) REFERENCES `suppliers` (`id`);

ALTER TABLE `outbound_records` ADD CONSTRAINT `fk_outbound_records_warehouse_id` FOREIGN KEY (`warehouse_id`) REFERENCES `warehouses` (`id`);

ALTER TABLE `stock_takes` ADD CONSTRAINT `fk_stock_takes_warehouse_id` FOREIGN KEY (`warehouse_id`) REFERENCES `warehouses` (`id`);

ALTER TABLE `inventory_batches` ADD CONSTRAINT `fk_inventory_batches_supplier_id` FOREIGN KEY (`supplier_id`) REFERENCES `suppliers` (`id`);

ALTER TABLE `inventory_batches` ADD CONSTRAINT `fk_inventory_batches_carrier_account_id` FOREIGN KEY (`carrier_account_id`) REFERENCES `carrier_accounts` (`id`);

ALTER TABLE `inventory_batches` ADD CONSTRAINT `fk_inventory_batches_carrier_product_id` FOREIGN KEY (`carrier_product_id`) REFERENCES `carrier_products` (`id`);

ALTER TABLE `inventory_batches` ADD CONSTRAINT `fk_inventory_batches_carrier_product_tier_id` FOREIGN KEY (`carrier_product_tier_id`) REFERENCES `carrier_product_tiers` (`id`);

ALTER TABLE `inventory_batches` ADD CONSTRAINT `fk_inventory_batches_card_type_id` FOREIGN KEY (`card_type_id`) REFERENCES `card_types` (`id`);

ALTER TABLE `monthly_bills` ADD CONSTRAINT `fk_monthly_bills_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `monthly_bills` ADD CONSTRAINT `fk_monthly_bills_purchase_order_id` FOREIGN KEY (`purchase_order_id`) REFERENCES `purchase_orders` (`id`);

ALTER TABLE `monthly_bill_details` ADD CONSTRAINT `fk_monthly_bill_details_bill_id` FOREIGN KEY (`bill_id`) REFERENCES `monthly_bills` (`id`);

ALTER TABLE `monthly_bill_details` ADD CONSTRAINT `fk_monthly_bill_details_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `monthly_bill_details` ADD CONSTRAINT `fk_monthly_bill_details_card_id` FOREIGN KEY (`card_id`) REFERENCES `cards` (`id`);

ALTER TABLE `monthly_bill_details` ADD CONSTRAINT `fk_monthly_bill_details_order_item_id` FOREIGN KEY (`order_item_id`) REFERENCES `order_items` (`id`);

ALTER TABLE `one_link_tokens` ADD CONSTRAINT `fk_one_link_tokens_carrier_account_id` FOREIGN KEY (`carrier_account_id`) REFERENCES `carrier_accounts` (`id`);

ALTER TABLE `operation_histories` ADD CONSTRAINT `fk_operation_histories_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `orders` ADD CONSTRAINT `fk_orders_card_id` FOREIGN KEY (`card_id`) REFERENCES `cards` (`id`);

ALTER TABLE `orders` ADD CONSTRAINT `fk_orders_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `order_items` ADD CONSTRAINT `fk_order_items_order_id` FOREIGN KEY (`order_id`) REFERENCES `purchase_orders` (`id`);

ALTER TABLE `order_items` ADD CONSTRAINT `fk_order_items_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `order_items` ADD CONSTRAINT `fk_order_items_agent_pool_id` FOREIGN KEY (`agent_pool_id`) REFERENCES `agent_traffic_pools` (`id`);

ALTER TABLE `package_prices` ADD CONSTRAINT `fk_package_prices_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `profit_settlements` ADD CONSTRAINT `fk_profit_settlements_order_id` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`);

ALTER TABLE `profit_settlements` ADD CONSTRAINT `fk_profit_settlements_source_agent_id` FOREIGN KEY (`source_agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `profit_settlements` ADD CONSTRAINT `fk_profit_settlements_target_agent_id` FOREIGN KEY (`target_agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `profit_settlements` ADD CONSTRAINT `fk_profit_settlements_rule_id` FOREIGN KEY (`rule_id`) REFERENCES `profit_rules` (`id`);

ALTER TABLE `purchase_orders` ADD CONSTRAINT `fk_purchase_orders_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `purchase_orders` ADD CONSTRAINT `fk_purchase_orders_sales_person_id` FOREIGN KEY (`sales_person_id`) REFERENCES `agents` (`id`);

ALTER TABLE `rate_plans` ADD CONSTRAINT `fk_rate_plans_operator_id` FOREIGN KEY (`operator_id`) REFERENCES `operator_configs` (`id`);

ALTER TABLE `shopping_cart_items` ADD CONSTRAINT `fk_shopping_cart_items_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `shopping_cart_items` ADD CONSTRAINT `fk_shopping_cart_items_agent_product_id` FOREIGN KEY (`agent_product_id`) REFERENCES `agent_products` (`id`);

ALTER TABLE `shopping_cart_items` ADD CONSTRAINT `fk_shopping_cart_items_base_product_id` FOREIGN KEY (`base_product_id`) REFERENCES `base_products` (`id`);

ALTER TABLE `shopping_cart_items` ADD CONSTRAINT `fk_shopping_cart_items_agent_pool_id` FOREIGN KEY (`agent_pool_id`) REFERENCES `agent_traffic_pools` (`id`);

ALTER TABLE `sim_card_inventories` ADD CONSTRAINT `fk_sim_card_inventories_card_id` FOREIGN KEY (`card_id`) REFERENCES `cards` (`id`);

ALTER TABLE `sim_card_inventories` ADD CONSTRAINT `fk_sim_card_inventories_batch_id` FOREIGN KEY (`batch_id`) REFERENCES `inventory_batches` (`id`);

ALTER TABLE `sim_card_inventories` ADD CONSTRAINT `fk_sim_card_inventories_supplier_id` FOREIGN KEY (`supplier_id`) REFERENCES `suppliers` (`id`);

ALTER TABLE `sim_card_inventories` ADD CONSTRAINT `fk_sim_card_inventories_carrier_account_id` FOREIGN KEY (`carrier_account_id`) REFERENCES `carrier_accounts` (`id`);

ALTER TABLE `sim_card_inventories` ADD CONSTRAINT `fk_sim_card_inventories_pool_id` FOREIGN KEY (`pool_id`) REFERENCES `carrier_traffic_pools` (`id`);

ALTER TABLE `sim_card_inventories` ADD CONSTRAINT `fk_sim_card_inventories_carrier_product_id` FOREIGN KEY (`carrier_product_id`) REFERENCES `carrier_products` (`id`);

ALTER TABLE `sim_card_inventories` ADD CONSTRAINT `fk_sim_card_inventories_carrier_product_tier_id` FOREIGN KEY (`carrier_product_tier_id`) REFERENCES `carrier_product_tiers` (`id`);

ALTER TABLE `sim_card_inventories` ADD CONSTRAINT `fk_sim_card_inventories_card_type_id` FOREIGN KEY (`card_type_id`) REFERENCES `card_types` (`id`);

ALTER TABLE `sms_interface_rules` ADD CONSTRAINT `fk_sms_interface_rules_carrier_account_id` FOREIGN KEY (`carrier_account_id`) REFERENCES `carrier_accounts` (`id`);

ALTER TABLE `transfers` ADD CONSTRAINT `fk_transfers_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `wallets` ADD CONSTRAINT `fk_wallets_agent_id` FOREIGN KEY (`agent_id`) REFERENCES `agents` (`id`);

ALTER TABLE `wallet_logs` ADD CONSTRAINT `fk_wallet_logs_wallet_id` FOREIGN KEY (`wallet_id`) REFERENCES `wallets` (`id`);
