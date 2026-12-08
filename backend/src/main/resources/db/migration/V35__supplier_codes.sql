-- Reserve existing codes in the generated namespace before backfilling.
CREATE TEMPORARY TABLE supplier_code_sequences AS
SELECT day_code, MAX(seq) AS last_seq
FROM (
  SELECT CONVERT(SUBSTRING(code, 3, 6) USING ascii) AS day_code,
    CAST(RIGHT(code, 3) AS UNSIGNED) AS seq
  FROM suppliers
  WHERE CHAR_LENGTH(code) = 11 AND REGEXP_LIKE(code, '^SU[0-9]{2}(0[1-9]|1[0-2])(0[1-9]|[12][0-9]|3[01])[0-9]{3}$', 'c')
) existing_codes
GROUP BY day_code;

CREATE TEMPORARY TABLE supplier_code_backfill AS
SELECT s.id, CONVERT(DATE_FORMAT(s.created_at, '%y%m%d') USING ascii) AS day_code,
  COALESCE(n.last_seq, 0) + ROW_NUMBER() OVER (
    PARTITION BY DATE_FORMAT(s.created_at, '%y%m%d') ORDER BY s.created_at, s.id
  ) AS seq
FROM suppliers s
LEFT JOIN supplier_code_sequences n ON n.day_code = CONVERT(DATE_FORMAT(s.created_at, '%y%m%d') USING ascii)
WHERE s.code IS NULL OR REGEXP_LIKE(s.code, '^[[:space:]]*$');

-- The sequence table rejects any day beyond the three-digit capacity before supplier rows change.
INSERT INTO business_number_sequences (prefix, day_code, full_date, last_seq)
SELECT 'SU', day_code,
  DATE_ADD(STR_TO_DATE(CONCAT('20', LEFT(day_code, 4), '01'), '%Y%m%d'),
    INTERVAL (CAST(RIGHT(day_code, 2) AS UNSIGNED) - 1) DAY),
  MAX(seq)
FROM (
  SELECT day_code, last_seq AS seq FROM supplier_code_sequences
  UNION ALL
  SELECT day_code, seq FROM supplier_code_backfill
) reserved
GROUP BY day_code;

UPDATE suppliers s JOIN supplier_code_backfill b ON b.id = s.id
SET s.code = CONCAT('SU', b.day_code, LPAD(b.seq, 3, '0'));

DROP TEMPORARY TABLE supplier_code_backfill, supplier_code_sequences;

ALTER TABLE suppliers
  MODIFY COLUMN code VARCHAR(50) COLLATE utf8mb4_0900_as_cs NOT NULL COMMENT '供应商代码',
  ADD CONSTRAINT chk_suppliers_code_nonblank CHECK (NOT REGEXP_LIKE(code, '^[[:space:]]*$'));
