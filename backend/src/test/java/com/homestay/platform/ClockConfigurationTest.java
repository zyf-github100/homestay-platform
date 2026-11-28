package com.homestay.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ClockConfigurationTest {
  @Test
  void fixedDateControlsBusinessDate() {
    Clock clock = new ClockConfiguration().homestayClock("ci", "2030-01-15", "");

    assertEquals(LocalDate.of(2030, 1, 15), LocalDate.now(clock));
  }

  @Test
  void productionRejectsFixedClock() {
    assertThrows(IllegalStateException.class,
        () -> new ClockConfiguration().homestayClock("production", "2030-01-15", ""));
  }
}
