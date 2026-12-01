ALTER TABLE property ADD COLUMN deposit_per_room DECIMAL(12,2) NOT NULL DEFAULT 0;
ALTER TABLE reservation
  ADD COLUMN deposit_required DECIMAL(12,2) NOT NULL DEFAULT 0,
  ADD COLUMN check_in_time_snapshot TIME NOT NULL DEFAULT '14:00:00';
ALTER TABLE reservation_room ADD COLUMN released_from DATE NULL;

UPDATE reservation r
SET check_in_time_snapshot = COALESCE((
  SELECT MIN(p.check_in_time) FROM reservation_item i
  JOIN room_type t ON t.id=i.room_type_id JOIN property p ON p.id=t.property_id
  WHERE i.reservation_id=r.id
), '14:00:00');

CREATE TABLE reservation_deposit (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  reservation_id BIGINT NOT NULL,
  entry_type VARCHAR(10) NOT NULL,
  amount DECIMAL(12,2) NOT NULL,
  method VARCHAR(16) NOT NULL,
  operator_id BIGINT NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_deposit_reservation (reservation_id, id),
  FOREIGN KEY (reservation_id) REFERENCES reservation(id),
  FOREIGN KEY (operator_id) REFERENCES sys_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
