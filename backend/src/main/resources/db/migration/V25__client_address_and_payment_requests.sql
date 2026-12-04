ALTER TABLE agent_addresses
  ADD COLUMN province_code VARCHAR(20) NULL,
  ADD COLUMN city_code VARCHAR(20) NULL,
  ADD COLUMN district_code VARCHAR(20) NULL,
  ADD COLUMN customer_contact_id BIGINT NULL,
  ADD UNIQUE KEY uq_address_contact (customer_contact_id),
  ADD CONSTRAINT fk_address_contact FOREIGN KEY (customer_contact_id) REFERENCES customer_contacts(id) ON DELETE SET NULL,
  ADD CONSTRAINT fk_address_province FOREIGN KEY (province_code) REFERENCES administrative_regions(code),
  ADD CONSTRAINT fk_address_city FOREIGN KEY (city_code) REFERENCES administrative_regions(code),
  ADD CONSTRAINT fk_address_district FOREIGN KEY (district_code) REFERENCES administrative_regions(code);

ALTER TABLE purchase_orders ADD COLUMN payment_request_note VARCHAR(500) NULL, ADD COLUMN payment_requested_at DATETIME(6) NULL;
ALTER TABLE recharge_orders ADD COLUMN payment_request_note VARCHAR(500) NULL, ADD COLUMN payment_requested_at DATETIME(6) NULL;
