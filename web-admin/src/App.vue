<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'

const api = import.meta.env.VITE_API_BASE_URL || '/api/v1'
const token = ref(localStorage.getItem('homestay_admin_token') || '')
// Only staff roles may use this console; everyone else is sent back to the user site.
const STAFF_ROLES = ['FRONT_DESK', 'OPERATOR', 'OPERATION_ADMIN', 'ADMIN', 'SYSTEM_ADMIN']
const username = ref('')
const password = ref('')
const error = ref('')
const active = ref('概览')
const loading = ref(false)
const testToday = import.meta.env.VITE_TEST_TODAY || new Date().toISOString().slice(0, 10)
const addDays = (date, days) => { const value = new Date(`${date}T00:00:00Z`); value.setUTCDate(value.getUTCDate() + days); return value.toISOString().slice(0, 10) }
const roomTypes = ref([])
const rooms = ref([])
const reservations = ref([])
const reservationFilters = ref({ status: '', orderNo: '', contactPhone: '', roomNo: '', checkInFrom: '', checkInTo: '' })
const reservationPage = ref(1)
const reservationPageSize = 20
const reservationTotal = ref(0)
const guests = ref([])
const stats = ref({})
const trends = ref([])
const statsFrom = ref(addDays(testToday, -6))
const statsTo = ref(testToday)
const reviews = ref([])
const auditLogs = ref([])
const roles = ref([])
const permissions = ref([])
const rbacUsers = ref([])
const guestDialog = ref(null)
const reviewDialog = ref(null)
const selectedGuest = ref(null)
const selectedReview = ref(null)
const reviewReplyForm = ref({ reply: '' })
const reviewStatusFilter = ref('ALL')
const auditFilters = ref({ action: '', resourceType: '', result: '', from: '', to: '' })
const propertySettings = ref(null)
const propertyForm = ref({ name: '', description: '', address: '', phone: '', checkInTime: '14:00', checkOutTime: '12:00', checkInRule: '', checkOutRule: '', status: 'OPEN' })
const calendarFrom = ref(testToday)
const calendarData = ref(null)
const roomTasks = ref([])
const taskStatusFilter = ref('OPEN')
const taskTypeFilter = ref('')
const inventoryBlockForm = ref({ roomId: '', stayDate: testToday, reason: '' })
const roomTypeDialog = ref(null)
const roomDialog = ref(null)
const orderDialog = ref(null)
const propertyDialog = ref(null)
const mediaDialog = ref(null)
const manualOrderDialog = ref(null)
const editingRoomType = ref(null)
const editingRoom = ref(null)
const selectedOrder = ref(null)
const selectedMediaRoomType = ref(null)
const selectedRoomIds = ref([])
const selectedStayRoomIds = ref([])
const stayActionBusy = ref(false)
const stayActionError = ref('')
const guestForm = ref(null)
const dateForm = ref({ checkIn: '', checkOut: '' })
const depositForm = ref({ type: 'COLLECT', amount: '', method: 'CASH' })
const activeStayStatuses = ['CONFIRMED', 'PARTIALLY_CHECKED_IN', 'CHECKED_IN', 'PARTIALLY_CHECKED_OUT']
const stayActive = computed(() => activeStayStatuses.includes(selectedOrder.value?.status))
const arrivalRooms = computed(() => (selectedOrder.value?.rooms || []).filter((room) => room.status === 'ASSIGNED'))
const occupiedRooms = computed(() => (selectedOrder.value?.rooms || []).filter((room) => room.status === 'CHECKED_IN'))
const selectedArrivals = computed(() => arrivalRooms.value.filter((room) => selectedStayRoomIds.value.includes(room.reservationRoomId)))
const selectedOccupants = computed(() => occupiedRooms.value.filter((room) => selectedStayRoomIds.value.includes(room.reservationRoomId)))
const replacementRooms = computed(() => rooms.value.filter((room) =>
  room.status === 'AVAILABLE' && room.roomTypeId === selectedOccupants.value[0]?.roomTypeId))
const actionError = ref('')
const roomTypeForm = ref({ name: '', description: '', bedType: '', area: 0, maxGuests: 2, price: 0, coverImage: '' })
const roomForm = ref({ roomTypeId: '', roomNo: '', floorNo: '', status: 'AVAILABLE', remark: '' })
const mediaForm = ref({ imageUrl: '', altText: '', facilityName: '' })
const manualOrderForm = ref({ checkIn: testToday, checkOut: addDays(testToday, 1), guests: 1, contactName: '', contactPhone: '', roomTypeId: '', quantity: 1 })
const changeForm = ref({ newRoomId: '', reason: '', feeDifference: 0 })
const collectForm = ref({ amount: '', method: 'CASH', remark: '' })
const chargeForm = ref({ type: 'MINIBAR', amount: '', description: '' })
const settlementForm = ref({ type: 'REFUND', amount: '', reason: '', paymentNo: '' })
const pages = ['概览', '民宿设置', '房型管理', '实体房间', '房态日历', '房务任务', '订单管理', '评价审核', '审计日志', 'RBAC 管理', '房客资料']

function headers(extra = {}) { return { Authorization: `Bearer ${token.value}`, ...extra } }
async function request(path, options = {}) {
  const response = await fetch(`${api}${path}`, { ...options, headers: { ...(options.body ? { 'Content-Type': 'application/json' } : {}), ...headers(options.headers || {}) } })
  const payload = await response.json().catch(() => ({}))
  if (!response.ok) throw new Error(payload.message || payload.detail || payload.error || '请求失败')
  return payload
}
function openDialog(dialog) { nextTick(() => { if (dialog.value && !dialog.value.open) dialog.value.showModal() }) }
function closeDialog(dialog) { const target = dialog?.value || dialog; if (target?.open) target.close() }
function logout() { localStorage.removeItem('homestay_admin_token'); token.value = ''; error.value = '' }
function fail(message) { error.value = message; actionError.value = message }

async function login() {
  error.value = ''
  try {
    const payload = await request('/auth/login', { method: 'POST', headers: {}, body: JSON.stringify({ username: username.value, password: password.value }) })
    if (!STAFF_ROLES.includes(payload.data.user.role)) {
      error.value = '该账号不是管理端账号，请到用户端登录'
      return
    }
    token.value = payload.data.token
    localStorage.setItem('homestay_admin_token', token.value)
    await selectPage('概览')
  } catch (e) { error.value = e.message }
}

async function selectPage(page) {
  active.value = page; actionError.value = ''
  if (!token.value) return
  loading.value = true
  try {
    if (page === '概览') await loadOverview()
    if (page === '民宿设置') await loadProperty()
    if (page === '房型管理') await loadRoomTypes()
    if (page === '实体房间') { await loadRoomTypes(); await loadRooms() }
    if (page === '房态日历') { await loadRooms(); await loadCalendar() }
    if (page === '房务任务') await loadTasks()
    if (page === '订单管理') await loadReservations()
    if (page === '评价审核') await loadReviews()
    if (page === '审计日志') await loadAuditLogs()
    if (page === 'RBAC 管理') await loadRbac()
    if (page === '房客资料') await loadGuests()
  } catch (e) { fail(e.message) } finally { loading.value = false }
}

async function loadOverview() {
  const query = `?from=${statsFrom.value}&to=${statsTo.value}`
  const [overview, trend] = await Promise.all([request(`/admin/statistics/overview${query}`), request(`/admin/statistics/trends${query}`)])
  stats.value = overview.data || {}; trends.value = trend.data || []
}
async function loadRoomTypes() { roomTypes.value = (await request('/admin/room-types')).data || [] }
async function loadRooms() { rooms.value = (await request('/admin/rooms')).data || [] }
async function loadReservations() {
  const params = new URLSearchParams({ page: String(reservationPage.value), size: String(reservationPageSize) })
  Object.entries(reservationFilters.value).forEach(([key, value]) => { if (value) params.set(key, value) })
  const payload = await request(`/admin/reservations?${params.toString()}`)
  reservations.value = payload.data || []; reservationTotal.value = Number(payload.total || 0)
}
function resetReservationFilters() { reservationFilters.value = { status: '', orderNo: '', contactPhone: '', roomNo: '', checkInFrom: '', checkInTo: '' }; reservationPage.value = 1; loadReservations() }
function changeReservationPage(delta) { const totalPages = Math.max(1, Math.ceil(reservationTotal.value / reservationPageSize)); reservationPage.value = Math.min(totalPages, Math.max(1, reservationPage.value + delta)); loadReservations() }
async function loadGuests() { guests.value = (await request('/admin/guests')).data || [] }
async function loadReviews() { reviews.value = (await request('/admin/reviews')).data || [] }
async function loadAuditLogs() { auditLogs.value = (await request('/admin/audit-logs?limit=200')).data || [] }
async function loadRbac() { const [a, b, c] = await Promise.all([request('/admin/rbac/roles'), request('/admin/rbac/permissions'), request('/admin/rbac/users')]); roles.value = a.data || []; permissions.value = b.data || []; rbacUsers.value = c.data || [] }
async function loadProperty() {
  propertySettings.value = (await request('/admin/property')).data
  propertyForm.value = { ...propertyForm.value, ...propertySettings.value, checkInTime: String(propertySettings.value.checkInTime || '14:00').slice(0, 5), checkOutTime: String(propertySettings.value.checkOutTime || '12:00').slice(0, 5) }
}
async function saveProperty() {
  try { await request('/admin/property', { method: 'PUT', body: JSON.stringify(propertyForm.value) }); await loadProperty(); actionError.value = '' } catch (e) { actionError.value = e.message }
}
async function loadCalendar() { calendarData.value = (await request(`/admin/inventory/calendar?from=${calendarFrom.value}`)).data || null }
async function loadTasks() { roomTasks.value = (await request(`/admin/room-tasks?status=${encodeURIComponent(taskStatusFilter.value)}${taskTypeFilter.value ? `&type=${encodeURIComponent(taskTypeFilter.value)}` : ''}`)).data || [] }
async function blockInventory() {
  try { await request('/admin/inventory/overrides', { method: 'POST', body: JSON.stringify({ roomId: Number(inventoryBlockForm.value.roomId), stayDate: inventoryBlockForm.value.stayDate, reason: inventoryBlockForm.value.reason }) }); inventoryBlockForm.value.reason = ''; await loadCalendar(); actionError.value = '房晚封锁已保存' } catch (e) { actionError.value = e.message }
}
async function unblockInventory(room, stayDate) {
  if (!window.confirm(`解除 ${stayDate} ${room.roomNo} 的房晚封锁？`)) return
  actionError.value = ''
  try {
    const params = new URLSearchParams({ roomId: room.roomId, stayDate })
    await request(`/admin/inventory/overrides?${params}`, { method: 'DELETE' })
    await loadCalendar()
  } catch (e) { actionError.value = e.message }
}
async function updateTask(task, status) {
  try { await request(`/admin/room-tasks/${task.id}`, { method: 'PATCH', body: JSON.stringify({ status, reason: status === 'DONE' ? '任务已完成' : '' }) }); await loadTasks(); if (active.value === '实体房间') await loadRooms() } catch (e) { actionError.value = e.message }
}


async function moderateReview(review, status) { try { await request(`/admin/reviews/${review.id}/status?status=${status}`, { method: 'PATCH' }); await loadReviews() } catch (e) { actionError.value = e.message } }
function openReviewReply(review) { selectedReview.value = review; reviewReplyForm.value = { reply: review.reply || '' }; openDialog(reviewDialog) }
async function submitReviewReply() { try { await request(`/admin/reviews/${selectedReview.value.id}/reply`, { method: 'POST', body: JSON.stringify({ reply: reviewReplyForm.value.reply }) }); closeDialog(reviewDialog); await loadReviews() } catch (e) { actionError.value = e.message } }
async function viewSensitive(guest) { try { selectedGuest.value = (await request(`/admin/guests/${guest.id}/sensitive`)).data; openDialog(guestDialog) } catch (e) { actionError.value = e.message } }
async function assignRole(user) { try { await request(`/admin/rbac/users/${user.id}/role`, { method: 'PUT', body: JSON.stringify({ roleCode: user.roleCode }) }); await loadRbac() } catch (e) { actionError.value = e.message } }
const filteredReviews = computed(() => reviewStatusFilter.value === 'ALL' ? reviews.value : reviews.value.filter((review) => review.status === reviewStatusFilter.value))
const auditActionOptions = computed(() => [...new Set(auditLogs.value.map((row) => row.action).filter(Boolean))])
const auditResourceOptions = computed(() => [...new Set(auditLogs.value.map((row) => row.resourceType).filter(Boolean))])
const filteredAuditLogs = computed(() => auditLogs.value.filter((row) => { const created = String(row.createdAt || '').slice(0, 10); return (!auditFilters.value.action || row.action === auditFilters.value.action) && (!auditFilters.value.resourceType || row.resourceType === auditFilters.value.resourceType) && (!auditFilters.value.result || row.result === auditFilters.value.result) && (!auditFilters.value.from || created >= auditFilters.value.from) && (!auditFilters.value.to || created <= auditFilters.value.to) }))

function newRoomType() { editingRoomType.value = null; roomTypeForm.value = { name: '', description: '', bedType: '', area: 0, maxGuests: 2, price: 0, coverImage: '' }; openDialog(roomTypeDialog) }
function editRoomType(room) { editingRoomType.value = room; roomTypeForm.value = { name: room.name, description: room.description || '', bedType: room.bedType || '', area: room.area || 0, maxGuests: room.maxGuests || 2, price: room.price || 0, coverImage: room.coverImage || '' }; openDialog(roomTypeDialog) }
async function saveRoomType() {
  try { await request(editingRoomType.value ? `/admin/room-types/${editingRoomType.value.id}` : '/admin/room-types', { method: editingRoomType.value ? 'PUT' : 'POST', body: JSON.stringify(roomTypeForm.value) }); closeDialog(roomTypeDialog); await loadRoomTypes() } catch (e) { actionError.value = e.message }
}
async function openMedia(roomType) {
  try { selectedMediaRoomType.value = roomType; const data = (await request(`/admin/room-types/${roomType.id}/media`)).data; selectedMediaRoomType.value = { ...roomType, ...data }; mediaForm.value = { imageUrl: '', altText: '', facilityName: '' }; actionError.value = ''; openDialog(mediaDialog) } catch (e) { actionError.value = e.message }
}
async function addMedia(kind) {
  try {
    const roomTypeId = selectedMediaRoomType.value.id
    const path = kind === 'image' ? `/admin/room-types/${roomTypeId}/images` : `/admin/room-types/${roomTypeId}/facilities`
    const body = kind === 'image' ? { imageUrl: mediaForm.value.imageUrl, altText: mediaForm.value.altText, sortOrder: 0 } : { name: mediaForm.value.facilityName, sortOrder: 0 }
    const data = (await request(path, { method: 'POST', body: JSON.stringify(body) })).data
    selectedMediaRoomType.value = { ...selectedMediaRoomType.value, ...data }; mediaForm.value = { ...mediaForm.value, imageUrl: '', altText: '', facilityName: '' }; await loadRoomTypes()
  } catch (e) { actionError.value = e.message }
}
async function deleteMedia(kind, id) {
  try { const roomTypeId = selectedMediaRoomType.value.id; const suffix = kind === 'image' ? 'images' : 'facilities'; const data = (await request(`/admin/room-types/${roomTypeId}/${suffix}/${id}`, { method: 'DELETE' })).data; selectedMediaRoomType.value = { ...selectedMediaRoomType.value, ...data }; await loadRoomTypes() } catch (e) { actionError.value = e.message }
}
async function toggleRoomType(room) {
  try { await request(`/admin/room-types/${room.id}/status?status=${room.status === 'PUBLISHED' ? 'DRAFT' : 'PUBLISHED'}`, { method: 'PATCH' }); await loadRoomTypes() } catch (e) { actionError.value = e.message }
}
function newRoom() { editingRoom.value = null; roomForm.value = { roomTypeId: roomTypes.value[0]?.id || '', roomNo: '', floorNo: '', status: 'AVAILABLE', remark: '' }; openDialog(roomDialog) }
function editRoom(room) { editingRoom.value = room; roomForm.value = { roomTypeId: room.roomTypeId || '', roomNo: room.roomNo, floorNo: room.floorNo || '', status: room.status, remark: room.remark || '' }; openDialog(roomDialog) }
async function saveRoom() {
  try { await request(editingRoom.value ? `/admin/rooms/${editingRoom.value.id}` : '/admin/rooms', { method: editingRoom.value ? 'PUT' : 'POST', body: JSON.stringify(roomForm.value) }); closeDialog(roomDialog); await loadRooms() } catch (e) { actionError.value = e.message }
}
async function setRoomStatus(room, status) {
  try { await request(`/admin/rooms/${room.id}/operations`, { method: 'POST', body: JSON.stringify({ status, reason: `管理端标记为${roomStatusLabel(status)}` }) }); await loadRooms(); if (active.value === '房态日历') await loadCalendar() } catch (e) { actionError.value = e.message }
}
async function createManualOrder() {
  try {
    const payload = { checkIn: manualOrderForm.value.checkIn, checkOut: manualOrderForm.value.checkOut, guests: Number(manualOrderForm.value.guests), contactName: manualOrderForm.value.contactName, contactPhone: manualOrderForm.value.contactPhone, items: [{ roomTypeId: Number(manualOrderForm.value.roomTypeId), quantity: Number(manualOrderForm.value.quantity) }] }
    const created = await request('/admin/reservations', { method: 'POST', body: JSON.stringify(payload) }); closeDialog(manualOrderDialog); manualOrderForm.value = { ...manualOrderForm.value, contactName: '', contactPhone: '' }; await loadReservations(); const summary = created.data?.orderNo ? `人工订单 ${created.data.orderNo} 已创建` : '人工订单已创建'; actionError.value = summary
  } catch (e) { actionError.value = e.message }
}
async function openManualOrder() {
  try { await loadRoomTypes(); manualOrderForm.value.roomTypeId = manualOrderForm.value.roomTypeId || roomTypes.value[0]?.id || ''; openDialog(manualOrderDialog) } catch (e) { actionError.value = e.message }
}
async function openOrder(order) {
  stayActionError.value = ''
  try {
    const detail = await request(`/admin/reservations/${order.orderNo}`)
    if (activeStayStatuses.includes(detail.data.status)) {
      await loadRooms()
    }
    selectedOrder.value = detail.data
    dateForm.value = { checkIn: detail.data.checkIn, checkOut: detail.data.checkOut }
    guestForm.value = null
    depositForm.value = { type: 'COLLECT', amount: '', method: 'CASH' }
    selectedRoomIds.value = []; selectedStayRoomIds.value = []
    changeForm.value = { newRoomId: '', reason: '', feeDifference: 0 }
    collectForm.value = { amount: '', method: 'CASH', remark: '' }
    chargeForm.value = { type: 'MINIBAR', amount: '', description: '' }
    settlementForm.value = { type: 'REFUND', amount: '', reason: '', paymentNo: '' }
    actionError.value = ''
    openDialog(orderDialog)
  } catch (e) { actionError.value = e.message }
}
async function assignRooms() {
  try { await request(`/admin/reservations/${selectedOrder.value.orderNo}/assign-room`, { method: 'POST', body: JSON.stringify({ roomIds: selectedRoomIds.value.map(Number) }) }); await refreshOrder() } catch (e) { actionError.value = e.message }
}
async function runStayAction(action, selectedRooms, body) {
  if (stayActionBusy.value || !selectedRooms.length) return
  stayActionError.value = ''
  stayActionBusy.value = true
  try {
    const roomIds = selectedRooms.map((room) => room.reservationRoomId)
    await request(`/admin/reservations/${selectedOrder.value.orderNo}/${action}`, {
      method: 'POST',
      body: JSON.stringify(body || { reservationRoomIds: roomIds }),
    })
    selectedStayRoomIds.value = selectedStayRoomIds.value.filter((id) => !roomIds.includes(id))
    await Promise.all([refreshOrder(), loadRooms()])
    if (action === 'change-room') changeForm.value = { newRoomId: '', reason: '', feeDifference: 0 }
  } catch (e) {
    stayActionError.value = e.message
  } finally {
    stayActionBusy.value = false
  }
}
async function updateStay(path, method, body) {
  if (stayActionBusy.value) return false
  stayActionError.value = ''
  stayActionBusy.value = true
  try {
    await request(`/admin/reservations/${selectedOrder.value.orderNo}/${path}`, {
      method, ...(body ? { body: JSON.stringify(body) } : {}),
    })
    await refreshOrder()
    return true
  } catch (e) {
    stayActionError.value = e.message
    return false
  } finally {
    stayActionBusy.value = false
  }
}
function editStayGuest(guest) {
  guestForm.value = { id: guest?.id, name: guest?.name || '', idType: guest?.idType || 'ID_CARD',
    idNo: '', phone: guest?.phone || '', primary: guest ? Boolean(guest.isPrimary) : !selectedOrder.value.guests.length }
}
async function saveStayGuest() {
  const { idNo, ...guest } = guestForm.value
  if (await updateStay('guests', 'PUT', { ...guest, idNo: idNo.trim() || undefined })) guestForm.value = null
}
async function removeStayGuest(guest) {
  if (window.confirm(`移除入住人 ${guest.name}？`)) {
    if (await updateStay(`guests/${guest.id}`, 'DELETE') && guestForm.value?.id === guest.id) guestForm.value = null
  }
}
async function saveDeposit() {
  if (await updateStay('deposits', 'POST', depositForm.value)) depositForm.value.amount = ''
}
async function saveStayDates() {
  if (!window.confirm('确认变更住期并重新计算房费？')) return
  if (await updateStay('stay-dates', 'PATCH', dateForm.value)) {
    dateForm.value = { checkIn: selectedOrder.value.checkIn, checkOut: selectedOrder.value.checkOut }
  }
}
async function releaseStayRooms(action, selected) {
  if (!selected.length) return
  const reason = window.prompt(action === 'NO_SHOW' ? '登记未到店原因' : '登记提前离店原因')
  if (!reason?.trim()) return
  const roomIds = selected.map((room) => room.reservationRoomId)
  if (await updateStay('room-releases', 'POST', { action, roomIds, reason: reason.trim() })) {
    selectedStayRoomIds.value = selectedStayRoomIds.value.filter((id) => !roomIds.includes(id))
  }
}
function checkOut() {
  if (!selectedOccupants.value.length || !window.confirm(`确认为选中的 ${selectedOccupants.value.length} 间房办理退房？`)) return
  return runStayAction('check-out', selectedOccupants.value)
}
async function settleCompletedRooms() {
  if (window.confirm('确认结清并完成订单？')) await updateStay('check-out', 'POST')
}
function changeRoom() {
  const { newRoomId, reason, feeDifference } = changeForm.value
  if (selectedOccupants.value.length !== 1 || !reason.trim() ||
      !replacementRooms.value.some((room) => room.id === Number(newRoomId))) return
  return runStayAction('change-room', selectedOccupants.value, {
    reservationRoomId: selectedOccupants.value[0].reservationRoomId,
    newRoomId: Number(newRoomId),
    reason: reason.trim(),
    feeDifference: Number(feeDifference || 0),
  })
}
async function collectPayment() {
  try { await request('/admin/payments/collect', { method: 'POST', body: JSON.stringify({ orderNo: selectedOrder.value.orderNo, amount: Number(collectForm.value.amount), method: collectForm.value.method, remark: collectForm.value.remark }) }); await refreshOrder() } catch (e) { actionError.value = e.message }
}
async function cancelOrder() {
  try { const reason = window.prompt('请输入取消原因', '前台取消订单'); if (!reason) return; await request(`/admin/reservations/${selectedOrder.value.orderNo}/cancel`, { method: 'POST', body: JSON.stringify({ reason }) }); await refreshOrder() } catch (e) { actionError.value = e.message }
}
async function markNoShow() {
  try { const reason = window.prompt('请输入未入住原因', '超过入住时间未到店'); if (!reason) return; await request(`/admin/reservations/${selectedOrder.value.orderNo}/no-show`, { method: 'POST', body: JSON.stringify({ reason }) }); await refreshOrder() } catch (e) { actionError.value = e.message }
}
async function updatePreArrival() {
  try { const name = window.prompt('联系人姓名', selectedOrder.value.contactName); if (!name) return; const phone = window.prompt('联系电话', selectedOrder.value.contactPhone); if (!phone) return; const specialRequest = window.prompt('入住备注（可留空）', selectedOrder.value.specialRequest || '') || ''; await request(`/admin/reservations/${selectedOrder.value.orderNo}/pre-arrival`, { method: 'PATCH', body: JSON.stringify({ contactName: name, contactPhone: phone, specialRequest }) }); await refreshOrder() } catch (e) { actionError.value = e.message }
}
async function addCharge() {
  try { await request(`/admin/reservations/${selectedOrder.value.orderNo}/charges`, { method: 'POST', body: JSON.stringify({ type: chargeForm.value.type, amount: Number(chargeForm.value.amount), description: chargeForm.value.description }) }); chargeForm.value = { type: 'MINIBAR', amount: '', description: '' }; await refreshOrder() } catch (e) { actionError.value = e.message }
}
async function voidCharge(charge) {
  try { const reason = window.prompt('请输入费用冲正原因', '登记错误'); if (!reason) return; await request(`/admin/reservations/${selectedOrder.value.orderNo}/charges/${charge.id}/void`, { method: 'POST', body: JSON.stringify({ reason }) }); await refreshOrder() } catch (e) { actionError.value = e.message }
}
async function adjustSettlement() {
  try { await request('/admin/payments/adjust', { method: 'POST', body: JSON.stringify({ orderNo: selectedOrder.value.orderNo, type: settlementForm.value.type, amount: Number(settlementForm.value.amount), reason: settlementForm.value.reason, paymentNo: settlementForm.value.paymentNo || undefined }) }); settlementForm.value = { type: 'REFUND', amount: '', reason: '', paymentNo: '' }; await refreshOrder() } catch (e) { actionError.value = e.message }
}
async function refreshOrder() {
  selectedOrder.value = (await request(`/admin/reservations/${selectedOrder.value.orderNo}`)).data
  await loadReservations()
}
async function refreshPage() { await selectPage(active.value) }
function formatDate(value) { return value ? new Date(value).toLocaleString('zh-CN', { dateStyle: 'short', timeStyle: 'short' }) : '—' }
function statusLabel(status) { return { PENDING_PAYMENT: '待支付', CONFIRMED: '已确认', ASSIGNED: '待入住', CHECKED_IN: '入住中', CHECKED_OUT: '已退房', CHANGED: '已换房', PARTIALLY_CHECKED_IN: '部分入住', PARTIALLY_CHECKED_OUT: '部分退房', COMPLETED: '已完成', CANCELLED: '已取消', NO_SHOW: '未入住', PUBLISHED: '已发布', HIDDEN: '已隐藏' }[status] || status }
function roomStatusLabel(status) { return { AVAILABLE: '可售', RESERVED: '预订', OCCUPIED: '入住', MAINTENANCE: '维修', DISABLED: '停用', DIRTY: '待清洁' }[status] || status }
function money(value) { return `¥${Number(value || 0).toLocaleString()}` }
onMounted(() => { if (token.value) selectPage('概览') })
</script>

<template>
  <div v-if="!token" class="login-page"><div class="login-card"><div class="logo">栖</div><p class="kicker">QIYE OPERATIONS</p><h1>欢迎回来</h1><p class="sub">管理房源、订单与每一段入住时光。</p><form @submit.prevent="login"><label>账号<input v-model="username" autocomplete="username" required></label><label>密码<input v-model="password" type="password" autocomplete="current-password" required></label><button type="submit">进入管理台 <span>→</span></button><p v-if="error" class="error" role="alert">{{ error }}</p></form></div></div>
  <div v-else class="admin-shell"><aside class="sidebar"><div class="brand"><span>栖</span><div><strong>栖野</strong><small>OPERATIONS</small></div></div><div class="sidebar-caption">把每一次入住，<br /><em>照顾得刚刚好。</em></div><nav><button v-for="item in pages" :key="item" type="button" :class="{ active: active === item }" @click="selectPage(item)">{{ item }}</button></nav><div class="sidebar-status"><i></i><div><strong>系统在线</strong><small>运营数据实时同步</small></div></div><button class="logout" type="button" @click="logout">退出登录 ↗</button></aside><main class="content"><header><div><p class="kicker">QIYE OPERATIONS / LIVE</p><h1>{{ active }}</h1><p class="header-subtitle">把房源、订单与入住体验放在一个清晰的工作台里。</p></div><div class="header-tools"><span class="live-status"><i></i> 在线</span><span class="avatar">{{ username.slice(0, 1).toUpperCase() }}</span></div></header><p v-if="actionError" class="error banner" role="alert">{{ actionError }}</p>
    <section v-if="active === '概览'"><div v-if="loading" class="panel empty">正在加载…</div><template v-else><div class="panel-actions stats-filter"><label>起始日期<input v-model="statsFrom" type="date"></label><label>结束日期<input v-model="statsTo" type="date"></label><button class="secondary" type="button" @click="loadOverview">刷新统计</button></div><div class="stats"><article><span>今日入住</span><strong>{{ stats.todayCheckInOrders || 0 }}</strong><small>{{ stats.todayCheckInRooms || 0 }} 间房</small></article><article><span>今日离店</span><strong>{{ stats.todayCheckOutOrders || 0 }}</strong><small>{{ stats.todayCheckOutRooms || 0 }} 间房</small></article><article><span>当前在住</span><strong>{{ stats.stayingOrders || 0 }}</strong><small>{{ stats.stayingRooms || 0 }} 间房</small></article><article><span>统计收入</span><strong>{{ money(stats.revenue) }}</strong><small>退款 {{ money(stats.refunds) }}</small></article><article><span>订单量</span><strong>{{ stats.orderCount || 0 }}</strong><small>{{ stats.from }} 至 {{ stats.to }}</small></article><article><span>待处理订单</span><strong>{{ stats.pendingOrders || 0 }}</strong><small>待支付订单</small></article><article><span>入住率</span><strong>{{ stats.occupancyRate || 0 }}%</strong><small>{{ stats.from }} 至 {{ stats.to }}</small></article><article><span>平均房价 ADR</span><strong>{{ money(stats.adr) }}</strong><small>已售房晚口径</small></article><article><span>RevPAR</span><strong>{{ money(stats.revpar) }}</strong><small>可售房晚口径</small></article><article><span>待收金额</span><strong>{{ money(stats.outstandingAmount) }}</strong><small>已确认及入住订单</small></article></div><div class="grid-two"><article class="panel"><p class="eyebrow">REVENUE OVERVIEW</p><h2>收入趋势</h2><div class="bars"><i v-for="row in trends" :key="row.date" :style="{ height: `${Math.min(100, Number(row.revenue || 0) / Math.max(1, Number(stats.revenue || 1)) * 100)}%` }"></i></div><div class="days"><span v-for="row in trends" :key="`${row.date}-label`">{{ row.date.slice(5) }}</span></div></article><article class="panel"><p class="eyebrow">ORDERS & OCCUPANCY</p><h2>订单量与入住率</h2><div class="trend-list"><div v-for="row in trends" :key="`${row.date}-trend`"><span>{{ row.date.slice(5) }}</span><strong>{{ row.orderCount }} 单 · {{ row.occupancyRate || 0 }}%</strong></div></div></article><article class="panel"><p class="eyebrow">ROOM STATUS</p><h2>房态概览</h2><div class="room-status"><div>🟢 可售 <strong>{{ stats.availableRooms || 0 }}</strong></div><div>🟠 在住 <strong>{{ stats.stayingRooms || 0 }}</strong></div><div>⚪ 待清洁 <strong>{{ stats.dirtyRooms || 0 }}</strong></div><div>🔴 维修 <strong>{{ stats.maintenanceRooms || 0 }}</strong></div></div></article></div>
  <dialog ref="reviewDialog" class="admin-dialog" aria-labelledby="review-dialog-title"><form class="dialog-card" @submit.prevent="submitReviewReply"><button class="dialog-close" type="button" aria-label="关闭" @click="closeDialog(reviewDialog)">×</button><p class="eyebrow">REVIEW REPLY</p><h2 id="review-dialog-title">回复评价</h2><p v-if="selectedReview" class="dialog-sub">{{ selectedReview.displayName || '匿名房客' }}：{{ selectedReview.content || '（无文字内容）' }}</p><label for="review-reply">回复内容<textarea id="review-reply" v-model="reviewReplyForm.reply" rows="5" required aria-describedby="review-reply-hint"></textarea><small id="review-reply-hint">回复会记录到审计日志并展示给房客。</small></label><button class="primary" type="submit">提交回复 <span>→</span></button></form></dialog>
  <dialog ref="guestDialog" class="admin-dialog" aria-labelledby="guest-dialog-title"><div class="dialog-card" v-if="selectedGuest"><button class="dialog-close" type="button" aria-label="关闭" @click="closeDialog(guestDialog)">×</button><p class="eyebrow">SENSITIVE GUEST DATA</p><h2 id="guest-dialog-title">敏感资料</h2><dl class="sensitive-grid"><div><dt>姓名</dt><dd>{{ selectedGuest.name }}</dd></div><div><dt>证件类型</dt><dd>{{ selectedGuest.idType }}</dd></div><div><dt>证件号码</dt><dd>{{ selectedGuest.idNo }}</dd></div><div><dt>联系电话</dt><dd>{{ selectedGuest.phone || '—' }}</dd></div></dl><p class="dialog-sub">本次查看已写入审计日志。</p></div></dialog>
</template></section>
    <section v-else-if="active === '民宿设置'" class="panel list-panel"><div class="panel-head"><div><p class="eyebrow">PROPERTY SETTINGS</p><h2>民宿资料设置</h2></div><span class="status-chip" :class="propertyForm.status === 'OPEN' ? 'ok' : 'muted'">{{ propertyForm.status === 'OPEN' ? '营业中' : '已停业' }}</span></div><form class="property-form" @submit.prevent="saveProperty"><div class="form-grid"><label>民宿名称<input v-model="propertyForm.name" required></label><label>联系电话<input v-model="propertyForm.phone"></label></div><label>地址<input v-model="propertyForm.address" required></label><label>简介<textarea v-model="propertyForm.description" rows="3"></textarea></label><div class="form-grid"><label>入住时间<input v-model="propertyForm.checkInTime" type="time"></label><label>每间房押金（元）<input v-model.number="propertyForm.depositPerRoom" type="number" min="0" step="0.01"></label><label>退房时间<input v-model="propertyForm.checkOutTime" type="time"></label></div><div class="form-grid"><label>入住规则<textarea v-model="propertyForm.checkInRule" rows="3" placeholder="例如：14:00 后办理入住"></textarea></label><label>退房规则<textarea v-model="propertyForm.checkOutRule" rows="3" placeholder="例如：12:00 前退房"></textarea></label></div><label>营业状态<select v-model="propertyForm.status"><option value="OPEN">营业中</option><option value="CLOSED">暂停营业</option></select></label><button class="primary compact-button" type="submit">保存民宿资料 <span>→</span></button></form></section>
    <section v-else-if="active === '房型管理'" class="panel list-panel"><div class="panel-head"><div><p class="eyebrow">ROOM TYPES</p><h2>房型管理</h2></div><button class="primary compact-button" type="button" @click="newRoomType">+ 新增房型</button></div><div v-if="loading" class="empty">正在加载…</div><div v-else-if="roomTypes.length" class="data-table"><div class="data-row data-head"><span>房型</span><span>价格</span><span>状态</span><span>操作</span></div><div v-for="room in roomTypes" :key="room.id" class="data-row"><div><strong>{{ room.name }}</strong><small>{{ room.description || room.bedType }} · {{ room.images?.length || 0 }} 张图片 · {{ room.facilities?.length || 0 }} 项设施</small></div><span>{{ money(room.price) }} / 晚</span><em :class="room.status === 'PUBLISHED' ? 'ok' : 'muted'">{{ room.status === 'PUBLISHED' ? '已上架' : '已下架' }}</em><div class="row-actions"><button type="button" @click="editRoomType(room)">编辑</button><button type="button" @click="openMedia(room)">图片/设施</button><button type="button" @click="toggleRoomType(room)">{{ room.status === 'PUBLISHED' ? '下架' : '上架' }}</button></div></div></div><div v-else class="empty"><strong>还没有房型</strong><small>点击右上角新增第一个房型。</small></div></section>
    <section v-else-if="active === '实体房间'" class="panel list-panel"><div class="panel-head"><div><p class="eyebrow">ROOMS</p><h2>实体房间</h2></div><button class="primary compact-button" type="button" @click="newRoom">+ 新增房间</button></div><div v-if="loading" class="empty">正在加载…</div><div v-else class="data-table"><div class="data-row data-head"><span>房号</span><span>房型</span><span>状态</span><span>操作</span></div><div v-for="room in rooms" :key="room.id" class="data-row"><div><strong>{{ room.roomNo }}</strong><small>{{ room.floorNo || '—' }}</small></div><span>{{ room.roomTypeName }}</span><em :class="room.status === 'AVAILABLE' ? 'ok' : 'muted'">{{ roomStatusLabel(room.status) }}</em><div class="row-actions"><button type="button" @click="editRoom(room)">编辑</button><button v-if="['AVAILABLE','DIRTY'].includes(room.status)" type="button" @click="setRoomStatus(room, 'MAINTENANCE')">报修</button><button v-if="room.status === 'AVAILABLE'" type="button" @click="setRoomStatus(room, 'DISABLED')">停用</button><button v-if="room.status === 'DIRTY'" type="button" @click="setRoomStatus(room, 'AVAILABLE')">已清洁</button><button v-if="room.status === 'MAINTENANCE' || room.status === 'DISABLED'" type="button" @click="setRoomStatus(room, 'AVAILABLE')">恢复可售</button></div></div></div></section>
    <section v-else-if="active === '房态日历'" class="panel list-panel"><div class="panel-head"><div><p class="eyebrow">INVENTORY CALENDAR</p><h2>房晚库存和房态日历</h2></div><div class="calendar-toolbar"><label>开始日期<input v-model="calendarFrom" type="date"></label><button class="secondary" type="button" @click="loadCalendar">查询</button></div></div><div class="inline-form-card inventory-override-form"><h3>人工封房</h3><div class="form-grid"><label>房间<select v-model="inventoryBlockForm.roomId"><option value="" disabled>选择房间</option><option v-for="room in rooms" :key="room.id" :value="room.id">{{ room.roomNo }} · {{ room.roomTypeName }}</option></select></label><label>日期<input v-model="inventoryBlockForm.stayDate" type="date"></label><label>原因<input v-model="inventoryBlockForm.reason" placeholder="例如：房东自留、设备检修"></label><button class="secondary" type="button" :disabled="!inventoryBlockForm.roomId || !inventoryBlockForm.reason" @click="blockInventory">封锁房晚</button></div></div><div v-if="loading" class="empty">正在加载…</div><div v-else-if="calendarData" class="calendar-grid"><article v-for="day in calendarData.days" :key="day.date" class="calendar-day"><header><strong>{{ day.date }}</strong><small>可售 {{ day.summary.available }} · 预订 {{ day.summary.reserved }} · 封锁 {{ day.summary.blocked || 0 }}</small></header><div class="calendar-summary"><span class="available">可售 {{ day.summary.available }}</span><span class="reserved">预订 {{ day.summary.reserved }}</span><span class="occupied">入住 {{ day.summary.occupied }}</span><span class="maintenance">维修 {{ day.summary.maintenance }}</span><span class="disabled">停用 {{ day.summary.disabled }}</span><span class="dirty">待清洁 {{ day.summary.dirty }}</span><span class="blocked">人工封锁 {{ day.summary.blocked || 0 }}</span></div><div class="calendar-rooms"><template v-for="room in day.rooms" :key="room.roomId">
      <button v-if="room.category === 'BLOCKED'" class="room-pill blocked" type="button" :title="room.blockReason" @click="unblockInventory(room, day.date)">{{ room.roomNo }} · 解封</button>
      <span v-else :class="['room-pill', room.category.toLowerCase()]" :title="room.roomTypeName">{{ room.roomNo }}</span>
    </template></div></article></div><div v-else class="empty"><strong>暂无日历数据</strong><small>选择日期后查询房态。</small></div></section>
    <section v-else-if="active === '房务任务'" class="panel list-panel"><div class="panel-head"><div><p class="eyebrow">HOUSEKEEPING & MAINTENANCE</p><h2>保洁维修任务</h2></div><div class="toolbar"><select v-model="taskStatusFilter" @change="loadTasks"><option value="OPEN">待处理</option><option value="IN_PROGRESS">处理中</option><option value="DONE">已完成</option><option value="">全部</option></select><select v-model="taskTypeFilter" @change="loadTasks"><option value="">全部类型</option><option value="HOUSEKEEPING">保洁</option><option value="MAINTENANCE">维修</option></select><button class="secondary" type="button" @click="loadTasks">刷新</button></div></div><div v-if="loading" class="empty">正在加载…</div><div v-else-if="roomTasks.length" class="data-table"><div class="data-row data-head"><span>房间</span><span>类型</span><span>原因</span><span>状态</span><span>操作</span></div><div v-for="task in roomTasks" :key="task.id" class="data-row"><div><strong>{{ task.roomNo }}</strong><small>{{ task.roomTypeName }} · {{ formatDate(task.openedAt) }}</small></div><span>{{ task.taskType === 'HOUSEKEEPING' ? '退房保洁' : '维修' }}</span><span>{{ task.reason || '—' }}</span><em>{{ task.status }}</em><div class="row-actions"><button v-if="task.status === 'OPEN'" type="button" @click="updateTask(task, 'IN_PROGRESS')">开始处理</button><button v-if="['OPEN','IN_PROGRESS'].includes(task.status)" type="button" @click="updateTask(task, 'DONE')">完成</button></div></div></div><div v-else class="empty"><strong>没有待处理任务</strong><small>退房或报修后，任务会自动出现在这里。</small></div></section>
    <section v-else-if="active === '订单管理'" class="panel list-panel">
      <div class="panel-head"><div><p class="eyebrow">RESERVATIONS</p><h2>订单管理</h2></div><div class="panel-actions"><button class="secondary" type="button" @click="loadReservations">刷新</button><button class="primary compact-button" type="button" @click="openManualOrder">+ 人工创建订单</button></div></div>
      <div class="filter-grid order-filters">
        <label>状态<select v-model="reservationFilters.status" @change="reservationPage = 1; loadReservations()"><option value="">全部状态</option><option value="PENDING_PAYMENT">待支付</option><option value="CONFIRMED">已确认</option><option value="CHECKED_IN">入住中</option><option value="COMPLETED">已完成</option><option value="CANCELLED">已取消</option><option value="NO_SHOW">未入住</option></select></label>
        <label>订单号<input v-model="reservationFilters.orderNo" placeholder="支持模糊搜索" @keyup.enter="reservationPage = 1; loadReservations()"></label>
        <label>联系电话<input v-model="reservationFilters.contactPhone" placeholder="手机号" @keyup.enter="reservationPage = 1; loadReservations()"></label>
        <label>房号<input v-model="reservationFilters.roomNo" placeholder="已分配房间" @keyup.enter="reservationPage = 1; loadReservations()"></label>
        <label>入住起始<input v-model="reservationFilters.checkInFrom" type="date" @change="reservationPage = 1; loadReservations()"></label>
        <label>入住截止<input v-model="reservationFilters.checkInTo" type="date" @change="reservationPage = 1; loadReservations()"></label>
        <button class="secondary filter-reset" type="button" @click="resetReservationFilters">清空筛选</button>
      </div>
      <div v-if="loading" class="empty">正在加载…</div>
      <div v-else-if="reservations.length" class="data-table"><div class="data-row data-head"><span>订单</span><span>入住日期</span><span>金额</span><span>状态</span></div><button v-for="order in reservations" :key="order.orderNo" class="data-row clickable" type="button" @click="openOrder(order)"><div><strong>{{ order.orderNo }}</strong><small>{{ order.contactName }} · {{ order.contactPhone }}<template v-if="order.source === 'MANUAL'"> · 人工</template></small></div><span>{{ order.checkIn }} → {{ order.checkOut }}</span><span>{{ money(order.total) }}</span><em>{{ statusLabel(order.status) }}</em></button></div>
      <div v-else class="empty"><strong>还没有匹配的订单</strong><small>调整筛选条件后重试。</small></div>
      <div v-if="!loading && reservationTotal" class="pagination"><button class="secondary" type="button" :disabled="reservationPage <= 1" @click="changeReservationPage(-1)">上一页</button><span>第 {{ reservationPage }} / {{ Math.max(1, Math.ceil(reservationTotal / reservationPageSize)) }} 页 · 共 {{ reservationTotal }} 单</span><button class="secondary" type="button" :disabled="reservationPage >= Math.ceil(reservationTotal / reservationPageSize)" @click="changeReservationPage(1)">下一页</button></div>
    </section>
    <section v-else-if="active === '评价审核'" class="panel list-panel"><div class="panel-head"><div><p class="eyebrow">REVIEWS</p><h2>评价审核与回复</h2></div><div class="toolbar"><label for="review-status">状态<select id="review-status" v-model="reviewStatusFilter"><option value="ALL">全部</option><option value="PUBLISHED">已发布</option><option value="HIDDEN">已隐藏</option></select></label><button class="secondary" type="button" @click="refreshPage">刷新</button></div></div><div v-if="loading" class="empty"><progress aria-label="正在加载评价"></progress><span>正在加载…</span></div><div v-else-if="filteredReviews.length" class="table-scroll" tabindex="0" role="region" aria-labelledby="reviews-caption"><table><caption id="reviews-caption">评价审核列表</caption><thead><tr><th scope="col">房客</th><th scope="col">评分与内容</th><th scope="col">状态</th><th scope="col">回复</th><th scope="col">操作</th></tr></thead><tbody><tr v-for="review in filteredReviews" :key="review.id"><td><strong>{{ review.displayName || '匿名房客' }}</strong><small>{{ formatDate(review.createdAt) }}</small></td><td><span class="stars" :aria-label="`${review.score} 分`">{{ '★'.repeat(review.score) }}{{ '☆'.repeat(5 - review.score) }}</span><p>{{ review.content || '（无文字内容）' }}</p></td><td><em :class="review.status === 'PUBLISHED' ? 'ok' : 'muted'">{{ statusLabel(review.status) }}</em></td><td>{{ review.reply || '尚未回复' }}</td><td class="row-actions"><button type="button" @click="moderateReview(review, review.status === 'HIDDEN' ? 'PUBLISHED' : 'HIDDEN')">{{ review.status === 'HIDDEN' ? '显示' : '隐藏' }}</button><button type="button" @click="openReviewReply(review)">回复</button></td></tr></tbody></table></div><div v-else class="empty"><strong>没有匹配的评价</strong><small>评价提交后会出现在这里。</small></div></section>
    <section v-else-if="active === '审计日志'" class="panel list-panel"><div class="panel-head"><div><p class="eyebrow">AUDIT LOGS</p><h2>审计日志</h2></div><button class="secondary" type="button" @click="refreshPage">刷新</button></div><div class="filter-grid"><label for="audit-action">动作<select id="audit-action" v-model="auditFilters.action"><option value="">全部动作</option><option v-for="value in auditActionOptions" :key="value" :value="value">{{ value }}</option></select></label><label for="audit-resource">资源<select id="audit-resource" v-model="auditFilters.resourceType"><option value="">全部资源</option><option v-for="value in auditResourceOptions" :key="value" :value="value">{{ value }}</option></select></label><label for="audit-result">结果<select id="audit-result" v-model="auditFilters.result"><option value="">全部结果</option><option value="SUCCESS">成功</option><option value="FAILURE">失败</option></select></label><label for="audit-from">起始日期<input id="audit-from" v-model="auditFilters.from" type="date"></label><label for="audit-to">结束日期<input id="audit-to" v-model="auditFilters.to" type="date"></label></div><div v-if="loading" class="empty"><progress aria-label="正在加载审计日志"></progress><span>正在加载…</span></div><div v-else-if="filteredAuditLogs.length" class="table-scroll" tabindex="0" role="region" aria-labelledby="audit-caption"><table><caption id="audit-caption">系统审计日志</caption><thead><tr><th scope="col">时间</th><th scope="col">动作</th><th scope="col">资源</th><th scope="col">结果</th><th scope="col">详情</th><th scope="col">操作人</th></tr></thead><tbody><tr v-for="log in filteredAuditLogs" :key="log.id"><td>{{ formatDate(log.createdAt) }}</td><td><code>{{ log.action }}</code></td><td>{{ log.resourceType }} / {{ log.resourceId || '—' }}</td><td><em :class="log.result === 'SUCCESS' ? 'ok' : 'muted'">{{ log.result === 'SUCCESS' ? '成功' : log.result }}</em></td><td>{{ log.detail || '—' }}</td><td>{{ log.operatorId || '系统' }}</td></tr></tbody></table></div><div v-else class="empty"><strong>没有匹配的日志</strong><small>调整筛选条件后重试。</small></div></section>
    <section v-else-if="active === 'RBAC 管理'" class="panel list-panel"><div class="panel-head"><div><p class="eyebrow">ACCESS CONTROL</p><h2>角色、权限与用户分配</h2></div><button class="secondary" type="button" @click="refreshPage">刷新</button></div><div v-if="loading" class="empty"><progress aria-label="正在加载 RBAC 数据"></progress><span>正在加载…</span></div><template v-else><div class="rbac-grid"><article><h3>角色</h3><ul class="token-list"><li v-for="role in roles" :key="role.id"><strong>{{ role.name }}</strong><code>{{ role.code }}</code></li></ul></article><article><h3>权限</h3><ul class="token-list permission-list"><li v-for="permission in permissions" :key="permission.id"><span>{{ permission.name }}</span><code>{{ permission.code }}</code></li></ul></article></div><div class="table-scroll" tabindex="0" role="region" aria-labelledby="users-caption"><table><caption id="users-caption">用户角色分配</caption><thead><tr><th scope="col">用户</th><th scope="col">状态</th><th scope="col">当前角色</th><th scope="col">最后登录</th><th scope="col">保存</th></tr></thead><tbody><tr v-for="user in rbacUsers" :key="user.id"><td><strong>{{ user.displayName || user.username }}</strong><small>{{ user.username }} · #{{ user.id }}</small></td><td>{{ user.status }}</td><td><select v-model="user.roleCode" :aria-label="`为 ${user.username} 选择角色`"><option v-for="role in roles" :key="role.code" :value="role.code">{{ role.name }}</option></select></td><td>{{ formatDate(user.lastLoginAt) }}</td><td><button class="secondary" type="button" @click="assignRole(user)">保存角色</button></td></tr></tbody></table></div></template></section>
    <section v-else class="panel list-panel"><div class="panel-head"><div><p class="eyebrow">GUESTS</p><h2>房客资料</h2></div><button class="secondary" type="button" @click="loadGuests">刷新</button></div><div v-if="loading" class="empty">正在加载…</div><div v-else class="data-table"><div class="data-row data-head"><span>姓名</span><span>账号</span><span>证件</span><span>联系电话</span></div><div v-for="guest in guests" :key="guest.id" class="data-row"><div><strong>{{ guest.name }}</strong><small>{{ guest.gender || '—' }}</small></div><span>{{ guest.username }}</span><span>{{ guest.idNoMasked }}</span><span>{{ guest.phone || '—' }}</span></div></div></section>
  </main></div>

  <dialog ref="mediaDialog" class="admin-dialog order-dialog" aria-labelledby="media-title"><div class="dialog-card" v-if="selectedMediaRoomType"><button class="dialog-close" type="button" aria-label="关闭" @click="closeDialog(mediaDialog)">×</button><p class="eyebrow">ROOM TYPE MEDIA</p><h2 id="media-title">{{ selectedMediaRoomType.name }} 的图片和设施</h2><div class="media-section"><h3>图片</h3><div class="media-list"><div v-for="image in selectedMediaRoomType.images" :key="image.id" class="media-item"><img :src="image.imageUrl" :alt="image.altText || selectedMediaRoomType.name"><span>{{ image.altText || image.imageUrl }}</span><button type="button" @click="deleteMedia('image', image.id)">删除</button></div><p v-if="!selectedMediaRoomType.images?.length" class="muted-text">暂无图片</p></div><div class="media-add"><input v-model="mediaForm.imageUrl" placeholder="图片 URL"><input v-model="mediaForm.altText" placeholder="图片说明"><button class="secondary" type="button" :disabled="!mediaForm.imageUrl" @click="addMedia('image')">添加图片</button></div></div><div class="media-section"><h3>设施</h3><div class="facility-list"><span v-for="facility in selectedMediaRoomType.facilities" :key="facility.id">{{ facility.name }} <button type="button" @click="deleteMedia('facility', facility.id)" aria-label="删除设施">×</button></span><p v-if="!selectedMediaRoomType.facilities?.length" class="muted-text">暂无设施</p></div><div class="media-add"><input v-model="mediaForm.facilityName" placeholder="例如：高速 Wi-Fi"><button class="secondary" type="button" :disabled="!mediaForm.facilityName" @click="addMedia('facility')">添加设施</button></div></div></div></dialog>
  <dialog ref="manualOrderDialog" class="admin-dialog" aria-labelledby="manual-order-title"><form class="dialog-card" @submit.prevent="createManualOrder"><button class="dialog-close" type="button" aria-label="关闭" @click="closeDialog(manualOrderDialog)">×</button><p class="eyebrow">WALK-IN RESERVATION</p><h2 id="manual-order-title">人工创建订单</h2><div class="form-grid"><label>入住日期<input v-model="manualOrderForm.checkIn" type="date" required></label><label>退房日期<input v-model="manualOrderForm.checkOut" type="date" required></label><label>入住人数<input v-model.number="manualOrderForm.guests" type="number" min="1" required></label></div><div class="form-grid"><label>联系人<input v-model="manualOrderForm.contactName" required></label><label>联系电话<input v-model="manualOrderForm.contactPhone" required></label></div><div class="form-grid"><label>房型<select v-model="manualOrderForm.roomTypeId" required><option v-for="type in roomTypes" :key="type.id" :value="type.id">{{ type.name }} · {{ money(type.price) }}/晚</option></select></label><label>房间数量<input v-model.number="manualOrderForm.quantity" type="number" min="1" required></label></div><button class="primary" type="submit">创建人工订单 <span>→</span></button></form></dialog>
  <dialog ref="roomTypeDialog" class="admin-dialog" aria-labelledby="room-type-title"><form class="dialog-card" @submit.prevent="saveRoomType"><button class="dialog-close" type="button" aria-label="关闭" @click="closeDialog(roomTypeDialog)">×</button><p class="eyebrow">ROOM TYPE</p><h2 id="room-type-title">{{ editingRoomType ? '编辑房型' : '新增房型' }}</h2><label>名称<input v-model="roomTypeForm.name" required></label><label>描述<input v-model="roomTypeForm.description"></label><label>床型<input v-model="roomTypeForm.bedType" required></label><div class="form-grid"><label>面积<input v-model.number="roomTypeForm.area" type="number" min="0"></label><label>最多入住<input v-model.number="roomTypeForm.maxGuests" type="number" min="1" required></label><label>价格<input v-model.number="roomTypeForm.price" type="number" min="0" required></label></div><label>封面地址<input v-model="roomTypeForm.coverImage" placeholder="/assets/room-warm.svg"></label><button class="primary" type="submit">保存房型 <span>→</span></button></form></dialog>
  <dialog ref="roomDialog" class="admin-dialog" aria-labelledby="room-title"><form class="dialog-card" @submit.prevent="saveRoom"><button class="dialog-close" type="button" aria-label="关闭" @click="closeDialog(roomDialog)">×</button><p class="eyebrow">ROOM</p><h2 id="room-title">{{ editingRoom ? '编辑房间状态' : '新增实体房间' }}</h2><label>房型<select v-model="roomForm.roomTypeId" required><option v-for="type in roomTypes" :key="type.id" :value="type.id">{{ type.name }}</option></select></label><label>房号<input v-model="roomForm.roomNo" required :disabled="Boolean(editingRoom)"></label><label>楼层<input v-model="roomForm.floorNo"></label><label>状态<select v-model="roomForm.status"><option>AVAILABLE</option><option>DIRTY</option><option>MAINTENANCE</option><option>DISABLED</option></select></label><label>备注<input v-model="roomForm.remark"></label><button class="primary" type="submit">保存房间 <span>→</span></button></form></dialog>
  <dialog ref="orderDialog" class="admin-dialog order-dialog" aria-labelledby="order-title"><div class="dialog-card" v-if="selectedOrder"><button class="dialog-close" type="button" aria-label="关闭" @click="closeDialog(orderDialog)">×</button><p class="eyebrow">RESERVATION DETAIL</p><h2 id="order-title">{{ selectedOrder.orderNo }}</h2><p class="dialog-sub">{{ selectedOrder.contactName }} · {{ selectedOrder.contactPhone }} · {{ selectedOrder.checkIn }} → {{ selectedOrder.checkOut }}</p><div class="detail-grid"><span>状态<strong>{{ statusLabel(selectedOrder.status) }}</strong></span><span>应收<strong>{{ money(selectedOrder.total) }}</strong></span><span>支付<strong>{{ selectedOrder.paymentStatus }}</strong></span><span>房间数<strong>{{ selectedOrder.roomCount }}</strong></span></div><button v-if="['PENDING_PAYMENT','CONFIRMED'].includes(selectedOrder.status)" class="danger" type="button" @click="cancelOrder">取消订单</button><button v-if="selectedOrder.status === 'CONFIRMED'" class="secondary" type="button" @click="markNoShow">标记未入住</button><button v-if="['PENDING_PAYMENT','CONFIRMED'].includes(selectedOrder.status)" class="secondary" type="button" @click="updatePreArrival">修改入住信息</button>
    <h3>已分配房间</h3>
    <ul class="assigned-list"><li v-for="room in selectedOrder.rooms" :key="room.reservationRoomId"><label v-if="stayActive && ['ASSIGNED', 'CHECKED_IN'].includes(room.status)" class="stay-room-option">
        <input v-model="selectedStayRoomIds" type="checkbox" :value="room.reservationRoomId" :disabled="stayActionBusy">
        {{ room.roomNo }} · {{ statusLabel(room.status) }}
      </label><span v-else>{{ room.roomNo }} · {{ statusLabel(room.status) }}</span></li><li v-if="!selectedOrder.rooms?.length">尚未分房</li></ul><h3>入住人</h3>
    <ul class="assigned-list">
      <li v-for="guest in selectedOrder.guests" :key="guest.id">
        {{ guest.name }} · {{ guest.idNoMasked }}<template v-if="guest.isPrimary"> · 主要入住人</template>
        <template v-if="stayActive || selectedOrder.status === 'PENDING_PAYMENT'">
          <button type="button" @click="editStayGuest(guest)">编辑</button>
          <button type="button" :disabled="stayActionBusy" @click="removeStayGuest(guest)">移除</button>
        </template>
      </li>
      <li v-if="!selectedOrder.guests?.length">尚未登记入住人</li>
    </ul>
    <div v-if="stayActive || selectedOrder.status === 'PENDING_PAYMENT'">
      <button v-if="!guestForm" class="secondary" type="button" @click="editStayGuest()">登记入住人</button>
      <form v-else class="action-block" @submit.prevent="saveStayGuest">
        <div class="form-grid">
          <label>姓名<input v-model.trim="guestForm.name" required maxlength="80"></label>
          <label>证件类型<select v-model="guestForm.idType"><option value="ID_CARD">身份证</option><option value="PASSPORT">护照</option><option value="OTHER">其他</option></select></label>
          <label>证件号码<input v-model.trim="guestForm.idNo" autocomplete="off" maxlength="64" :required="!guestForm.id" :placeholder="guestForm.id ? '留空保留原证件' : ''"></label>
          <label>电话<input v-model.trim="guestForm.phone" type="tel" maxlength="32"></label>
          <label class="stay-room-option"><input v-model="guestForm.primary" type="checkbox">主要入住人</label>
        </div>
        <div class="panel-actions"><button class="primary" :disabled="stayActionBusy">保存入住人</button><button class="secondary" type="button" @click="guestForm = null">取消编辑</button></div>
      </form>
    </div>
    <form v-if="stayActive" class="action-block" @submit.prevent="saveStayDates">
      <h3>{{ selectedOrder.status === 'CONFIRMED' ? '订单改期' : '续住' }}</h3>
      <div class="form-grid">
        <label>入住日期<input v-model="dateForm.checkIn" type="date" :disabled="selectedOrder.status !== 'CONFIRMED'" required></label>
        <label>离店日期<input v-model="dateForm.checkOut" type="date" required></label>
      </div>
      <button class="secondary" :disabled="stayActionBusy || (dateForm.checkIn === selectedOrder.checkIn && dateForm.checkOut === selectedOrder.checkOut)">更新住期</button>
    </form>
    <section v-if="selectedOrder.depositRequired > 0 || selectedOrder.deposits?.length" class="action-block">
      <h3>押金</h3>
      <p>应收 {{ money(selectedOrder.depositRequired) }} · 未退 {{ money(selectedOrder.depositBalance) }}</p>
      <ul v-if="selectedOrder.deposits?.length" class="assigned-list">
        <li v-for="entry in selectedOrder.deposits" :key="entry.id">
          {{ entry.type === 'COLLECT' ? '收取' : '退还' }} {{ money(entry.amount) }} · {{ formatDate(entry.createdAt) }}
        </li>
      </ul>
      <form v-if="stayActive || selectedOrder.depositBalance > 0" class="form-grid" @submit.prevent="saveDeposit">
        <label>押金操作<select v-model="depositForm.type"><option value="COLLECT" :disabled="!stayActive">收取</option><option value="REFUND">退还</option></select></label>
        <label>押金金额<input v-model.number="depositForm.amount" type="number" min="0.01" step="0.01" required></label>
        <label>押金方式<select v-model="depositForm.method"><option>CASH</option><option>CARD</option><option>OTHER</option></select></label>
        <button class="secondary" :disabled="stayActionBusy">登记押金</button>
      </form>
    </section>
    <h3>附加费用</h3>
    <ul class="assigned-list"><li v-for="charge in selectedOrder.charges" :key="charge.id">{{ charge.type }} · {{ money(charge.amount) }} · {{ charge.description || "—" }} · {{ charge.status === 'VOID' ? '已冲正' : '有效' }} <button v-if="charge.status !== 'VOID'" type="button" @click="voidCharge(charge)">冲正</button></li><li v-if="!selectedOrder.charges?.length">暂无附加费用</li></ul><div v-if="selectedOrder.status === 'CONFIRMED' && !selectedOrder.rooms?.length" class="action-block"><label>选择房间<small>按订单房间数选择</small><select v-model="selectedRoomIds" multiple><option v-for="room in rooms.filter((item) => ['AVAILABLE','RESERVED'].includes(item.status))" :key="room.id" :value="room.id">{{ room.roomNo }} · {{ room.roomTypeName }}</option></select></label><button class="primary" type="button" @click="assignRooms">确认分房</button></div>
    <p v-if="stayActionError" class="error" role="alert">{{ stayActionError }}</p>
    <div v-if="stayActive && arrivalRooms.length" class="action-block">
      <button class="primary" type="button" :disabled="stayActionBusy || !selectedArrivals.length" @click="runStayAction('check-in', selectedArrivals)">办理入住</button>
      <button class="secondary" type="button" :disabled="stayActionBusy || !selectedArrivals.length" @click="releaseStayRooms('NO_SHOW', selectedArrivals)">登记所选房间未到店</button>
    </div>
    <div v-if="stayActive && occupiedRooms.length" class="action-block">
      <template v-if="selectedOccupants.length === 1 && !selectedOccupants[0].releasedFrom">
        <label>换房到
          <select v-model="changeForm.newRoomId">
            <option value="">选择新房间</option>
            <option v-for="room in replacementRooms" :key="room.id" :value="room.id">{{ room.roomNo }} · {{ room.roomTypeName }}</option>
          </select>
        </label>
        <label>换房原因<input v-model="changeForm.reason" placeholder="例如：客人申请换房"></label>
        <label>费用差额<input v-model="changeForm.feeDifference" type="number" step="0.01"></label>
        <button class="secondary" type="button" :disabled="stayActionBusy || !replacementRooms.some((room) => room.id === changeForm.newRoomId) || !changeForm.reason.trim()" @click="changeRoom">提交换房</button>
      </template>
      <button class="secondary" type="button" :disabled="stayActionBusy || !selectedOccupants.length || selectedOccupants.some(room => room.releasedFrom)" @click="releaseStayRooms('EARLY_DEPARTURE', selectedOccupants)">重算提前离店房费</button>
      <button class="primary" type="button" :disabled="stayActionBusy || !selectedOccupants.length" @click="checkOut">办理退房</button>
    </div>
    <p v-if="selectedOrder.roomBill != null">
      应结 {{ money(selectedOrder.roomBill) }} · 实收 {{ money(selectedOrder.netCollected) }}
      <strong v-if="selectedOrder.roomBill > selectedOrder.netCollected"> · 待收 {{ money(selectedOrder.roomBill - selectedOrder.netCollected) }}</strong>
      <strong v-if="selectedOrder.roomBill < selectedOrder.netCollected"> · 待退 {{ money(selectedOrder.netCollected - selectedOrder.roomBill) }}</strong>
    </p>
    <button v-if="selectedOrder.status === 'PARTIALLY_CHECKED_OUT' && !occupiedRooms.length && !arrivalRooms.length"
      class="primary" type="button" :disabled="stayActionBusy" @click="settleCompletedRooms">完成结算</button>
    <div v-if="['PENDING_PAYMENT','CONFIRMED','CHECKED_IN','PARTIALLY_CHECKED_IN','PARTIALLY_CHECKED_OUT'].includes(selectedOrder.status)" class="action-block"><label>收款金额<input v-model="collectForm.amount" type="number" min="0.01" step="0.01"></label><label>方式<select v-model="collectForm.method"><option>CASH</option><option>CARD</option><option>OTHER</option></select></label><button class="secondary" type="button" @click="collectPayment">登记收款</button></div><div class="action-block"><label>附加费用类型<input v-model="chargeForm.type" placeholder="例如：MINIBAR"></label><label>费用金额<input v-model="chargeForm.amount" type="number" min="0.01" step="0.01"></label><label>费用说明<input v-model="chargeForm.description" placeholder="例如：房内饮料"></label><button class="secondary" type="button" @click="addCharge">登记附加费用</button></div><div v-if="selectedOrder.status !== 'CANCELLED' && selectedOrder.status !== 'NO_SHOW'" class="action-block"><h3>结算调整</h3><div class="form-grid"><label>类型<select v-model="settlementForm.type"><option value="REFUND">退款</option><option value="REVERSAL">收款冲正</option><option value="DISCOUNT">折扣</option></select></label><label>金额<input v-model="settlementForm.amount" type="number" min="0.01" step="0.01"></label><label>原因<input v-model="settlementForm.reason" required placeholder="必须填写原因"></label></div><button class="secondary" type="button" @click="adjustSettlement">登记调整</button></div><div v-if="selectedOrder.adjustments?.length" class="action-block"><h3>结算调整记录</h3>
    <ul class="assigned-list"><li v-for="adjustment in selectedOrder.adjustments" :key="adjustment.id">{{ adjustment.type }} · {{ money(adjustment.amount) }} · {{ adjustment.reason }}</li></ul></div><div v-if="selectedOrder.events?.length" class="action-block"><h3>订单事件</h3>
    <ul class="assigned-list"><li v-for="event in selectedOrder.events" :key="event.id">{{ event.eventType }} · {{ event.fromStatus || '—' }} → {{ event.toStatus || '—' }} · {{ event.reason || '—' }}</li></ul></div></div></dialog>
</template>
