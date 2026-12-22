CREATE TABLE open_api_nonces (
 api_id VARCHAR(100) NOT NULL,
 nonce VARCHAR(128) NOT NULL,
 expires_at DATETIME NOT NULL,
 PRIMARY KEY (api_id,nonce),
 KEY ix_open_nonce_expiry (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

INSERT INTO api_interfaces(code,name,interface_type,default_enabled)
SELECT x.code,x.name,'query',1 FROM (
 SELECT 'account.info' code,'账户信息' name UNION ALL
 SELECT 'simcard.info','卡片详情' UNION ALL
 SELECT 'simcard.info.batch','批量卡片详情' UNION ALL
 SELECT 'simcard.list','卡片列表' UNION ALL
 SELECT 'simcard.flow','卡片流量' UNION ALL
 SELECT 'simcard.flow.batch','批量卡片流量' UNION ALL
 SELECT 'pool.list','流量池列表' UNION ALL
 SELECT 'pool.usage','流量池用量' UNION ALL
 SELECT 'pool.members','流量池成员' UNION ALL
 SELECT 'package.list','套餐列表'
) x WHERE NOT EXISTS (SELECT 1 FROM api_interfaces i WHERE i.code=x.code);

CREATE TABLE agent_feishu_configs (
 agent_id BIGINT PRIMARY KEY,
 enabled SMALLINT NOT NULL DEFAULT 0,
 app_id VARCHAR(100) NOT NULL DEFAULT '',
 app_secret VARCHAR(500) NOT NULL DEFAULT '',
 verification_token VARCHAR(500) NOT NULL DEFAULT '',
 chat_id VARCHAR(200) NOT NULL DEFAULT '',
 bot_open_id VARCHAR(200) NOT NULL DEFAULT ''
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;
