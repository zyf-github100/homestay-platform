package com.homestay.platform;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfiguration {
  @Bean
  Clock homestayClock(
      @Value("${homestay.environment:development}") String environment,
      @Value("${homestay.clock.fixed-date:}") String fixedDate,
      @Value("${homestay.clock.fixed-instant:}") String fixedInstant) {
    if ("production".equalsIgnoreCase(environment)
        && (!fixedDate.isBlank() || !fixedInstant.isBlank())) {
      throw new IllegalStateException("A fixed application clock cannot be used in production");
    }
    if (!fixedInstant.isBlank()) return Clock.fixed(Instant.parse(fixedInstant), ZoneOffset.UTC);
    if (!fixedDate.isBlank()) {
      return Clock.fixed(LocalDate.parse(fixedDate).atTime(LocalTime.NOON).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    }
    return Clock.systemUTC();
  }
}
