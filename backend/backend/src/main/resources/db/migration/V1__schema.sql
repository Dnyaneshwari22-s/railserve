-- MySQL 8 schema (InnoDB). Foreign keys are table-level: MySQL ignores inline REFERENCES.
CREATE TABLE stations (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  code VARCHAR(10) NOT NULL UNIQUE,
  name VARCHAR(100) NOT NULL);

CREATE TABLE users (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  email VARCHAR(150) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  role VARCHAR(30) NOT NULL,
  station_id BIGINT NULL,
  CONSTRAINT fk_users_station FOREIGN KEY (station_id) REFERENCES stations(id));

CREATE TABLE partners (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL UNIQUE,
  station_id BIGINT NOT NULL,
  name VARCHAR(100) NOT NULL,
  type VARCHAR(10) NOT NULL,
  available BOOLEAN NOT NULL DEFAULT TRUE,
  CONSTRAINT fk_partners_user FOREIGN KEY (user_id) REFERENCES users(id),
  CONSTRAINT fk_partners_station FOREIGN KEY (station_id) REFERENCES stations(id));

CREATE TABLE bookings (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  booking_code VARCHAR(20) NOT NULL UNIQUE,
  idempotency_key VARCHAR(100) NULL UNIQUE,
  passenger_id BIGINT NOT NULL,
  pnr VARCHAR(10) NOT NULL,
  passenger_name VARCHAR(100) NOT NULL,
  train_number VARCHAR(10) NOT NULL,
  journey_date DATE NOT NULL,
  from_station_id BIGINT NOT NULL,
  to_station_id BIGINT NOT NULL,
  luggage_qty INT NOT NULL,
  luggage_category VARCHAR(10) NOT NULL,
  wheelchair BOOLEAN NOT NULL,
  charge BIGINT NOT NULL,
  status VARCHAR(20) NOT NULL,
  partner_id BIGINT NULL,
  service_start DATETIME(6) NOT NULL,
  service_end DATETIME(6) NOT NULL,
  otp_hash VARCHAR(100) NULL,
  otp_expiry DATETIME(6) NULL,
  otp_attempts INT NOT NULL DEFAULT 0,
  completed_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  CONSTRAINT fk_bookings_passenger FOREIGN KEY (passenger_id) REFERENCES users(id),
  CONSTRAINT fk_bookings_from FOREIGN KEY (from_station_id) REFERENCES stations(id),
  CONSTRAINT fk_bookings_to FOREIGN KEY (to_station_id) REFERENCES stations(id),
  CONSTRAINT fk_bookings_partner FOREIGN KEY (partner_id) REFERENCES partners(id));
CREATE INDEX idx_bookings_station_status ON bookings(from_station_id, status);
CREATE INDEX idx_bookings_partner_period ON bookings(partner_id, service_start, service_end);

CREATE TABLE products (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  type VARCHAR(10) NOT NULL,
  name VARCHAR(100) NOT NULL,
  price BIGINT NOT NULL,
  stock INT NOT NULL);

CREATE TABLE orders (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  type VARCHAR(10) NOT NULL,
  customer_id BIGINT NOT NULL,
  station_id BIGINT NOT NULL,
  status VARCHAR(25) NOT NULL,
  total BIGINT NOT NULL,
  partner_id BIGINT NULL,
  otp_hash VARCHAR(100) NULL,
  otp_expiry DATETIME(6) NULL,
  otp_attempts INT NOT NULL DEFAULT 0,
  delivered_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  CONSTRAINT fk_orders_customer FOREIGN KEY (customer_id) REFERENCES users(id),
  CONSTRAINT fk_orders_station FOREIGN KEY (station_id) REFERENCES stations(id),
  CONSTRAINT fk_orders_partner FOREIGN KEY (partner_id) REFERENCES partners(id));
CREATE INDEX idx_orders_station_status ON orders(station_id, status);

CREATE TABLE order_items (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  product_id BIGINT NOT NULL,
  qty INT NOT NULL,
  price BIGINT NOT NULL,
  CONSTRAINT fk_items_order FOREIGN KEY (order_id) REFERENCES orders(id),
  CONSTRAINT fk_items_product FOREIGN KEY (product_id) REFERENCES products(id));

CREATE TABLE status_history (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  entity_type VARCHAR(10) NOT NULL,
  entity_id BIGINT NOT NULL,
  from_status VARCHAR(25) NULL,
  to_status VARCHAR(25) NOT NULL,
  actor_id BIGINT NULL,
  note VARCHAR(200) NULL,
  created_at DATETIME(6) NOT NULL);
CREATE INDEX idx_history_entity ON status_history(entity_type, entity_id);
