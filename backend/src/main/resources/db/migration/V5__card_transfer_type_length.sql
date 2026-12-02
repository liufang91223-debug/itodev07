-- The original VARCHAR(10) cannot hold the business value 'transfer_again'.
ALTER TABLE card_transfer_records MODIFY transfer_type VARCHAR(20) NOT NULL DEFAULT 'transfer';
