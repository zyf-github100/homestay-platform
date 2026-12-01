import assert from 'node:assert/strict'
import { isoDate } from './test-time.mjs'

const base = process.env.API_BASE_URL || 'http://localhost:8080/api/v1'
let authorization
async function call(path, method = 'GET', data, expected = 200) {
  const response = await fetch(base + path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(authorization ? { Authorization: authorization } : {}) },
    body: data ? JSON.stringify(data) : undefined,
  })
  const result = await response.json()
  assert.equal(response.status, expected, `${method} ${path} ${JSON.stringify(result)}`)
  return result.data
}

const staff = await call('/auth/login', 'POST', {
  username: process.env.E2E_ADMIN_USERNAME, password: process.env.E2E_ADMIN_PASSWORD,
})
authorization = `Bearer ${staff.token}`
const property = await call('/admin/property')
const settings = { ...property, checkInTime: String(property.checkInTime).slice(0, 5), checkOutTime: String(property.checkOutTime).slice(0, 5) }
const suffix = Date.now().toString(36)
await call('/admin/property', 'PUT', { ...settings, checkInTime: '00:00', depositPerRoom: 50 })
try {
  const roomType = await call('/admin/room-types', 'POST', {
    name: `Lifecycle ${suffix}`, bedType: 'Twin', maxGuests: 3, area: 24, price: 120,
  })
  const roomTypeId = roomType.id
  const rooms = []
  for (const index of [1, 2]) {
    const room = await call('/admin/rooms', 'POST', { roomTypeId, roomNo: `LC-${suffix}-${index}`, status: 'AVAILABLE' })
    rooms.push(room.id)
  }
  const initial = await call('/admin/reservations', 'POST', {
    checkIn: isoDate(0), checkOut: isoDate(1), guests: 2, contactName: 'Lifecycle', contactPhone: '13500000000',
    items: [{ roomTypeId, quantity: 2 }],
  })
  const url = `/admin/reservations/${initial.orderNo}`
  const checkout = isoDate(2)
  const collect = (amount) => call('/admin/payments/collect', 'POST', { orderNo: initial.orderNo, amount, method: 'CASH' })
  const deposit = (type) => call(`${url}/deposits`, 'POST', { type, amount: 100, method: 'CASH' })
  await collect(240)
  await call(`${url}/assign-room`, 'POST', { roomIds: rooms })
  await call('/admin/inventory/overrides', 'POST', { roomId: rooms[0], stayDate: isoDate(1), reason: 'temporary' })
  await call(`${url}/stay-dates`, 'PATCH', { checkIn: isoDate(0), checkOut: checkout }, 409)
  assert.equal((await call(url)).checkOut, isoDate(1), 'conflicting changes must roll back')
  await call(`/admin/inventory/overrides?roomId=${rooms[0]}&stayDate=${isoDate(1)}`, 'DELETE')
  await call(`${url}/stay-dates`, 'PATCH', { checkIn: isoDate(0), checkOut: checkout })
  assert.equal((await call(url)).roomBill, 480)
  await collect(240)

  const detail = await call(url)
  const [first, second] = detail.rooms.map((room) => room.reservationRoomId)
  await call(`${url}/check-in`, 'POST', { reservationRoomIds: [first] }, 409)
  await call(`${url}/guests`, 'PUT', { name: 'Test guest', idType: 'ID_CARD', idNo: '110101199001011234', primary: true })
  const guest = (await call(url)).guests[0]
  assert.match(guest.idNoMasked, /\*/)
  assert.equal(guest.idNo, undefined)
  await call(`${url}/check-in`, 'POST', { reservationRoomIds: [first] }, 409)
  await deposit('COLLECT')
  await call(`${url}/check-in`, 'POST', { reservationRoomIds: [first] })
  await call(`${url}/stay-dates`, 'PATCH', { checkIn: isoDate(0), checkOut: isoDate(3) })
  assert.equal((await call(url)).roomBill, 720)
  await call(`${url}/room-releases`, 'POST', { roomIds: [first], action: 'EARLY_DEPARTURE', reason: 'Early checkout' })
  await call(`${url}/room-releases`, 'POST', { roomIds: [second], action: 'NO_SHOW', reason: 'No arrival' })
  const revised = await call(url)
  assert.equal(revised.roomBill, 240)
  assert.equal(revised.netCollected, 480)
  const from = isoDate(0)
  const to = isoDate(38)
  const report = `?from=${from}&to=${to}`
  const before = await call(`/admin/statistics/overview${report}`)
  const trends = await call(`/admin/statistics/trends${report}`)
  assert.equal(before.soldRoomNights, trends.reduce((total, row) => total + row.occupiedRooms, 0))
  assert.equal(before.availableRoomNights, trends.reduce((total, row) => total + row.availableRoomNights, 0))
  await call(`${url}/check-out`, 'POST', { reservationRoomIds: [first] }, 409)
  await deposit('REFUND')
  await call('/admin/payments/adjust', 'POST', { orderNo: initial.orderNo, type: 'REFUND', amount: 240, reason: 'Unused nights' })
  await call(`${url}/check-out`, 'POST', { reservationRoomIds: [first] })
  assert.equal((await call(url)).status, 'COMPLETED')
  assert.equal((await call(`/admin/statistics/overview${report}`)).soldRoomNights, before.soldRoomNights)
  console.log('Stay lifecycle smoke passed')
} finally {
  await call('/admin/property', 'PUT', settings)
}
