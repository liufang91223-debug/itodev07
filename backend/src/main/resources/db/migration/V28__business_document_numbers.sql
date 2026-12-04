-- Business number allocation is shared by all application instances.
CREATE TABLE business_number_sequences (
  prefix CHAR(2) NOT NULL,
  day_code CHAR(6) NOT NULL,
  full_date DATE NOT NULL,
  last_seq SMALLINT UNSIGNED NOT NULL DEFAULT 0,
  PRIMARY KEY (prefix,day_code),
  CHECK (last_seq <= 999)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE monthly_bills ADD COLUMN business_no VARCHAR(11) NULL, ADD UNIQUE KEY uq_monthly_bills_business_no (business_no);
ALTER TABLE wallet_logs ADD COLUMN business_no VARCHAR(11) NULL, ADD UNIQUE KEY uq_wallet_logs_business_no (business_no);

-- Reserve existing numbers already in the new format, preserving historical references.
INSERT INTO business_number_sequences(prefix,day_code,full_date,last_seq)
SELECT prefix,day_code,STR_TO_DATE(CONCAT('20',day_code),'%Y%m%d'),MAX(seq)
FROM (
 SELECT LEFT(order_no,2) prefix,SUBSTRING(order_no,3,6) day_code,CAST(RIGHT(order_no,3) AS UNSIGNED) seq FROM purchase_orders WHERE order_no REGEXP '^XS[0-9]{9}$'
 UNION ALL SELECT LEFT(trade_no,2),SUBSTRING(trade_no,3,6),CAST(RIGHT(trade_no,3) AS UNSIGNED) FROM recharge_orders WHERE trade_no REGEXP '^SK[0-9]{9}$'
 UNION ALL SELECT LEFT(batch_no,2),SUBSTRING(batch_no,3,6),CAST(RIGHT(batch_no,3) AS UNSIGNED) FROM inventory_batches WHERE batch_no REGEXP '^RK[0-9]{9}$'
 UNION ALL SELECT LEFT(batch_no,2),SUBSTRING(batch_no,3,6),CAST(RIGHT(batch_no,3) AS UNSIGNED) FROM allocation_records WHERE batch_no REGEXP '^GH[0-9]{9}$'
 UNION ALL SELECT LEFT(batch_no,2),SUBSTRING(batch_no,3,6),CAST(RIGHT(batch_no,3) AS UNSIGNED) FROM card_transfer_records WHERE batch_no REGEXP '^KH[0-9]{9}$'
) existing_numbers
WHERE STR_TO_DATE(CONCAT('20',day_code),'%Y%m%d') IS NOT NULL
GROUP BY prefix,day_code;

-- Keep original IDs and backfill only days whose historical volume fits the format.
CREATE TEMPORARY TABLE business_number_backfill AS
SELECT 'ZD' prefix,id,DATE(created_at) full_date,DATE_FORMAT(created_at,'%y%m%d') day_code,
 ROW_NUMBER() OVER (PARTITION BY DATE(created_at) ORDER BY created_at,id) seq,
 COUNT(*) OVER (PARTITION BY DATE(created_at)) day_count
FROM monthly_bills WHERE created_at >= '2000-01-01' AND created_at < '2100-01-01'
UNION ALL
SELECT 'ZJ',id,DATE(created_at),DATE_FORMAT(created_at,'%y%m%d'),
 ROW_NUMBER() OVER (PARTITION BY DATE(created_at) ORDER BY created_at,id),
 COUNT(*) OVER (PARTITION BY DATE(created_at))
FROM wallet_logs WHERE created_at >= '2000-01-01' AND created_at < '2100-01-01';
UPDATE monthly_bills b JOIN business_number_backfill n ON n.prefix='ZD' AND n.id=b.id AND n.day_count<=999 SET b.business_no=CONCAT(n.prefix,n.day_code,LPAD(n.seq,3,'0'));
UPDATE wallet_logs b JOIN business_number_backfill n ON n.prefix='ZJ' AND n.id=b.id AND n.day_count<=999 SET b.business_no=CONCAT(n.prefix,n.day_code,LPAD(n.seq,3,'0'));
INSERT INTO business_number_sequences(prefix,day_code,full_date,last_seq)
SELECT prefix,day_code,full_date,MAX(seq) FROM business_number_backfill WHERE day_count<=999 GROUP BY prefix,day_code,full_date;
DROP TEMPORARY TABLE business_number_backfill;
