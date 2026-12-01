package com.homestay.platform;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/reservations/{orderNo}")
public class FrontDeskController {
  private final SessionService session;
  private final FrontDeskService frontDesk;
  private final StayDateService dates;

  public FrontDeskController(SessionService session, FrontDeskService frontDesk, StayDateService dates) {
    this.session = session;
    this.frontDesk = frontDesk;
    this.dates = dates;
  }

  public record DepositInput(@NotNull @Pattern(regexp = "COLLECT|REFUND") String type,
      @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal amount,
      @NotNull @Pattern(regexp = "CASH|CARD|OTHER") String method) {}
  public record DateInput(@NotNull LocalDate checkIn, @NotNull LocalDate checkOut) {}
  public record ReleaseInput(@NotNull List<@NotNull Long> roomIds,
      @NotNull @Pattern(regexp = "EARLY_DEPARTURE|NO_SHOW") String action,
      @NotBlank @jakarta.validation.constraints.Size(max = 180) String reason) {}

  @PatchMapping("/stay-dates")
  public Map<String, Object> changeDates(@PathVariable String orderNo, @Valid @RequestBody DateInput input,
      @RequestHeader(value = "Authorization", required = false) String authorization) {
    dates.changeDates(orderNo, session.requirePermission(authorization, "reservation:manage").id(), input.checkIn(), input.checkOut());
    return Map.of("code", "0", "message", "住期已修改");
  }

  @PostMapping("/room-releases")
  public Map<String, Object> release(@PathVariable String orderNo, @Valid @RequestBody ReleaseInput input,
      @RequestHeader(value = "Authorization", required = false) String authorization) {
    dates.releaseRooms(orderNo, session.requirePermission(authorization, "reservation:manage").id(),
        input.roomIds(), input.action(), input.reason().trim());
    return Map.of("code", "0", "message", "房晚已释放");
  }

  @PutMapping("/guests")
  public Map<String, Object> saveGuest(@PathVariable String orderNo, @Valid @RequestBody FrontDeskService.GuestInput input,
      @RequestHeader(value = "Authorization", required = false) String authorization) {
    frontDesk.saveGuest(orderNo, session.requirePermission(authorization, "reservation:check-in").id(), input);
    return Map.of("code", "0", "message", "入住人已保存");
  }

  @DeleteMapping("/guests/{id}")
  public Map<String, Object> removeGuest(@PathVariable String orderNo, @PathVariable Long id,
      @RequestHeader(value = "Authorization", required = false) String authorization) {
    frontDesk.removeGuest(orderNo, session.requirePermission(authorization, "reservation:check-in").id(), id);
    return Map.of("code", "0", "message", "入住人已移除");
  }

  @PostMapping("/deposits")
  public Map<String, Object> deposit(@PathVariable String orderNo, @Valid @RequestBody DepositInput input,
      @RequestHeader(value = "Authorization", required = false) String authorization) {
    frontDesk.recordDeposit(orderNo, session.requirePermission(authorization, "payment:collect").id(),
        input.type(), input.amount(), input.method());
    return Map.of("code", "0", "message", "押金已登记");
  }
}
