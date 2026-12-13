-- Indexes chosen from the actual query patterns; each one is justified and measured in docs/PERFORMANCE.md.
-- (station, id): booking/order lists WITHOUT a status filter, ordered by id DESC, LIMIT n  -> no filesort over the whole station
CREATE INDEX idx_bookings_station_id ON bookings(from_station_id, id);
CREATE INDEX idx_orders_station_id ON orders(station_id, id);
-- covering index for the dashboard GROUP BY status with SUM(charge) -> index-only scan
CREATE INDEX idx_bookings_dashboard ON bookings(from_station_id, status, charge);
-- "which partners are busy": status filter first, because active bookings are a tiny fraction of all rows
CREATE INDEX idx_bookings_status_partner ON bookings(status, partner_id);
-- overlap check (hot path of allocation, runs under the partner lock): partner + active status + time range, all inside the index
CREATE INDEX idx_bookings_partner_active ON bookings(partner_id, status, service_start, service_end);
