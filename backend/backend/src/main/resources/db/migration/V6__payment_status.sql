-- Simulated payment record kept consistent with the booking/order lifecycle (PAID on creation, REFUNDED on cancellation).
ALTER TABLE bookings ADD COLUMN payment_status VARCHAR(10) NOT NULL DEFAULT 'PAID';
ALTER TABLE orders ADD COLUMN payment_status VARCHAR(10) NOT NULL DEFAULT 'PAID';
