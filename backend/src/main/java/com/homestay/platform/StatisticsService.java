package com.homestay.platform;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StatisticsService {
  private final JdbcTemplate jdbc;
  private final Clock clock;

  public StatisticsService(JdbcTemplate jdbc) {
    this(jdbc, Clock.systemUTC());
  }

  @Autowired
  public StatisticsService(JdbcTemplate jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  public Map<String, Object> overview(String from, String to) {
    DateRange range = range(from, to);
    LocalDate today = LocalDate.now(clock);
    Integer todayCheckIns = jdbc.queryForObject("SELECT COUNT(DISTINCT reservation_id) FROM reservation_room WHERE DATE(check_in_at)=?", Integer.class, today);
    Integer todayCheckInRooms = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_room WHERE DATE(check_in_at)=? AND status<>'CHANGED'", Integer.class, today);
    Integer todayCheckOuts = jdbc.queryForObject("SELECT COUNT(DISTINCT reservation_id) FROM reservation_room WHERE DATE(check_out_at)=? AND status='CHECKED_OUT'", Integer.class, today);
    Integer todayCheckOutRooms = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_room WHERE DATE(check_out_at)=? AND status='CHECKED_OUT'", Integer.class, today);
    Integer stayingOrders = jdbc.queryForObject("SELECT COUNT(DISTINCT reservation_id) FROM reservation_room WHERE status='CHECKED_IN'", Integer.class);
    Integer stayingRooms = jdbc.queryForObject("SELECT COUNT(*) FROM reservation_room WHERE status='CHECKED_IN'", Integer.class);
    Integer orderCount = jdbc.queryForObject("SELECT COUNT(*) FROM reservation WHERE DATE(created_at) BETWEEN ? AND ?", Integer.class, range.from, range.to);
    BigDecimal grossRevenue = jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM payment WHERE status IN ('SUCCESS','REFUNDED') AND DATE(paid_at) BETWEEN ? AND ?", BigDecimal.class, range.from, range.to);
    BigDecimal refunds = jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM payment_adjustment WHERE type IN ('REFUND','REVERSAL') AND DATE(created_at) BETWEEN ? AND ?", BigDecimal.class, range.from, range.to);
    BigDecimal discounts = jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM payment_adjustment WHERE type='DISCOUNT' AND DATE(created_at) BETWEEN ? AND ?", BigDecimal.class, range.from, range.to);
    BigDecimal revenue = money(grossRevenue).subtract(money(refunds));
    BigDecimal outstandingAmount = jdbc.queryForObject(
        "SELECT COALESCE(SUM(GREATEST(r.total_amount "
            + "+ COALESCE((SELECT SUM(fc.amount) FROM folio_charge fc WHERE fc.reservation_id=r.id AND fc.status='ACTIVE'),0) "
            + "- COALESCE((SELECT SUM(pa.amount) FROM payment_adjustment pa WHERE pa.reservation_id=r.id AND pa.type='DISCOUNT'),0) "
            + "- COALESCE((SELECT SUM(p.amount) FROM payment p WHERE p.reservation_id=r.id AND p.status IN ('SUCCESS','REFUNDED')),0) "
            + "+ COALESCE((SELECT SUM(pa.amount) FROM payment_adjustment pa WHERE pa.reservation_id=r.id AND pa.type IN ('REFUND','REVERSAL')),0), 0)),0) "
            + "FROM reservation r WHERE r.status IN ('CONFIRMED','CHECKED_IN','PARTIALLY_CHECKED_IN','PARTIALLY_CHECKED_OUT')",
        BigDecimal.class);
    Integer cancelledOrders = jdbc.queryForObject("SELECT COUNT(*) FROM reservation WHERE status='CANCELLED' AND DATE(updated_at) BETWEEN ? AND ?", Integer.class, range.from, range.to);
    Integer pendingOrders = jdbc.queryForObject("SELECT COUNT(*) FROM reservation WHERE status='PENDING_PAYMENT'", Integer.class);
    List<Map<String, Object>> nights = roomNights(range);
    BigDecimal capacity = BigDecimal.valueOf(nights.stream().mapToLong(row -> ((Number) row.get("availableNights")).longValue()).sum());
    BigDecimal bookedRoomNights = BigDecimal.valueOf(nights.stream().mapToLong(row -> ((Number) row.get("soldNights")).longValue()).sum());
    BigDecimal bookedRevenue = nights.stream().map(row -> (BigDecimal) row.get("bookedRevenue")).reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal occupancy = percentage(bookedRoomNights, capacity);
    BigDecimal adr = bookedRoomNights.signum() == 0 ? BigDecimal.ZERO : bookedRevenue.divide(bookedRoomNights, 2, RoundingMode.HALF_UP);
    BigDecimal revpar = capacity.signum() == 0 ? BigDecimal.ZERO : bookedRevenue.divide(capacity, 2, RoundingMode.HALF_UP);
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("from", range.from.toString()); data.put("to", range.to.toString());
    data.put("todayCheckInOrders", value(todayCheckIns)); data.put("todayCheckInRooms", value(todayCheckInRooms));
    data.put("todayCheckOutOrders", value(todayCheckOuts)); data.put("todayCheckOutRooms", value(todayCheckOutRooms));
    data.put("stayingOrders", value(stayingOrders)); data.put("stayingRooms", value(stayingRooms));
    data.put("orderCount", value(orderCount)); data.put("revenue", money(revenue)); data.put("grossRevenue", money(grossRevenue)); data.put("refunds", money(refunds)); data.put("discounts", money(discounts));
    data.put("bookedRevenue", money(bookedRevenue)); data.put("adr", money(adr)); data.put("revpar", money(revpar));
    data.put("outstandingAmount", money(outstandingAmount)); data.put("cancelledOrders", value(cancelledOrders));
    data.put("pendingOrders", value(pendingOrders));
    data.put("availableRooms", jdbc.queryForObject("SELECT COUNT(*) FROM room WHERE status='AVAILABLE'", Integer.class));
    data.put("dirtyRooms", jdbc.queryForObject("SELECT COUNT(*) FROM room WHERE status='DIRTY'", Integer.class));
    data.put("maintenanceRooms", jdbc.queryForObject("SELECT COUNT(*) FROM room WHERE status='MAINTENANCE'", Integer.class));
    data.put("occupancyRate", occupancy);
    data.put("soldRoomNights", bookedRoomNights);
    data.put("availableRoomNights", capacity);
    return data;
  }

  public List<Map<String, Object>> trends(String from, String to) {
    DateRange range = range(from, to);
    Map<String, Map<String, Object>> daily = new LinkedHashMap<>();
    for (LocalDate date = range.from; !date.isAfter(range.to); date = date.plusDays(1)) {
      Map<String, Object> row = new LinkedHashMap<>(); row.put("date", date.toString()); row.put("orderCount", 0); row.put("revenue", BigDecimal.ZERO); row.put("grossRevenue", BigDecimal.ZERO); row.put("refunds", BigDecimal.ZERO); row.put("discounts", BigDecimal.ZERO); row.put("occupiedRooms", 0); row.put("occupancyRate", BigDecimal.ZERO); daily.put(date.toString(), row);
    }
    List<Map<String, Object>> orders = jdbc.queryForList("SELECT DATE(created_at) day, COUNT(*) orderCount FROM reservation WHERE DATE(created_at) BETWEEN ? AND ? GROUP BY DATE(created_at) ORDER BY day", range.from, range.to);
    for (Map<String, Object> row : orders) { Map<String, Object> target = daily.get(String.valueOf(row.get("day"))); if (target != null) target.put("orderCount", row.get("orderCount")); }
    List<Map<String, Object>> payments = jdbc.queryForList("SELECT DATE(paid_at) day, COALESCE(SUM(amount),0) grossRevenue FROM payment WHERE status IN ('SUCCESS','REFUNDED') AND DATE(paid_at) BETWEEN ? AND ? GROUP BY DATE(paid_at) ORDER BY day", range.from, range.to);
    for (Map<String, Object> row : payments) { Map<String, Object> target = daily.get(String.valueOf(row.get("day"))); if (target != null) target.put("grossRevenue", money((BigDecimal) row.get("grossRevenue"))); }
    List<Map<String, Object>> adjustments = jdbc.queryForList("SELECT DATE(created_at) day, COALESCE(SUM(CASE WHEN type IN ('REFUND','REVERSAL') THEN amount ELSE 0 END),0) refunds, COALESCE(SUM(CASE WHEN type='DISCOUNT' THEN amount ELSE 0 END),0) discounts FROM payment_adjustment WHERE DATE(created_at) BETWEEN ? AND ? GROUP BY DATE(created_at) ORDER BY day", range.from, range.to);
    for (Map<String, Object> row : adjustments) {
      Map<String, Object> target = daily.get(String.valueOf(row.get("day")));
      if (target != null) {
        BigDecimal refund = money((BigDecimal) row.get("refunds"));
        BigDecimal discount = money((BigDecimal) row.get("discounts"));
        target.put("refunds", refund); target.put("discounts", discount);
      }
    }
    for (Map<String, Object> target : daily.values()) {
      BigDecimal gross = money((BigDecimal) target.get("grossRevenue"));
      BigDecimal refund = money((BigDecimal) target.get("refunds"));
      target.put("revenue", money(gross.subtract(refund)));
    }
    for (Map<String, Object> row : roomNights(range)) {
      Map<String, Object> target = daily.get(row.get("stayDate").toString());
      BigDecimal sold = BigDecimal.valueOf(((Number) row.get("soldNights")).longValue());
      BigDecimal capacity = BigDecimal.valueOf(((Number) row.get("availableNights")).longValue());
      target.put("occupiedRooms", sold);
      target.put("availableRoomNights", capacity);
      target.put("occupancyRate", percentage(sold, capacity));
    }
    return new ArrayList<>(daily.values());
  }

  private List<Map<String, Object>> roomNights(DateRange range) {
    return jdbc.queryForList("""
        WITH RECURSIVE dates(stay_date) AS (
          SELECT CAST(? AS DATE)
          UNION ALL SELECT stay_date + INTERVAL 1 DAY FROM dates WHERE stay_date < ?
        ),
        sold AS (
          SELECT d.stay_date, i.unit_price, GREATEST(0, i.quantity - (
            SELECT COUNT(*) FROM reservation_room rr WHERE rr.reservation_item_id=i.id
            AND rr.status<>'CHANGED' AND rr.released_from<=d.stay_date
          )) quantity
          FROM dates d JOIN reservation r ON d.stay_date>=r.check_in AND d.stay_date<r.check_out
          JOIN reservation_item i ON i.reservation_id=r.id
          WHERE r.status IN ('CONFIRMED','CHECKED_IN','PARTIALLY_CHECKED_IN','PARTIALLY_CHECKED_OUT','COMPLETED')
        ),
        capacity AS (
          SELECT d.stay_date,COUNT(*) room_nights FROM dates d JOIN room rm ON DATE(rm.created_at)<=d.stay_date
          WHERE (d.stay_date<? OR rm.status NOT IN ('MAINTENANCE','DISABLED'))
          AND NOT EXISTS (SELECT 1 FROM inventory_override o WHERE o.room_id=rm.id AND o.stay_date=d.stay_date AND o.status='BLOCKED')
          AND NOT EXISTS (SELECT 1 FROM room_task t WHERE t.room_id=rm.id AND t.task_type='MAINTENANCE'
            AND t.status<>'CANCELLED' AND DATE(t.opened_at)<=d.stay_date AND (t.completed_at IS NULL OR DATE(t.completed_at)>d.stay_date))
          GROUP BY d.stay_date
        )
        SELECT d.stay_date stayDate, COALESCE(SUM(s.quantity),0) soldNights,
          COALESCE(SUM(s.quantity*s.unit_price),0) bookedRevenue, COALESCE(c.room_nights,0) availableNights
        FROM dates d LEFT JOIN sold s ON s.stay_date=d.stay_date LEFT JOIN capacity c ON c.stay_date=d.stay_date
        GROUP BY d.stay_date,c.room_nights ORDER BY d.stay_date
        """, range.from, range.to, LocalDate.now(clock));
  }

  private BigDecimal percentage(BigDecimal sold, BigDecimal total) {
    return total.signum() == 0 ? BigDecimal.ZERO : sold.multiply(BigDecimal.valueOf(100)).divide(total, 2, RoundingMode.HALF_UP);
  }

  private DateRange range(String from, String to) {
    try {
      LocalDate start = from == null || from.isBlank() ? LocalDate.now(clock).minusDays(6) : LocalDate.parse(from);
      LocalDate end = to == null || to.isBlank() ? LocalDate.now(clock) : LocalDate.parse(to);
      if (end.isBefore(start) || start.plusDays(366).isBefore(end)) throw new IllegalArgumentException();
      return new DateRange(start, end);
    } catch (DateTimeParseException | IllegalArgumentException error) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "统计日期范围无效，最多支持 367 天");
    }
  }

  private int value(Integer value) { return value == null ? 0 : value; }
  private BigDecimal money(BigDecimal value) { return value == null ? BigDecimal.ZERO : value.setScale(2, RoundingMode.HALF_UP); }
  private record DateRange(LocalDate from, LocalDate to) {}
}
