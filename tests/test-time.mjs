const DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/

export const testToday = process.env.TEST_TODAY || new Date().toISOString().slice(0, 10)

if (!DATE_PATTERN.test(testToday)) {
  throw new Error(`TEST_TODAY must be an ISO date, got ${testToday}`)
}

export function dateWithOffset(offsetDays = 0) {
  const date = new Date(`${testToday}T12:00:00Z`)
  date.setUTCDate(date.getUTCDate() + offsetDays)
  return date
}

export function isoDate(offsetDays = 0) {
  return dateWithOffset(offsetDays).toISOString().slice(0, 10)
}

export function dateToIso(date) {
  return date.toISOString().slice(0, 10)
}
