BEGIN;

DROP INDEX IF EXISTS payments_gateway_order_unique;

ALTER TABLE payments RENAME COLUMN gateway_order_id TO merchant_order_id;
ALTER TABLE payments ADD COLUMN gateway_order_id VARCHAR(150);

CREATE UNIQUE INDEX payments_merchant_order_unique ON payments (gateway, merchant_order_id);
CREATE UNIQUE INDEX payments_gateway_order_unique ON payments (gateway, gateway_order_id)
    WHERE gateway_order_id IS NOT NULL;

COMMIT;
