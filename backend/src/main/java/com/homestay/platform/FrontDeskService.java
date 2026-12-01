package com.homestay.platform;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FrontDeskService {
  private final JdbcTemplate jdbc;
  private final GuestDataProtectionService protection;
  private final AuditService audit;

  public FrontDeskService(JdbcTemplate jdbc, GuestDataProtectionService protection, AuditService audit) {
    this.jdbc = jdbc;
    this.protection = protection;
    this.audit = audit;
  }

  public record GuestInput(Long id, @NotBlank @Size(max = 80) String name,
      @Pattern(regexp = "ID_CARD|PASSPORT|OTHER") String idType,
      @Size(max = 64) String idNo, @Size(max = 32) String phone, boolean primary) {}

  @Transactional
  public void saveGuest(String orderNo, Long operatorId, GuestInput input) {
    Map<String, Object> order = order(orderNo);
    requireGuestEditing(order);
    Object orderId = order.get("id");
    Map<String, Object> previous = Map.of();
    if (input.id() != null) {
      var rows = jdbc.queryForList("SELECT id_type, id_no_ciphertext, id_no_hash, id_no_masked FROM reservation_guest "
          + "WHERE id=? AND reservation_id=? AND reservation_room_id IS NULL FOR UPDATE", input.id(), orderId);
      if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "入住人不存在");
      previous = rows.getFirst();
    }
    String type = input.idType() == null ? "ID_CARD" : input.idType();
    GuestDataProtectionService.ProtectedId id;
    if (input.idNo() == null || input.idNo().isBlank()) {
      if (!type.equals(previous.get("id_type"))) throw conflict("新增入住人或更换证件类型时须提供证件号码");
      id = new GuestDataProtectionService.ProtectedId((String) previous.get("id_no_ciphertext"),
          (String) previous.get("id_no_hash"), (String) previous.get("id_no_masked"));
    } else {
      String number = input.idNo().trim().toUpperCase(java.util.Locale.ROOT);
      if (!number.matches("ID_CARD".equals(type) ? "(?:[0-9]{15}|[0-9]{17}[0-9X])" : "[A-Z0-9-]{3,64}")) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "证件号码格式无效");
      }
      id = protection.protect(number);
    }
    int duplicates = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_guest WHERE reservation_id=? AND id_no_hash=? AND id<>?",
        Integer.class, orderId, id.hash(), input.id() == null ? 0L : input.id());
    if (duplicates > 0) throw conflict("该证件已登记");
    if (input.primary()) jdbc.update("UPDATE reservation_guest SET is_primary=FALSE WHERE reservation_id=?", orderId);
    if (input.id() == null) {
      jdbc.update("INSERT INTO reservation_guest(reservation_id,name,phone,id_type,id_no_ciphertext,id_no_hash,id_no_masked,is_primary) VALUES(?,?,?,?,?,?,?,?)",
          orderId, input.name().trim(), input.phone(), type, id.ciphertext(), id.hash(), id.masked(), input.primary());
    } else {
      jdbc.update("UPDATE reservation_guest SET name=?,phone=?,id_type=?,id_no_ciphertext=?,id_no_hash=?,id_no_masked=?,is_primary=? WHERE id=?",
          input.name().trim(), input.phone(), type, id.ciphertext(), id.hash(), id.masked(), input.primary(), input.id());
    }
    audit.record(operatorId, "STAY_GUEST_SAVE", "RESERVATION", orderNo, "SUCCESS", "登记入住人");
  }

  @Transactional
  public void removeGuest(String orderNo, Long operatorId, Long id) {
    Map<String, Object> order = order(orderNo);
    requireGuestEditing(order);
    if (jdbc.update("DELETE FROM reservation_guest WHERE id=? AND reservation_id=? AND reservation_room_id IS NULL", id, order.get("id")) == 0) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "入住人不存在");
    }
    audit.record(operatorId, "STAY_GUEST_DELETE", "RESERVATION", orderNo, "SUCCESS", "移除入住人");
  }

  public void requireCheckInReady(Object orderId) {
    Integer primary = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_guest WHERE reservation_id=? AND is_primary=TRUE AND name<>'' AND id_no_ciphertext<>''",
        Integer.class, orderId);
    if (primary == null || primary == 0) throw conflict("请先登记主要入住人及证件");
  }

  public void requireDeposit(Object orderId, BigDecimal required) {
    if (required.signum() > 0 && balance(orderId).compareTo(required) < 0) throw conflict("请先收足入住押金");
  }

  static void snapshotTerms(JdbcTemplate jdbc, Object orderId) {
    jdbc.update("""
        UPDATE reservation r JOIN (
          SELECT i.reservation_id, MIN(p.check_in_time) arrival_time, SUM(i.quantity * p.deposit_per_room) deposit
          FROM reservation_item i JOIN room_type t ON t.id=i.room_type_id JOIN property p ON p.id=t.property_id
          WHERE i.reservation_id=? GROUP BY i.reservation_id
        ) terms ON terms.reservation_id=r.id
        SET r.check_in_time_snapshot=terms.arrival_time, r.deposit_required=terms.deposit
        """, orderId);
  }

  public static BigDecimal balance(JdbcTemplate jdbc, Object orderId) {
    return jdbc.queryForObject("SELECT COALESCE(SUM(CASE WHEN entry_type='COLLECT' THEN amount ELSE -amount END),0) "
        + "FROM reservation_deposit WHERE reservation_id=?", BigDecimal.class, orderId);
  }

  BigDecimal balance(Object orderId) {
    return balance(jdbc, orderId);
  }

  @Transactional
  public void recordDeposit(String orderNo, Long operatorId, String type, BigDecimal amount, String method) {
    Map<String, Object> order = order(orderNo);
    Object orderId = order.get("id");
    String status = (String) order.get("status");
    BigDecimal paid = balance(orderId);
    if ("COLLECT".equals(type)) {
      if (!List.of("CONFIRMED", "PARTIALLY_CHECKED_IN", "CHECKED_IN", "PARTIALLY_CHECKED_OUT").contains(status)) {
        throw conflict("当前订单不能收取押金");
      }
      if (paid.add(amount).compareTo((BigDecimal) order.get("deposit_required")) > 0) throw conflict("超过应收押金");
    } else if (amount.compareTo(paid) > 0) {
      throw conflict("超过可退押金");
    }
    jdbc.update("INSERT INTO reservation_deposit(reservation_id,entry_type,amount,method,operator_id) VALUES(?,?,?,?,?)",
        orderId, type, amount, method, operatorId);
    audit.record(operatorId, "DEPOSIT_" + type, "RESERVATION", orderNo, "SUCCESS", amount.toPlainString());
  }

  private Map<String, Object> order(String orderNo) {
    var rows = jdbc.queryForList("SELECT id,status,deposit_required FROM reservation WHERE order_no=? FOR UPDATE", orderNo);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在");
    return rows.getFirst();
  }

  private void requireGuestEditing(Map<String, Object> order) {
    if (!List.of("PENDING_PAYMENT", "CONFIRMED", "PARTIALLY_CHECKED_IN", "CHECKED_IN", "PARTIALLY_CHECKED_OUT").contains(order.get("status"))) {
      throw conflict("当前订单不能修改入住人");
    }
  }

  private ResponseStatusException conflict(String reason) {
    return new ResponseStatusException(HttpStatus.CONFLICT, reason);
  }
}
