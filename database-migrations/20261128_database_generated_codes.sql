BEGIN;

CREATE SEQUENCE IF NOT EXISTS vendor_code_seq START WITH 1 INCREMENT BY 1 NO CYCLE;
CREATE SEQUENCE IF NOT EXISTS agent_code_seq START WITH 1 INCREMENT BY 1 NO CYCLE;
CREATE SEQUENCE IF NOT EXISTS plan_code_seq START WITH 1 INCREMENT BY 1 NO CYCLE;
CREATE SEQUENCE IF NOT EXISTS farmer_code_seq START WITH 1 INCREMENT BY 1 NO CYCLE;
CREATE SEQUENCE IF NOT EXISTS policy_number_seq START WITH 1 INCREMENT BY 1 NO CYCLE;
CREATE SEQUENCE IF NOT EXISTS payment_number_seq START WITH 1 INCREMENT BY 1 NO CYCLE;
CREATE SEQUENCE IF NOT EXISTS invoice_number_seq START WITH 1 INCREMENT BY 1 NO CYCLE;

DO $$
DECLARE
    has_customer_code BOOLEAN;
    has_farmer_code BOOLEAN;
BEGIN
    SELECT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = current_schema()
          AND table_name = 'farmers'
          AND column_name = 'customer_code'
    ) INTO has_customer_code;
    SELECT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = current_schema()
          AND table_name = 'farmers'
          AND column_name = 'farmer_code'
    ) INTO has_farmer_code;

    IF has_customer_code AND has_farmer_code THEN
        RAISE EXCEPTION 'Both farmers.customer_code and farmers.farmer_code exist; reconcile them before applying this migration';
    ELSIF has_customer_code THEN
        ALTER TABLE farmers RENAME COLUMN customer_code TO farmer_code;
    ELSIF NOT has_farmer_code THEN
        RAISE EXCEPTION 'Neither farmers.customer_code nor farmers.farmer_code exists';
    END IF;
END
$$;

SELECT setval(
    'vendor_code_seq',
    GREATEST(
        COALESCE((SELECT MAX(regexp_replace(vendor_code, '^VND-', '')::bigint)
                  FROM vendors WHERE vendor_code ~ '^VND-[0-9]+$'), 0),
        (SELECT CASE WHEN is_called THEN last_value ELSE last_value - 1 END FROM vendor_code_seq)
    ) + 1,
    false
);
SELECT setval(
    'agent_code_seq',
    GREATEST(
        COALESCE((SELECT MAX(regexp_replace(agent_code, '^AGT-', '')::bigint)
                  FROM vendor_agents WHERE agent_code ~ '^AGT-[0-9]+$'), 0),
        (SELECT CASE WHEN is_called THEN last_value ELSE last_value - 1 END FROM agent_code_seq)
    ) + 1,
    false
);
SELECT setval(
    'plan_code_seq',
    GREATEST(
        COALESCE((SELECT MAX(regexp_replace(plan_code, '^PLN-', '')::bigint)
                  FROM policy_plans WHERE plan_code ~ '^PLN-[0-9]+$'), 0),
        (SELECT CASE WHEN is_called THEN last_value ELSE last_value - 1 END FROM plan_code_seq)
    ) + 1,
    false
);
SELECT setval(
    'farmer_code_seq',
    GREATEST(
        COALESCE((SELECT MAX(regexp_replace(farmer_code, '^FM-[0-9]{4}-', '')::bigint)
                  FROM farmers WHERE farmer_code ~ '^FM-[0-9]{4}-[0-9]+$'), 0),
        (SELECT CASE WHEN is_called THEN last_value ELSE last_value - 1 END FROM farmer_code_seq)
    ) + 1,
    false
);
SELECT setval(
    'policy_number_seq',
    GREATEST(
        COALESCE((SELECT MAX(regexp_replace(policy_number, '^PLC-[0-9]{4}-', '')::bigint)
                  FROM policies WHERE policy_number ~ '^PLC-[0-9]{4}-[0-9]+$'), 0),
        (SELECT CASE WHEN is_called THEN last_value ELSE last_value - 1 END FROM policy_number_seq)
    ) + 1,
    false
);
SELECT setval(
    'payment_number_seq',
    GREATEST(
        COALESCE((SELECT MAX(regexp_replace(payment_number, '^PAY-[0-9]{4}-', '')::bigint)
                  FROM payments WHERE payment_number ~ '^PAY-[0-9]{4}-[0-9]+$'), 0),
        (SELECT CASE WHEN is_called THEN last_value ELSE last_value - 1 END FROM payment_number_seq)
    ) + 1,
    false
);
SELECT setval(
    'invoice_number_seq',
    GREATEST(
        COALESCE((SELECT MAX(regexp_replace(invoice_number, '^INV-[0-9]{4}-', '')::bigint)
                  FROM invoices WHERE invoice_number ~ '^INV-[0-9]{4}-[0-9]+$'), 0),
        (SELECT CASE WHEN is_called THEN last_value ELSE last_value - 1 END FROM invoice_number_seq)
    ) + 1,
    false
);

ALTER TABLE vendors ALTER COLUMN vendor_code
    SET DEFAULT 'VND-' || lpad(nextval('vendor_code_seq')::text, 4, '0');
ALTER TABLE vendor_agents ALTER COLUMN agent_code
    SET DEFAULT 'AGT-' || lpad(nextval('agent_code_seq')::text, 4, '0');
ALTER TABLE policy_plans ALTER COLUMN plan_code
    SET DEFAULT 'PLN-' || lpad(nextval('plan_code_seq')::text, 4, '0');
ALTER TABLE farmers ALTER COLUMN farmer_code
    SET DEFAULT 'FM-' || to_char(CURRENT_DATE, 'YYYY') || '-' || lpad(nextval('farmer_code_seq')::text, 6, '0');
ALTER TABLE policies ALTER COLUMN policy_number
    SET DEFAULT 'PLC-' || to_char(CURRENT_DATE, 'YYYY') || '-' || lpad(nextval('policy_number_seq')::text, 6, '0');
ALTER TABLE payments ALTER COLUMN payment_number
    SET DEFAULT 'PAY-' || to_char(CURRENT_DATE, 'YYYY') || '-' || lpad(nextval('payment_number_seq')::text, 6, '0');
ALTER TABLE invoices ALTER COLUMN invoice_number
    SET DEFAULT 'INV-' || to_char(CURRENT_DATE, 'YYYY') || '-' || lpad(nextval('invoice_number_seq')::text, 6, '0');

COMMIT;
