CREATE INDEX ix_payment_checkout_window ON payment(checkout_slot, order_created_ms);
