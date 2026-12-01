package com.homestay.platform;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StayDateService {
  private final JdbcTemplate jdbc;
  private final Clock clock;
  private final AuditService audit;
  private final NotificationService notifications;
  private final P0OperationsService operations;

  public StayDateService(JdbcTemplate jdbc, Clock clock, AuditService audit, NotificationService notifications,
      P0OperationsService operations) {
    this.jdbc = jdbc;
    this.clock = clock;
    this.audit = audit;
    this.notifications = notifications;
    this.operations = operations;
  }

  @Transactional
  public void changeDates(String orderNo, Long operatorId, LocalDate start, LocalDate end) {
    var order = order(orderNo);
    Object id = order.get("id");
    String status = (String) order.get("status");
    LocalDate oldStart = date(order.get("check_in"));
    LocalDate oldEnd = date(order.get("check_out"));
    boolean reschedule = "CONFIRMED".equals(status);
    if (!reschedule && !List.of("CHECKED_IN", "PARTIALLY_CHECKED_IN", "PARTIALLY_CHECKED_OUT").contains(status)) {
      throw conflict("当前订单不能变更住期");
    }
    LocalDate today = LocalDate.now(clock);
    if (!end.isAfter(start) || end.isAfter(start.plusDays(366)) || !end.isAfter(today)) {
      throw badRequest("住期须包含 1 至 366 晚，且离店日须晚于今天");
    }
    if (reschedule && start.isBefore(today)) throw badRequest("改期后的入住日不能早于今天");
    if (!reschedule && (!oldStart.equals(start) || !end.isAfter(oldEnd) || today.isAfter(oldEnd))) {
      throw conflict("在住订单只可在原离店日结束前续住");
    }
    if (oldStart.equals(start) && oldEnd.equals(end)) return;

    var assigned = jdbc.queryForList("""
        SELECT rr.id, rr.room_id, rr.released_from,i.unit_price
        FROM reservation_room rr JOIN reservation_item i ON i.id=rr.reservation_item_id
        WHERE rr.reservation_id=? AND rr.status IN ('ASSIGNED','CHECKED_IN') ORDER BY rr.room_id FOR UPDATE
        """, id);
    var items = jdbc.queryForList("SELECT room_type_id,quantity,unit_price FROM reservation_item WHERE reservation_id=? ORDER BY room_type_id", id);
    if (reschedule) {
      var roomIds = new ArrayList<Long>();
      if (assigned.isEmpty()) {
        for (var item : items) {
          int quantity = ((Number) item.get("quantity")).intValue();
          var candidates = jdbc.queryForList("""
              SELECT r.id FROM room r WHERE r.room_type_id=? AND r.status='AVAILABLE'
              AND NOT EXISTS (SELECT 1 FROM inventory_lock l WHERE l.room_id=r.id AND l.order_no<>? AND l.stay_date>=? AND l.stay_date<?)
              AND NOT EXISTS (SELECT 1 FROM inventory_override o WHERE o.room_id=r.id AND o.status='BLOCKED' AND o.stay_date>=? AND o.stay_date<?)
              ORDER BY r.id LIMIT ? FOR UPDATE
              """, Long.class, item.get("room_type_id"), orderNo, start, end, start, end, quantity);
          if (candidates.size() != quantity) throw conflict("目标日期的可售房间不足");
          roomIds.addAll(candidates);
        }
      } else {
        assigned.forEach(room -> roomIds.add(((Number) room.get("room_id")).longValue()));
      }
      jdbc.update("DELETE FROM inventory_lock WHERE order_no=?", orderNo);
      for (Long roomId : roomIds) reserveNights(jdbc, orderNo, roomId, start, end, false);
    } else {
      boolean hasExtension = false;
      for (var room : assigned) {
        if (room.get("released_from") != null) continue;
        reserveNights(jdbc, orderNo, room.get("room_id"), oldEnd, end, true);
        hasExtension = true;
      }
      if (!hasExtension) throw conflict("当前没有可续住的房间");
      jdbc.update("UPDATE reservation_room SET released_from=? WHERE reservation_id=? AND status='CHECKED_OUT' AND released_from IS NULL", oldEnd, id);
    }
    BigDecimal nightly = BigDecimal.ZERO;
    if (reschedule) {
      for (var item : items) nightly = nightly.add(((BigDecimal) item.get("unit_price"))
          .multiply(BigDecimal.valueOf(((Number) item.get("quantity")).longValue())));
    } else {
      for (var room : assigned) if (room.get("released_from") == null) nightly = nightly.add((BigDecimal) room.get("unit_price"));
    }
    long nights = ChronoUnit.DAYS.between(start, end);
    long delta = nights - ChronoUnit.DAYS.between(oldStart, oldEnd);
    jdbc.update("UPDATE reservation SET check_in=?,check_out=?,total_amount=total_amount+? WHERE id=?", start, end,
        nightly.multiply(BigDecimal.valueOf(delta)), id);
    jdbc.update("UPDATE reservation_item SET nights=? WHERE reservation_id=?", nights, id);
    operations.refreshPaymentStatus(order);
    String action = reschedule ? "RESCHEDULED" : "STAY_EXTENDED";
    record(orderNo, operatorId, order, action, status, oldStart + " 至 " + oldEnd + " → " + start + " 至 " + end);
  }

  @Transactional
  public void releaseRooms(String orderNo, Long operatorId, List<Long> roomIds, String action, String reason) {
    var order = order(orderNo);
    Object id = order.get("id");
    String status = (String) order.get("status");
    boolean noShow = "NO_SHOW".equals(action);
    if (!List.of("CONFIRMED", "CHECKED_IN", "PARTIALLY_CHECKED_IN", "PARTIALLY_CHECKED_OUT").contains(status)) {
      throw conflict("当前订单不能处理所选房间");
    }
    LocalDate start = date(order.get("check_in"));
    LocalDate today = LocalDate.now(clock);
    var arrival = start.atTime(java.time.LocalTime.parse(order.get("check_in_time_snapshot").toString()));
    if (noShow && java.time.LocalDateTime.now(clock).isBefore(arrival)) throw conflict("尚未到预定入住时间");
    if (roomIds == null || roomIds.isEmpty() || roomIds.stream().distinct().count() != roomIds.size()) {
      throw badRequest("请选择房间，房间不能重复");
    }
    var rooms = jdbc.queryForList("""
        SELECT rr.id,rr.room_id,rr.status,rr.released_from,i.unit_price
        FROM reservation_room rr JOIN reservation_item i ON i.id=rr.reservation_item_id
        WHERE rr.reservation_id=? AND rr.status=? ORDER BY rr.room_id FOR UPDATE
        """, id, noShow ? "ASSIGNED" : "CHECKED_IN").stream().filter(room -> roomIds.stream()
            .anyMatch(roomId -> roomId.equals(((Number) room.get("id")).longValue()))).toList();
    if (rooms.size() != roomIds.size()) throw conflict("包含当前不可操作的房间");
    LocalDate end = date(order.get("check_out"));
    BigDecimal reduction = BigDecimal.ZERO;
    for (var room : rooms) {
      if (room.get("released_from") != null) throw conflict("所选房间已办理住期缩短");
      LocalDate cutoff = noShow ? start : today;
      LocalDate billedUntil = noShow || !today.isAfter(start) ? start.plusDays(1) : today;
      if (!noShow && !billedUntil.isBefore(end)) throw conflict("没有可减免的剩余房晚，请直接办理退房");
      reduction = reduction.add(((BigDecimal) room.get("unit_price"))
          .multiply(BigDecimal.valueOf(Math.max(0, ChronoUnit.DAYS.between(billedUntil, end)))));
      if (!noShow) cutoff = billedUntil;
      jdbc.update("UPDATE reservation_room SET released_from=?, status=? WHERE id=?",
          cutoff, noShow ? "NO_SHOW" : room.get("status"), room.get("id"));
      jdbc.update("DELETE FROM inventory_lock WHERE order_no=? AND room_id=? AND stay_date>=?",
          orderNo, room.get("room_id"), cutoff);
    }
    if (noShow) {
      int remaining = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_room WHERE reservation_id=? AND status IN ('ASSIGNED','CHECKED_IN')", Integer.class, id);
      int departed = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_room WHERE reservation_id=? AND status='CHECKED_OUT'", Integer.class, id);
      if (remaining == 0) {
        if (departed == 0 && FrontDeskService.balance(jdbc, id).signum() > 0) throw conflict("请先办理押金退还");
        status = departed > 0 ? "PARTIALLY_CHECKED_OUT" : "NO_SHOW";
      }
      if (remaining > 0 && departed == 0) {
        int waiting = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_room WHERE reservation_id=? AND status='ASSIGNED'", Integer.class, id);
        if (waiting == 0) status = "CHECKED_IN";
      }
    }
    jdbc.update("UPDATE reservation SET total_amount=GREATEST(0,total_amount-?),status=? WHERE id=?", reduction, status, id);
    operations.refreshPaymentStatus(order);
    record(orderNo, operatorId, order, action, status, reason + "（" + rooms.size() + "间，房费调减 " + reduction.toPlainString() + "）");
  }

  static void reserveNights(JdbcTemplate jdbc, String orderNo, Object roomId, LocalDate start, LocalDate end, boolean allowOccupied) {
    String status = jdbc.queryForObject("SELECT status FROM room WHERE id=? FOR UPDATE", String.class, roomId);
    if (!List.of("AVAILABLE", "RESERVED").contains(status) && !(allowOccupied && "OCCUPIED".equals(status))) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "所选房间当前不可用");
    }
    int blocked = jdbc.queryForObject("""
        SELECT COUNT(*) FROM inventory_override WHERE room_id=? AND status='BLOCKED' AND stay_date>=? AND stay_date<?
        """, Integer.class, roomId, start, end);
    if (blocked > 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "所选房间包含已封锁的房晚");
    try {
      for (LocalDate day = start; day.isBefore(end); day = day.plusDays(1)) {
        jdbc.update("DELETE FROM inventory_lock WHERE room_id=? AND stay_date=? AND expires_at<=NOW()", roomId, day);
        jdbc.update("INSERT INTO inventory_lock(room_id,stay_date,order_no,expires_at) VALUES(?,?,?,NULL)", roomId, day, orderNo);
      }
    } catch (DuplicateKeyException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "目标日期已被其他订单占用");
    }
  }

  private Map<String, Object> order(String number) {
    var rows = jdbc.queryForList("SELECT id,user_id,status,check_in,check_out,check_in_time_snapshot FROM reservation WHERE order_no=? FOR UPDATE", number);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在");
    return rows.getFirst();
  }

  private void record(String number, Long operatorId, Map<String, Object> order, String action, String status, String detail) {
    jdbc.update("INSERT INTO reservation_event(reservation_id,event_type,from_status,to_status,reason,operator_id) VALUES(?,?,?,?,?,?)",
        order.get("id"), action, order.get("status"), status, detail, operatorId);
    audit.record(operatorId, action, "RESERVATION", number, "SUCCESS", detail);
    Object userId = order.get("user_id");
    if (userId != null) notifications.create(((Number) userId).longValue(), action, "订单住期已更新", detail, number);
  }

  private LocalDate date(Object value) { return LocalDate.parse(value.toString()); }
  private ResponseStatusException badRequest(String reason) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason); }
  private ResponseStatusException conflict(String reason) { return new ResponseStatusException(HttpStatus.CONFLICT, reason); }
}
