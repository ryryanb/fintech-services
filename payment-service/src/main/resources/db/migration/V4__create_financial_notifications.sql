CREATE TABLE financial_notifications (
    id UUID PRIMARY KEY,
    customer_id VARCHAR(100) NOT NULL,
    payment_id UUID NOT NULL REFERENCES payments(id),
    event_type VARCHAR(40) NOT NULL,
    title VARCHAR(120) NOT NULL,
    message VARCHAR(300) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    read_at TIMESTAMPTZ,
    CONSTRAINT uq_notification_payment_event UNIQUE (payment_id, event_type)
);

CREATE INDEX ix_financial_notifications_customer_created
    ON financial_notifications(customer_id, created_at DESC);
CREATE INDEX ix_financial_notifications_customer_unread
    ON financial_notifications(customer_id) WHERE read_at IS NULL;
