<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'
import { ArrowDown, ArrowRight, ArrowUpRight, BedDouble, Bell, CalendarDays, Camera, ChevronRight, Clock3, DoorOpen, MapPin, Menu, Pencil, ReceiptText, Search, Star, Trash2, Trees, UserRound, UsersRound, X } from '@lucide/vue'
import { prepareProfileAvatar } from './profileAvatar'

const api = import.meta.env.VITE_API_BASE_URL || '/api/v1'
const menuOpen = ref(false)
const activeFilter = ref('全部房型')
const today = import.meta.env.VITE_TEST_TODAY || new Date().toISOString().slice(0, 10)
const addDays = (date, days) => { const value = new Date(`${date}T00:00:00Z`); value.setUTCDate(value.getUTCDate() + days); return value.toISOString().slice(0, 10) }
const checkIn = ref(addDays(today, 1))
const checkOut = ref(addDays(today, 3))
const guests = ref(2)
const toast = ref('')
const loadingRooms = ref(false)
const roomsError = ref('')
const appliedStay = ref(null)
const authBusy = ref(false)
const bookingBusy = ref(false)
const authError = ref('')
const bookingError = ref('')
const authMode = ref('login')
const authToken = ref(localStorage.getItem('homestay_user_token') || '')
const currentUser = ref(JSON.parse(localStorage.getItem('homestay_user') || 'null'))
// Staff accounts continue into the operations console from the same login box.
const STAFF_ROLES = ['FRONT_DESK', 'OPERATOR', 'OPERATION_ADMIN', 'ADMIN', 'SYSTEM_ADMIN']
const authDialog = ref(null)
const bookingDialog = ref(null)
const selectedRoom = ref(null)
const bookingQuantity = ref(1)
const bookingGuestIds = ref([])
const pendingRoom = ref(null)
const rooms = ref([])
const orders = ref([])
const orderDetail = ref(null)
const guestsList = ref([])
const selectedPayment = ref(null)
const paymentBusy = ref(false)
const cancelResult = ref(null)
const page = ref('home')
const pageBusy = ref(false)
const pageError = ref('')
const notifications = ref([])
const notificationUnread = ref(0)
const notificationsBusy = ref(false)
const guestsBusy = ref(false)
const guestFormOpen = ref(false)
const editingGuestId = ref(null)
const guestError = ref('')
const guestForm = ref({ name: '', gender: '', phone: '', idType: 'ID_CARD', idNo: '', remark: '' })
const reviewBusy = ref(false)
const orderStatus = ref('')
const orderPage = ref(1)
const orderPageCount = ref(0)
const orderStatuses = ['PENDING_PAYMENT', 'CONFIRMED', 'PARTIALLY_CHECKED_IN', 'CHECKED_IN', 'PARTIALLY_CHECKED_OUT', 'COMPLETED', 'CANCELLED', 'NO_SHOW']
const reviewableOrders = ref([])
const reviewError = ref('')
const reviewForm = ref({ orderNo: '', score: 5, content: '' })
const reviewedOrders = ref(new Set())
const authForm = ref({ username: '', password: '', displayName: '', phone: '' })
const bookingForm = ref({ contactName: '', contactPhone: '' })
const profile = ref(null)
const profileLoading = ref(false)
const profileBusy = ref(false)
const profileEditing = ref(false)
const profileError = ref('')
const profileForm = ref({})
const profileNameInput = ref(null)
const profileEditButton = ref(null)
const profileAvatarInput = ref(null)
const profileAvatarChange = ref(null)
const profileAvatarBusy = ref(false)
const profileAvatarError = ref('')
const profileGenders = {
  FEMALE: '女',
  MALE: '男',
  OTHER: '其他',
  UNDISCLOSED: '不愿透露'
}
const accountLinks = [
  { page: 'orders', label: '我的订单', icon: ReceiptText },
  { page: 'guests', label: '常用入住人', icon: UsersRound },
  { page: 'notifications', label: '消息中心', icon: Bell },
  { page: 'reviews', label: '我的评价', icon: Star }
]
const profileName = computed(() => profile.value?.nickname || currentUser.value?.displayName || currentUser.value?.username || '')
const profileInitial = computed(() => Array.from(profileName.value.trim())[0]?.toUpperCase() || '')
const profileAvatar = computed(() => profileAvatarChange.value ?? profile.value?.avatar)
const maskedProfilePhone = computed(() => {
  const phone = profile.value?.phone?.trim()
  if (!phone) return '未填写'
  return phone.length > 4 ? `•••• ${phone.slice(-4)}` : '••••'
})
const profileFields = ['displayName', 'phone', 'nickname', 'birthday', 'gender', 'email', 'homeCity']
const profileHasChanges = computed(() => profileAvatarChange.value !== null ||
  profileFields.some((key) => profileForm.value[key]?.trim() !== (profile.value?.[key] || '')))
const registrationDate = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'long' })
const birthdayDate = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'long', timeZone: 'UTC' })
const maxBirthday = new Date().toLocaleDateString('sv-SE')

const filters = [
  { label: '全部房型' },
  { label: '山景房', pattern: /山景|松林/ },
  { label: '溪景房', pattern: /溪景|溪流|溪畔/ },
  { label: '整栋包院', pattern: /整栋|包院|小院/ }
]
const samplePhotos = {
  '/assets/room-warm.svg': '/assets/pine-room.webp',
  '/assets/room-stream.svg': '/assets/stream-room.webp',
  '/assets/courtyard.svg': '/assets/garden-villa.webp'
}
const filteredRooms = computed(() => {
  const pattern = filters.find(({ label }) => label === activeFilter.value)?.pattern
  return pattern ? rooms.value.filter((room) => pattern.test(`${room.name} ${room.description || ''}`)) : rooms.value
})
const earliestCheckout = computed(() => checkIn.value ? addDays(checkIn.value, 1) : today)
const latestCheckout = computed(() => checkIn.value ? addDays(checkIn.value, 366) : undefined)
const stayChanged = computed(() => appliedStay.value && (
  checkIn.value !== appliedStay.value.checkIn ||
  checkOut.value !== appliedStay.value.checkOut ||
  guests.value !== appliedStay.value.guests
))
const stayNights = computed(() => appliedStay.value
  ? (Date.parse(appliedStay.value.checkOut) - Date.parse(appliedStay.value.checkIn)) / 86400000
  : 0)
const priceFormat = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 2 })
const dateFormat = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', timeZone: 'UTC' })
const formatPrice = (value) => priceFormat.format(value)
const formatStayDate = (value) => dateFormat.format(new Date(value))
const completedOrders = computed(() => reviewableOrders.value)
const paymentStatusLabel = computed(() => ({ PENDING: '待支付', SUCCESS: '支付成功', FAILED: '支付失败', CANCELLED: '支付已取消', EXPIRED: '支付已过期' }[selectedPayment.value?.status] || selectedPayment.value?.status || '待支付'))

class ApiError extends Error {
  constructor(message, status = 0, kind = 'api') {
    super(message)
    this.status = status
    this.kind = kind
  }
}

function statusLabel(status) {
  return { PENDING_PAYMENT: '待支付', CONFIRMED: '已确认', PARTIALLY_CHECKED_IN: '部分入住', CHECKED_IN: '入住中', PARTIALLY_CHECKED_OUT: '部分退房', COMPLETED: '已完成', CANCELLED: '已取消', NO_SHOW: '未入住' }[status] || status
}
function formatDate(value) { return value ? new Date(value).toLocaleString('zh-CN', { dateStyle: 'short', timeStyle: 'short' }) : '—' }
function paymentLabel(status) {
  return { UNPAID: '未支付', PAID: '已支付', CANCELLED: '已取消', REFUNDED: '已退款', FAILED: '支付失败', EXPIRED: '已过期' }[status] || status
}
function userHeaders(extra = {}) { return authToken.value ? { Authorization: `Bearer ${authToken.value}`, ...extra } : { ...extra } }
function notify(message) { toast.value = message; window.setTimeout(() => { toast.value = '' }, 3200) }
function openDialog(dialog) { nextTick(() => { if (dialog.value && !dialog.value.open) dialog.value.showModal() }) }
function closeDialog(dialog) {
  const target = dialog?.value || dialog
  if (target?.open) target.close()
}
function scrollTop() { window.scrollTo({ top: 0, behavior: 'smooth' }) }
async function navigateHome(section) {
  const alreadyHome = page.value === 'home'
  page.value = 'home'
  menuOpen.value = false
  if (section) {
    if (!alreadyHome) await nextTick()
    document.getElementById(section)?.scrollIntoView()
  } else {
    scrollTop()
  }
}

function updateCheckout() {
  if (checkIn.value && checkOut.value < earliestCheckout.value) checkOut.value = earliestCheckout.value
}

function useRoomFallback(event, room) {
  room.image = room.stockImage || ''
  room.isSample = Boolean(room.stockImage)
  if (room.image && event.target.getAttribute('src') === room.image) room.image = ''
}

function clearSession(message = '登录状态已过期，请重新登录') {
  authToken.value = ''
  currentUser.value = null
  profile.value = null
  resetProfileDraft()
  profileLoading.value = false
  profileBusy.value = false
  profileError.value = ''
  orders.value = []
  notifications.value = []
  notificationUnread.value = 0
  page.value = 'home'
  localStorage.removeItem('homestay_user_token')
  localStorage.removeItem('homestay_user')
  if (message) notify(message)
}

async function request(path, options = {}) {
  let response
  try {
    const headers = { ...(options.body ? { 'Content-Type': 'application/json' } : {}), ...(options.headers || {}) }
    response = await fetch(`${api}${path}`, { ...options, headers })
  } catch {
    throw new ApiError('网络连接失败，请检查网络后重试', 0, 'network')
  }
  const payload = await response.json().catch(() => ({}))
  if (!response.ok) {
    const message = payload.message || payload.detail || payload.error || (response.status === 401 ? '请先登录' : response.status === 403 ? '当前账号没有权限' : `请求失败（${response.status}）`)
    const error = new ApiError(message, response.status)
    if (response.status === 401 && authToken.value && headers.Authorization === `Bearer ${authToken.value}`) clearSession()
    throw error
  }
  return payload
}

function handlePageError(error) {
  if (error.kind === 'network') pageError.value = '网络连接失败，请检查网络后重试。'
  else if (error.status === 403) pageError.value = '当前账号没有访问权限。'
  else pageError.value = error.message || '加载失败，请稍后重试。'
}

function showAuth(mode = 'login') {
  authMode.value = mode
  authError.value = ''
  openDialog(authDialog)
}

async function loadRooms() {
  loadingRooms.value = true
  roomsError.value = ''
  const stay = { checkIn: checkIn.value, checkOut: checkOut.value, guests: guests.value }
  try {
    const query = new URLSearchParams(stay)
    const payload = await request(`/room-types?${query}`)
    rooms.value = Array.isArray(payload.data) ? payload.data.map((room) => {
      const stockImage = samplePhotos[room.coverImage]
      const photo = (!stockImage && room.coverImage) || room.images?.find((item) => item.imageUrl)?.imageUrl
      return {
        ...room,
        price: Number(room.price),
        image: photo || stockImage,
        stockImage,
        isSample: !photo && Boolean(stockImage),
        availableCount: Number(room.availableCount || 0)
      }
    }) : []
    appliedStay.value = stay
  } catch (error) {
    rooms.value = []
    roomsError.value = error.kind === 'network' ? '网络连接失败，请稍后再试。' : error.message
  } finally {
    loadingRooms.value = false
  }
}

async function submitAuth() {
  authBusy.value = true
  authError.value = ''
  try {
    if (authMode.value === 'register') {
      await request('/auth/register', { method: 'POST', body: JSON.stringify(authForm.value) })
      authMode.value = 'login'
      authForm.value.password = ''
      notify('注册成功，请登录')
    } else {
      const payload = await request('/auth/login', { method: 'POST', body: JSON.stringify({ username: authForm.value.username, password: authForm.value.password }) })
      authToken.value = payload.data.token
      currentUser.value = payload.data.user
      localStorage.setItem('homestay_user_token', authToken.value)
      localStorage.setItem('homestay_user', JSON.stringify(currentUser.value))
      if (STAFF_ROLES.includes(payload.data.user.role)) {
        // Same origin, so the operations console picks the session straight up.
        localStorage.setItem('homestay_admin_token', payload.data.token)
        window.location.assign('/admin/')
        return
      }
      closeDialog(authDialog)
      notify(`欢迎回来，${currentUser.value.displayName || currentUser.value.username}`)
      if (pendingRoom.value) {
        const room = pendingRoom.value
        pendingRoom.value = null
        await reserve(room)
      }
    }
  } catch (error) {
    authError.value = error.kind === 'network' ? '网络连接失败，请稍后重试' : error.message
  } finally {
    authBusy.value = false
  }
}

function logout() {
  if (authToken.value) request('/auth/logout', { method: 'POST', headers: userHeaders() }).catch(() => {})
  clearSession('已退出登录')
  page.value = 'home'
}

async function searchRooms() {
  if (checkOut.value <= checkIn.value) {
    notify('离店日期必须晚于入住日期')
    return
  }
  await loadRooms()
  if (page.value === 'home') await navigateHome('rooms')
}

async function reserve(room) {
  if (!room.availableCount || stayChanged.value || !appliedStay.value) return
  if (!authToken.value) {
    pendingRoom.value = room
    showAuth('login')
    return
  }
  selectedRoom.value = room
  bookingForm.value = { contactName: currentUser.value?.displayName || '', contactPhone: currentUser.value?.phone || '' }
  bookingQuantity.value = 1
  bookingGuestIds.value = []
  bookingError.value = ''
  await loadGuests()
  openDialog(bookingDialog)
}

async function submitBooking() {
  if (!selectedRoom.value) return
  bookingBusy.value = true
  bookingError.value = ''
  const idempotencyKey = `web-${crypto.randomUUID?.() || `${Date.now()}-${Math.random()}`}`
  try {
    const payload = await request('/reservations', {
      method: 'POST',
      headers: userHeaders({ 'Idempotency-Key': idempotencyKey }),
      body: JSON.stringify({ ...appliedStay.value, contactName: bookingForm.value.contactName, contactPhone: bookingForm.value.contactPhone, items: [{ roomTypeId: selectedRoom.value.id, quantity: Number(bookingQuantity.value) }], guestIds: bookingGuestIds.value.map(Number) })
    })
    const orderNo = payload.data.orderNo
    const payment = await request(`/reservations/${orderNo}/payments`, { method: 'POST', headers: userHeaders() })
    closeDialog(bookingDialog)
    selectedPayment.value = { ...payment.data, orderNo, amount: payment.data.amount || payload.data.total }
    page.value = 'payment'
    pageError.value = ''
    notify(`订单 ${orderNo} 已创建，请完成支付`)
    scrollTop()
  } catch (error) {
    bookingError.value = error.kind === 'network' ? '网络连接失败，请稍后重试' : error.message
  } finally {
    bookingBusy.value = false
  }
}

async function loadOrders() {
  if (!authToken.value) return
  pageBusy.value = true
  pageError.value = ''
  try {
    if (page.value === 'reviews') {
      const completed = []
      let next = 1
      let pages = 1
      while (next <= pages) {
        const payload = await request(`/reservations?status=COMPLETED&page=${next++}&size=50`, { headers: userHeaders() })
        completed.push(...(payload.data || []))
        pages = payload.totalPages
      }
      reviewableOrders.value = completed
    } else {
      const params = new URLSearchParams({ page: orderPage.value })
      if (orderStatus.value) params.set('status', orderStatus.value)
      let payload = await request(`/reservations?${params}`, { headers: userHeaders() })
      if (orderPage.value > Math.max(1, payload.totalPages)) {
        orderPage.value = Math.max(1, payload.totalPages)
        params.set('page', orderPage.value)
        payload = await request(`/reservations?${params}`, { headers: userHeaders() })
      }
      orderPageCount.value = payload.totalPages
      orders.value = payload.data || []
    }
  } catch (error) {
    handlePageError(error)
  } finally {
    pageBusy.value = false
  }
}

async function loadNotifications() {
  if (!authToken.value) return
  notificationsBusy.value = true
  try {
    const payload = await request('/notifications?page=1&size=50', { headers: userHeaders() })
    notifications.value = payload.data?.data || []
    notificationUnread.value = Number(payload.data?.unreadCount || 0)
  } catch (error) {
    handlePageError(error)
  } finally {
    notificationsBusy.value = false
  }
}

async function markNotificationRead(notification) {
  if (notification.readAt) return
  try {
    await request(`/notifications/${notification.id}/read`, { method: 'PATCH', headers: userHeaders() })
    notification.readAt = new Date().toISOString()
    notificationUnread.value = Math.max(0, notificationUnread.value - 1)
  } catch (error) {
    handlePageError(error)
  }
}

async function markAllNotificationsRead() {
  try {
    await request('/notifications/read-all', { method: 'POST', headers: userHeaders() })
    notifications.value = notifications.value.map((item) => ({ ...item, readAt: item.readAt || new Date().toISOString() }))
    notificationUnread.value = 0
  } catch (error) {
    handlePageError(error)
  }
}

async function loadOrderDetail(orderNo) {
  pageBusy.value = true
  pageError.value = ''
  orderDetail.value = null
  try {
    orderDetail.value = (await request(`/reservations/${encodeURIComponent(orderNo)}`, { headers: userHeaders() })).data
  } catch (error) {
    handlePageError(error)
  } finally {
    pageBusy.value = false
  }
}

async function openPage(nextPage) {
  menuOpen.value = false
  if (nextPage === 'profile' && page.value === 'profile') return
  page.value = nextPage
  pageError.value = ''
  cancelResult.value = null
  scrollTop()
  if (!authToken.value) {
    showAuth('login')
    page.value = 'home'
    return
  }
  if (nextPage === 'orders') await loadOrders()
  if (nextPage === 'notifications') await loadNotifications()
  if (nextPage === 'guests') await loadGuests()
  if (nextPage === 'reviews') await loadOrders()
  if (nextPage === 'profile') {
    resetProfileDraft()
    await loadProfile()
  }
}

async function loadProfile() {
  if (profileLoading.value || profileBusy.value) return
  const token = authToken.value
  profileLoading.value = true
  profile.value = null
  profileError.value = ''
  try {
    const { data } = await request('/users/me', { headers: userHeaders() })
    if (authToken.value !== token) return
    profile.value = data
    currentUser.value = { ...currentUser.value, displayName: data.displayName, phone: data.phone }
    localStorage.setItem('homestay_user', JSON.stringify(currentUser.value))
  } catch (error) {
    if (authToken.value === token) profileError.value = error.message
  } finally {
    if (authToken.value === token) profileLoading.value = false
  }
}

async function editProfile() {
  startProfileEditor()
  await nextTick()
  profileNameInput.value?.focus()
}

function startProfileEditor() {
  profileForm.value = Object.fromEntries(profileFields.map((key) => [key, profile.value[key] || '']))
  profileError.value = ''
  profileEditing.value = true
}

async function chooseProfileAvatar() {
  if (!profileEditing.value) startProfileEditor()
  await nextTick()
  profileAvatarInput.value?.click()
}

async function changeProfileAvatar(event) {
  const file = event.target.files[0]
  event.target.value = ''
  if (!file) return
  const draft = profileForm.value
  profileAvatarBusy.value = true
  profileAvatarError.value = ''
  try {
    const avatar = await prepareProfileAvatar(file)
    if (profileForm.value === draft) profileAvatarChange.value = avatar
  } catch (error) {
    if (profileForm.value === draft) profileAvatarError.value = error.message
  } finally {
    if (profileForm.value === draft) profileAvatarBusy.value = false
  }
}

function removeProfileAvatar() {
  profileAvatarChange.value = profile.value?.avatar ? '' : null
  profileAvatarError.value = ''
}

function resetProfileDraft() {
  profileEditing.value = false
  profileForm.value = {}
  profileAvatarChange.value = null
  profileAvatarBusy.value = false
  profileAvatarError.value = ''
}

async function closeProfileEditor() {
  resetProfileDraft()
  profileError.value = ''
  await nextTick()
  profileEditButton.value?.focus()
}

async function saveProfile() {
  if (!profileEditing.value || profileBusy.value || profileAvatarBusy.value || !profileHasChanges.value || !profileForm.value.displayName.trim()) return
  const token = authToken.value
  const { displayName, phone, nickname, birthday, gender, email, homeCity } = profileForm.value
  const body = {
    displayName: displayName.trim(),
    phone: phone.trim(),
    details: { nickname: nickname.trim(), birthday: birthday || null, gender: gender || null, email: email.trim(), homeCity: homeCity.trim() },
    avatar: profileAvatarChange.value
  }
  profileBusy.value = true
  profileError.value = ''
  try {
    const { data } = await request('/users/me', { method: 'PUT', headers: userHeaders(), body: JSON.stringify(body) })
    if (authToken.value !== token) return
    profile.value = { ...profile.value, ...data }
    currentUser.value = { ...currentUser.value, displayName: data.displayName, phone: data.phone }
    localStorage.setItem('homestay_user', JSON.stringify(currentUser.value))
    profileBusy.value = false
    await closeProfileEditor()
    notify('个人资料已更新')
  } catch (error) {
    if (authToken.value === token) profileError.value = error.message
  } finally {
    if (authToken.value === token) profileBusy.value = false
  }
}

async function openOrderDetail(orderNo) {
  if (!authToken.value) {
    showAuth('login')
    return
  }
  page.value = 'order-detail'
  await loadOrderDetail(orderNo)
  scrollTop()
}

async function retryPage() {
  if (page.value === 'orders' || page.value === 'reviews') return loadOrders()
  if (page.value === 'notifications') return loadNotifications()
  if (page.value === 'guests') return loadGuests()
  if (page.value === 'order-detail' && orderDetail.value) return loadOrderDetail(orderDetail.value.orderNo)
  if (page.value === 'payment' && selectedPayment.value?.orderNo) return startPayment({ orderNo: selectedPayment.value.orderNo, total: selectedPayment.value.amount })
  pageError.value = ''
}

async function startPayment(order) {
  paymentBusy.value = true
  pageError.value = ''
  try {
    const payment = await request(`/reservations/${encodeURIComponent(order.orderNo)}/payments`, { method: 'POST', headers: userHeaders() })
    selectedPayment.value = { ...payment.data, orderNo: order.orderNo, amount: payment.data.amount || order.total }
    page.value = 'payment'
    scrollTop()
  } catch (error) {
    handlePageError(error)
  } finally {
    paymentBusy.value = false
  }
}

async function simulatePayment(result) {
  if (!selectedPayment.value?.paymentNo) return
  paymentBusy.value = true
  pageError.value = ''
  try {
    const payload = await request(`/payments/${encodeURIComponent(selectedPayment.value.paymentNo)}/simulate`, { method: 'POST', headers: userHeaders(), body: JSON.stringify({ result }) })
    selectedPayment.value = { ...selectedPayment.value, ...(payload.data || {}), status: payload.data?.status || (result === 'SUCCESS' ? 'SUCCESS' : result === 'TIMEOUT' ? 'EXPIRED' : 'CANCELLED') }
    notify(result === 'SUCCESS' ? '支付成功，订单已确认' : result === 'TIMEOUT' ? '支付已超时，订单已取消' : '支付未完成，订单已取消')
    await loadOrders()
    await loadNotifications()
  } catch (error) {
    handlePageError(error)
  } finally {
    paymentBusy.value = false
  }
}

async function cancelOrder(order) {
  pageBusy.value = true
  pageError.value = ''
  try {
    const preview = await request(`/reservations/${encodeURIComponent(order.orderNo)}/cancel-preview`, { headers: userHeaders() })
    if (!preview.data?.allowed) { notify(preview.message || '当前订单不能取消'); return }
    const fee = Number(preview.data.cancellationFee || 0)
    const refund = Number(preview.data.refundAmount || 0)
    const summary = fee > 0 ? `将扣除取消费用 ¥${fee.toLocaleString()}，预计退款 ¥${refund.toLocaleString()}。` : `预计退款 ¥${refund.toLocaleString()}。`
    if (!window.confirm(`确定取消订单 ${order.orderNo} 吗？\n${summary}`)) return
    const payload = await request(`/reservations/${encodeURIComponent(order.orderNo)}/cancel`, { method: 'POST', headers: userHeaders() })
    cancelResult.value = payload.data || { orderNo: order.orderNo, status: 'CANCELLED' }
    notify(payload.message || '订单已取消')
    await loadOrders()
    await loadNotifications()
    if (page.value === 'order-detail') await loadOrderDetail(order.orderNo)
  } catch (error) {
    handlePageError(error)
  } finally {
    pageBusy.value = false
  }
}

async function loadGuests() {
  guestsBusy.value = true
  pageError.value = ''
  try {
    guestsList.value = (await request('/guests', { headers: userHeaders() })).data || []
  } catch (error) {
    handlePageError(error)
  } finally {
    guestsBusy.value = false
  }
}

function startGuestCreate() {
  editingGuestId.value = null
  guestForm.value = { name: '', gender: '', phone: '', idType: 'ID_CARD', idNo: '', remark: '' }
  guestError.value = ''
  guestFormOpen.value = true
}
function startGuestEdit(guest) {
  editingGuestId.value = guest.id
  guestForm.value = { name: guest.name || '', gender: guest.gender || '', phone: guest.phone || '', idType: guest.idType || 'ID_CARD', idNo: '', remark: guest.remark || '' }
  guestError.value = ''
  guestFormOpen.value = true
}
async function saveGuest() {
  guestsBusy.value = true
  guestError.value = ''
  try {
    const body = { ...guestForm.value }
    if (editingGuestId.value && !body.idNo) delete body.idNo
    const payload = editingGuestId.value
      ? await request(`/guests/${editingGuestId.value}`, { method: 'PUT', headers: userHeaders(), body: JSON.stringify(body) })
      : await request('/guests', { method: 'POST', headers: userHeaders(), body: JSON.stringify(body) })
    const saved = payload.data
    guestsList.value = editingGuestId.value ? guestsList.value.map((guest) => guest.id === saved.id ? saved : guest) : [saved, ...guestsList.value]
    guestFormOpen.value = false
    notify(editingGuestId.value ? '房客资料已更新' : '房客资料已保存')
  } catch (error) {
    guestError.value = error.kind === 'network' ? '网络连接失败，请稍后重试' : error.message
  } finally {
    guestsBusy.value = false
  }
}
async function deleteGuest(guest) {
  if (!window.confirm(`确定删除 ${guest.name} 的资料吗？`)) return
  guestsBusy.value = true
  try {
    await request(`/guests/${guest.id}`, { method: 'DELETE', headers: userHeaders() })
    guestsList.value = guestsList.value.filter((item) => item.id !== guest.id)
    notify('房客资料已删除')
  } catch (error) {
    handlePageError(error)
  } finally {
    guestsBusy.value = false
  }
}

async function openReview(order) {
  reviewForm.value = { orderNo: order.orderNo, score: 5, content: '' }
  reviewError.value = ''
  await openPage('reviews')
}
async function submitReview() {
  reviewBusy.value = true
  reviewError.value = ''
  try {
    await request(`/reviews?orderNo=${encodeURIComponent(reviewForm.value.orderNo)}`, { method: 'POST', headers: userHeaders(), body: JSON.stringify({ score: Number(reviewForm.value.score), content: reviewForm.value.content }) })
    reviewedOrders.value = new Set([...reviewedOrders.value, reviewForm.value.orderNo])
    notify('感谢你的评价')
    reviewForm.value = { orderNo: '', score: 5, content: '' }
  } catch (error) {
    reviewError.value = error.kind === 'network' ? '网络连接失败，请稍后重试' : error.message
  } finally {
    reviewBusy.value = false
  }
}

onMounted(() => { loadRooms(); if (authToken.value) loadNotifications() })
</script>

<template>
  <div class="site-shell">
    <a class="skip-link" href="#main-content">跳到主要内容</a>
    <header class="topbar" @keydown.esc="menuOpen = false">
      <div class="topbar-inner">
        <button class="brand" type="button" aria-label="返回栖野首页" @click="navigateHome()">
          <span class="brand-mark"><Trees :size="22" aria-hidden="true" /></span>
          <span class="brand-wordmark"><strong>栖野民宿</strong><small>QIYE HOMESTAY</small></span>
        </button>
        <nav id="main-nav" class="nav-links" :class="{ open: menuOpen }" aria-label="主导航">
          <button type="button" @click="navigateHome('rooms')">探索房型</button>
          <button type="button" @click="navigateHome('story')">关于栖野</button>
          <template v-if="currentUser && page !== 'profile'">
            <button type="button" @click="openPage('orders')">我的订单</button>
            <button type="button" class="notification-link" @click="openPage('notifications')">消息<span v-if="notificationUnread" class="notification-badge">{{ notificationUnread > 99 ? '99+' : notificationUnread }}</span></button>
            <button type="button" @click="openPage('guests')">房客资料</button>
            <button type="button" @click="openPage('reviews')">我的评价</button>
            <button type="button" @click="openPage('profile')">个人资料</button>
          </template>
        </nav>
        <div class="nav-actions">
          <button v-if="currentUser" class="login-link" type="button" @click="logout"><UserRound :size="16" aria-hidden="true" /><span>退出登录</span></button>
          <button v-else class="login-link" type="button" @click="showAuth('login')"><UserRound :size="16" aria-hidden="true" /><span>登录 / 注册</span></button>
          <button class="menu-toggle" type="button" :aria-label="menuOpen ? '关闭导航' : '打开导航'" :aria-expanded="menuOpen" aria-controls="main-nav" @click="menuOpen = !menuOpen">
            <X v-if="menuOpen" :size="21" aria-hidden="true" /><Menu v-else :size="21" aria-hidden="true" />
          </button>
        </div>
      </div>
    </header>

    <main v-if="page === 'home'" id="main-content" class="home-page" tabindex="-1">
      <section class="hero" aria-labelledby="hero-title">
        <picture class="hero-media">
          <source media="(max-width: 640px)" srcset="/assets/forest-stay-mobile.webp" />
          <img src="/assets/forest-stay.webp" alt="" width="1920" height="1000" fetchpriority="high" />
        </picture>
        <div class="page-width hero-inner">
          <div class="hero-copy">
            <p class="hero-location"><MapPin :size="17" aria-hidden="true" /> 浙江 · 莫干山</p>
            <h1 id="hero-title">莫干山民宿</h1>
            <p class="hero-intro">在竹海和溪流之间，过几天山居生活。</p>
            <button class="hero-link" type="button" @click="navigateHome('rooms')">探索房型 <ArrowDown :size="16" aria-hidden="true" /></button>
          </div>
        </div>
      </section>

      <section id="stay-search" class="page-width search-panel" aria-label="查询房源">
        <form id="stay-form" @submit.prevent="searchRooms">
          <div class="search-field">
            <CalendarDays class="search-field-icon" :size="21" aria-hidden="true" />
            <div class="search-field-value">
              <label for="check-in">入住日期</label>
              <input id="check-in" v-model="checkIn" name="checkIn" type="date" :min="today" required @change="updateCheckout" />
            </div>
          </div>
          <div class="search-field">
            <CalendarDays class="search-field-icon" :size="21" aria-hidden="true" />
            <div class="search-field-value">
              <label for="check-out">离店日期</label>
              <input id="check-out" v-model="checkOut" name="checkOut" type="date" :min="earliestCheckout" :max="latestCheckout" required />
            </div>
          </div>
          <div class="search-field search-field-guests">
            <UsersRound class="search-field-icon" :size="21" aria-hidden="true" />
            <div class="search-field-value">
              <label for="guests">入住人数</label>
              <select id="guests" v-model="guests" name="guests">
                <option v-for="count in 6" :key="count" :value="count">{{ count }} 位住客</option>
              </select>
            </div>
          </div>
          <button class="search-button" type="submit" :disabled="loadingRooms">
            <Search :size="19" aria-hidden="true" />{{ loadingRooms ? '查询中…' : '查询房源' }}
          </button>
        </form>
      </section>

      <section id="rooms" class="page-width room-section" aria-labelledby="rooms-title">
        <div class="rooms-heading">
          <div>
            <h2 id="rooms-title">精选房型</h2>
            <p v-if="appliedStay && !roomsError && !loadingRooms" class="room-results" aria-live="polite">
              {{ formatStayDate(appliedStay.checkIn) }}至{{ formatStayDate(appliedStay.checkOut) }} · {{ stayNights }} 晚 · {{ filteredRooms.length }} 种房型
            </p>
            <p v-else>山景客房、溪畔双床与独栋小院。</p>
          </div>
          <div class="filter-row" role="group" aria-label="房型筛选">
            <button v-for="filter in filters" :key="filter.label" type="button" :aria-pressed="activeFilter === filter.label" @click="activeFilter = filter.label">{{ filter.label }}</button>
          </div>
        </div>
        <p v-if="stayChanged && !loadingRooms && !roomsError" class="search-message" role="status">入住条件已更新，请重新查询房源。</p>
        <div v-if="loadingRooms" class="loading-state" role="status">正在查询房源…</div>
        <div v-else-if="roomsError" class="empty-state" role="alert">
          <strong>暂时无法加载房源</strong>
          <span>{{ roomsError }}</span>
          <button class="secondary-button" type="submit" form="stay-form">重新查询</button>
        </div>
        <div v-else-if="!rooms.length" class="empty-state">
          <strong>没有符合条件的房型</strong>
          <span>调整入住日期或入住人数后再找找。</span>
          <button class="secondary-button" type="button" @click="navigateHome('stay-search')">调整入住条件</button>
        </div>
        <div v-else-if="!filteredRooms.length" class="empty-state">
          <strong>这个分类暂无房型</strong>
          <button class="secondary-button" type="button" @click="activeFilter = '全部房型'">查看全部房型</button>
        </div>
        <div v-else class="room-grid">
          <article v-for="room in filteredRooms" :key="room.id" class="room-card">
            <div class="room-image">
              <img v-if="room.image" :src="room.image" :alt="room.isSample ? '' : room.name" width="840" height="600" loading="lazy" @error="useRoomFallback($event, room)" />
              <div v-else class="room-placeholder"><BedDouble :size="32" aria-hidden="true" /><span>暂无房型照片</span></div>
              <span class="room-tag" :class="{ 'room-tag-sold-out': !room.availableCount }">{{ room.availableCount ? `可订 · 剩余 ${room.availableCount} 间` : '所选日期已满房' }}</span>
              <span v-if="room.isSample && room.image" class="sample-label">房型示意图</span>
            </div>
            <div class="room-body">
              <h3>{{ room.name }}</h3>
              <p v-if="room.description" class="room-description">{{ room.description }}</p>
              <ul class="room-meta" aria-label="房型信息">
                <li v-if="room.bedType"><BedDouble :size="16" aria-hidden="true" />{{ room.bedType }}</li>
                <li v-if="room.maxGuests"><UsersRound :size="16" aria-hidden="true" />最多 {{ room.maxGuests }} 位</li>
                <li v-if="room.area"><DoorOpen :size="16" aria-hidden="true" />{{ room.area }} m²</li>
              </ul>
              <div class="room-card-footer">
                <div class="room-price"><strong>¥{{ formatPrice(room.price) }}</strong><span> / 晚</span></div>
                <button class="room-cta" type="button" :disabled="!room.availableCount || stayChanged" @click="reserve(room)">
                  {{ room.availableCount ? '立即预订' : '暂时满房' }}<ArrowUpRight v-if="room.availableCount" :size="16" aria-hidden="true" />
                </button>
              </div>
            </div>
          </article>
        </div>
      </section>

      <section id="story" class="story-section" aria-labelledby="story-title">
        <div class="page-width story-inner">
          <div class="story-image"><img src="/assets/bamboo-walk.webp" alt="竹林间的石阶小径" width="1050" height="800" loading="lazy" /></div>
          <div class="story-copy">
            <p class="story-location"><MapPin :size="16" aria-hidden="true" /> 浙江省湖州市德清县莫干山镇</p>
            <h2 id="story-title">在山里慢下来</h2>
            <p>早上沿竹林步道散步，午后在院子里晒太阳。两人同行可以选山景大床房，和家人朋友一起来，也可以包下一整栋小院。</p>
            <button class="story-link" type="button" @click="navigateHome('rooms')">查看房型 <ArrowRight :size="17" aria-hidden="true" /></button>
          </div>
        </div>
      </section>
    </main>

    <main v-else-if="page === 'profile'" id="main-content" class="profile-shell" tabindex="-1">
      <div class="page-width profile-layout">
        <nav class="profile-breadcrumb" aria-label="当前位置">
          <button type="button" @click="navigateHome()">首页</button>
          <ChevronRight :size="14" aria-hidden="true" />
          <span>账户中心</span>
        </nav>

        <aside class="profile-sidebar">
          <nav class="profile-nav" aria-label="账户导航">
            <span class="profile-nav-item profile-nav-current" aria-current="page">
              <UserRound :size="19" aria-hidden="true" />个人资料
            </span>
            <button v-for="link in accountLinks" :key="link.page" class="profile-nav-item" type="button" @click="openPage(link.page)">
              <component :is="link.icon" :size="19" aria-hidden="true" />
              <span>{{ link.label }}</span>
              <span v-if="link.page === 'notifications' && notificationUnread" class="notification-badge" :aria-label="`${notificationUnread} 条未读消息`">{{ notificationUnread > 99 ? '99+' : notificationUnread }}</span>
            </button>
          </nav>
        </aside>

        <div class="profile-content">
          <h1>个人资料</h1>
          <section class="profile-identity" aria-label="账户概览">
            <span class="profile-avatar" aria-hidden="true">
              <img v-if="profileAvatar" :src="profileAvatar" alt="" />
              <span v-else-if="profileInitial">{{ profileInitial }}</span>
              <UserRound v-else :size="28" />
            </span>
            <div class="profile-identity-text">
              <strong>{{ profileName }}</strong>
              <p>登录账号 <b>{{ profile?.username || currentUser?.username }}</b></p>
            </div>
            <div v-if="profile" class="profile-avatar-actions">
              <input v-if="profileEditing" ref="profileAvatarInput" type="file" hidden accept="image/jpeg,image/png,image/webp" @change="changeProfileAvatar" />
              <button class="secondary-button profile-avatar-button" type="button" :disabled="profileBusy || profileAvatarBusy" @click="chooseProfileAvatar">
                <Camera :size="16" aria-hidden="true" />{{ profileAvatarBusy ? '读取中…' : profileAvatar ? '更换头像' : '上传头像' }}
              </button>
              <button v-if="profileEditing && profileAvatar" class="profile-avatar-remove" type="button" aria-label="移除头像" title="移除头像" :disabled="profileBusy || profileAvatarBusy" @click="removeProfileAvatar">
                <Trash2 :size="17" aria-hidden="true" />
              </button>
            </div>
          </section>
          <p v-if="profileAvatarError" class="form-error profile-avatar-error" role="alert">{{ profileAvatarError }}</p>

          <div v-if="profileLoading" class="loading-state" role="status">正在加载个人资料…</div>
          <div v-else-if="!profile" class="empty-state" role="alert">
            <strong>暂时无法加载个人资料</strong>
            <span>{{ profileError }}</span>
            <button class="secondary-button" type="button" @click="loadProfile">重新加载</button>
          </div>

          <template v-else>
            <section class="profile-section" aria-labelledby="profile-details-title">
              <div class="profile-section-heading">
                <h2 id="profile-details-title">个人信息</h2>
                <button v-if="!profileEditing" ref="profileEditButton" class="secondary-button profile-edit" type="button" :disabled="profileBusy" @click="editProfile">
                  <Pencil :size="16" aria-hidden="true" />编辑资料
                </button>
              </div>
              <form v-if="profileEditing" class="profile-form" @submit.prevent="saveProfile">
                <fieldset class="profile-fields" :disabled="profileBusy">
                  <label for="profile-display-name">姓名<input id="profile-display-name" ref="profileNameInput" v-model="profileForm.displayName" autocomplete="name" maxlength="80" required /></label>
                  <label for="profile-nickname">昵称 <span>（选填）</span><input id="profile-nickname" v-model="profileForm.nickname" autocomplete="nickname" maxlength="40" /></label>
                  <label for="profile-birthday">生日 <span>（选填）</span><input id="profile-birthday" v-model="profileForm.birthday" type="date" autocomplete="bday" :max="maxBirthday" /></label>
                  <label for="profile-gender">性别 <span>（选填）</span>
                    <select id="profile-gender" v-model="profileForm.gender">
                      <option value="">未填写</option>
                      <option v-for="(label, value) in profileGenders" :key="value" :value="value">{{ label }}</option>
                    </select>
                  </label>
                  <label for="profile-home-city">常住城市 <span>（选填）</span><input id="profile-home-city" v-model="profileForm.homeCity" autocomplete="address-level2" maxlength="80" /></label>
                </fieldset>
                <fieldset class="profile-fields profile-contact-fields" :disabled="profileBusy">
                  <legend>联系方式</legend>
                  <label for="profile-phone">手机号 <span>（选填）</span><input id="profile-phone" v-model="profileForm.phone" type="tel" inputmode="tel" autocomplete="tel" maxlength="32" /></label>
                  <label for="profile-email">邮箱 <span>（选填）</span><input id="profile-email" v-model="profileForm.email" type="email" autocomplete="email" maxlength="254" /></label>
                </fieldset>
                <p v-if="profileError" class="form-error" role="alert">{{ profileError }}</p>
                <div class="profile-form-actions">
                  <button class="secondary-button" type="button" :disabled="profileBusy" @click="closeProfileEditor">取消</button>
                  <button class="primary-button" type="submit" :disabled="profileBusy || profileAvatarBusy || !profileHasChanges || !profileForm.displayName?.trim()">{{ profileBusy ? '保存中…' : '保存资料' }}</button>
                </div>
              </form>
              <dl v-else class="profile-details">
                <div>
                  <dt>姓名</dt>
                  <dd>{{ profile.displayName || '未填写' }}</dd>
                </div>
                <div>
                  <dt>昵称</dt>
                  <dd>{{ profile.nickname || '未填写' }}</dd>
                </div>
                <div>
                  <dt>生日</dt>
                  <dd><time v-if="profile.birthday" :datetime="profile.birthday">{{ birthdayDate.format(new Date(profile.birthday)) }}</time><span v-else>未填写</span></dd>
                </div>
                <div>
                  <dt>性别</dt>
                  <dd>{{ profileGenders[profile.gender] || '未填写' }}</dd>
                </div>
                <div>
                  <dt>常住城市</dt>
                  <dd>{{ profile.homeCity || '未填写' }}</dd>
                </div>
              </dl>
            </section>

            <section v-if="!profileEditing" class="profile-section" aria-labelledby="profile-contact-title">
              <div class="profile-section-heading"><h2 id="profile-contact-title">联系方式</h2></div>
              <dl class="profile-details">
                <div><dt>预订手机号</dt><dd>{{ maskedProfilePhone }}</dd></div>
                <div><dt>邮箱</dt><dd>{{ profile.email || '未填写' }}</dd></div>
              </dl>
            </section>

            <section class="profile-section" aria-labelledby="profile-record-title">
              <div class="profile-section-heading"><h2 id="profile-record-title">账户记录</h2></div>
              <dl class="profile-records">
                <div>
                  <dt><CalendarDays :size="17" aria-hidden="true" />注册日期</dt>
                  <dd><time v-if="profile.createdAt" :datetime="profile.createdAt">{{ registrationDate.format(new Date(profile.createdAt)) }}</time><span v-else>—</span></dd>
                </div>
                <div>
                  <dt><Clock3 :size="17" aria-hidden="true" />最近登录</dt>
                  <dd><time v-if="profile.lastLoginAt" :datetime="profile.lastLoginAt">{{ formatDate(profile.lastLoginAt) }}</time><span v-else>—</span></dd>
                </div>
              </dl>
            </section>
          </template>
        </div>
      </div>
    </main>

    <main v-else id="main-content" class="account-shell" tabindex="-1">
      <section class="account-hero"><p class="eyebrow">QIYE ACCOUNT</p><h1>{{ page === 'orders' ? '我的订单' : page === 'order-detail' ? '订单详情' : page === 'payment' ? '支付订单' : page === 'notifications' ? '消息中心' : page === 'guests' ? '房客资料' : page === 'reviews' ? '完成你的评价' : '栖野账户' }}</h1><p>你好，{{ currentUser?.displayName || currentUser?.username }}。你的山野旅程都在这里。</p></section>
      <section class="account-content">
        <div v-if="pageError" class="error-banner" role="alert"><span>{{ pageError }}</span><button type="button" @click="retryPage">重试</button></div>

        <template v-if="page === 'orders'">
          <label class="order-filter">订单状态
            <select v-model="orderStatus" :disabled="pageBusy" @change="orderPage = 1; loadOrders()">
              <option value="">全部状态</option>
              <option v-for="status in orderStatuses" :key="status" :value="status">{{ statusLabel(status) }}</option>
            </select>
          </label>
          <div v-if="pageBusy" class="loading-state" role="status">正在加载订单…</div>
          <div v-else-if="!orders.length" class="empty-state"><strong>{{ orderStatus ? '没有符合状态的订单' : '还没有订单' }}</strong><span v-if="!orderStatus">去精选房型选一处喜欢的角落吧。</span><button v-if="!orderStatus" class="primary-button" type="button" @click="page = 'home'; scrollTop()">浏览房型</button></div>
          <div v-else class="orders-page-list"><article v-for="order in orders" :key="order.orderNo" class="order-card"><div class="order-card-head"><div><p class="eyebrow">ORDER {{ order.orderNo }}</p><h2>{{ order.checkIn }} → {{ order.checkOut }}</h2><p>{{ order.contactName }} · {{ order.roomCount }} 间房<template v-if="Number.isInteger(order.guests)"> · {{ order.guests }} 位入住</template></p></div><span class="status-pill" :class="`status-${order.status.toLowerCase()}`">{{ statusLabel(order.status) }}</span></div><div class="order-card-foot"><div><strong>¥{{ Number(order.total).toLocaleString() }}</strong><span>{{ paymentLabel(order.paymentStatus) }}</span></div><div class="order-actions"><button class="secondary-button" type="button" @click="openOrderDetail(order.orderNo)">查看详情</button><button v-if="order.status === 'PENDING_PAYMENT'" class="primary-button" type="button" :disabled="paymentBusy" @click="startPayment(order)">去支付</button><button v-if="['PENDING_PAYMENT','CONFIRMED'].includes(order.status)" class="danger-button" type="button" @click="cancelOrder(order)">取消订单</button><button v-if="order.status === 'COMPLETED' && !reviewedOrders.has(order.orderNo)" class="secondary-button" type="button" @click="openReview(order)">去评价</button></div></div></article></div>
          <div v-if="cancelResult" class="result-banner success-result"><strong>订单已取消</strong><span>{{ cancelResult.refundAmount && Number(cancelResult.refundAmount) > 0 ? `已记录模拟退款 ¥${Number(cancelResult.refundAmount).toLocaleString()}` : '本订单未产生退款' }}</span></div>
          <nav v-if="orderPageCount > 1" class="order-pagination" aria-label="订单分页">
            <button class="secondary-button" type="button" :disabled="pageBusy || orderPage <= 1" @click="orderPage--; loadOrders()">上一页</button>
            <span>第 {{ orderPage }} / {{ orderPageCount }} 页</span>
            <button class="secondary-button" type="button" :disabled="pageBusy || orderPage >= orderPageCount" @click="orderPage++; loadOrders()">下一页</button>
          </nav>
        </template>

        <template v-else-if="page === 'notifications'">
          <div class="page-heading"><div><p class="eyebrow">NOTIFICATION CENTER</p><h2>消息中心</h2><p>订单、支付、入住和评价回复都会在这里留下记录。</p></div><button class="secondary-button" type="button" :disabled="!notificationUnread" @click="markAllNotificationsRead">全部标为已读</button></div>
          <div v-if="notificationsBusy && !notifications.length" class="loading-state" role="status">正在加载消息…</div>
          <div v-else-if="!notifications.length" class="empty-state"><strong>还没有新消息</strong><span>完成预订或入住后，重要进度会在这里提醒你。</span></div>
          <div v-else class="notification-list"><article v-for="notification in notifications" :key="notification.id" class="notification-card" :class="{ unread: !notification.readAt }" role="button" tabindex="0" @click="markNotificationRead(notification)" @keyup.enter="markNotificationRead(notification)"><div class="notification-icon">{{ notification.notificationType === 'PAYMENT_SUCCESS' ? '✓' : notification.notificationType === 'REVIEW_REPLY' ? '↩' : '•' }}</div><div><div class="notification-head"><h3>{{ notification.title }}</h3><time>{{ formatDate(notification.createdAt) }}</time></div><p>{{ notification.content }}</p><small v-if="notification.relatedOrderNo">订单 {{ notification.relatedOrderNo }}</small></div><span v-if="!notification.readAt" class="unread-dot" aria-label="未读"></span></article></div>
        </template>

        <template v-else-if="page === 'order-detail'">
          <div v-if="pageBusy" class="loading-state" role="status">正在加载订单详情…</div>
          <div v-else-if="orderDetail" class="detail-layout"><div class="detail-main"><div v-if="cancelResult" class="result-banner success-result"><strong>订单已取消</strong><span>{{ cancelResult.refundAmount && Number(cancelResult.refundAmount) > 0 ? `已记录模拟退款 ¥${Number(cancelResult.refundAmount).toLocaleString()}` : '本订单未产生退款' }}</span></div><div class="detail-card"><div class="detail-card-head"><div><p class="eyebrow">ORDER {{ orderDetail.orderNo }}</p><h2>{{ statusLabel(orderDetail.status) }}</h2></div><span class="status-pill" :class="`status-${orderDetail.status.toLowerCase()}`">{{ paymentLabel(orderDetail.paymentStatus) }}</span></div><dl class="detail-grid"><div><dt>入住日期</dt><dd>{{ orderDetail.checkIn }}</dd></div><div><dt>离店日期</dt><dd>{{ orderDetail.checkOut }}</dd></div><div><dt>联系人</dt><dd>{{ orderDetail.contactName }}</dd></div><div><dt>联系电话</dt><dd>{{ orderDetail.contactPhone }}</dd></div><div v-if="Number.isInteger(orderDetail.guests)"><dt>入住人数</dt><dd>{{ orderDetail.guests }} 位</dd></div><div><dt>订单金额</dt><dd>¥{{ Number(orderDetail.total).toLocaleString() }}</dd></div></dl></div><div class="detail-card"><h3>房型明细</h3><ul class="detail-list"><li v-for="item in orderDetail.items" :key="item.id"><span>{{ item.roomTypeName }} × {{ item.quantity }}</span><span>¥{{ Number(item.unitPrice).toLocaleString() }} × {{ item.nights }} 晚</span></li></ul></div><div v-if="orderDetail.rooms?.length" class="detail-card"><h3>入住安排</h3><ul class="detail-list"><li v-for="room in orderDetail.rooms" :key="room.reservationRoomId"><span>房间 {{ room.roomNo }}</span><span>{{ room.status }}</span></li></ul></div><div v-if="orderDetail.guests?.length" class="detail-card"><h3>入住人</h3><ul class="detail-list"><li v-for="guest in orderDetail.guests" :key="guest.id"><span>{{ guest.name }}</span><span>{{ guest.idNoMasked }}</span></li></ul></div><div v-if="orderDetail.charges?.length" class="detail-card"><h3>附加费用</h3><ul class="detail-list"><li v-for="charge in orderDetail.charges" :key="charge.id"><span>{{ charge.type }} · {{ charge.description || "—" }}</span><span>¥{{ Number(charge.amount).toLocaleString() }}</span></li></ul></div><div v-if="orderDetail.payments?.length" class="detail-card"><h3>支付记录</h3><ul class="detail-list"><li v-for="payment in orderDetail.payments" :key="payment.paymentNo"><span>{{ payment.paymentNo }} · {{ payment.method }}</span><span>{{ payment.status }} · ¥{{ Number(payment.amount).toLocaleString() }}</span></li></ul></div></div><aside class="detail-aside"><button class="secondary-button full-width" type="button" @click="openPage('orders')">← 返回订单</button><button v-if="orderDetail.status === 'PENDING_PAYMENT'" class="primary-button full-width" type="button" @click="startPayment(orderDetail)">去支付</button><button v-if="['PENDING_PAYMENT','CONFIRMED'].includes(orderDetail.status)" class="danger-button full-width" type="button" @click="cancelOrder(orderDetail)">取消订单</button><button v-if="orderDetail.status === 'COMPLETED' && !reviewedOrders.has(orderDetail.orderNo)" class="secondary-button full-width" type="button" @click="openReview(orderDetail)">评价本次入住</button></aside></div>
        </template>

        <template v-else-if="page === 'payment'">
          <div class="payment-layout"><div class="payment-card"><p class="eyebrow">SIMULATED PAYMENT</p><h2>确认支付</h2><p>订单 {{ selectedPayment?.orderNo }} 的模拟支付单已创建。选择结果完成本次演示流程。</p><div class="payment-amount">¥{{ Number(selectedPayment?.amount || 0).toLocaleString() }}</div><dl class="payment-meta"><div><dt>支付单号</dt><dd>{{ selectedPayment?.paymentNo }}</dd></div><div><dt>支付方式</dt><dd>{{ selectedPayment?.method || 'SIMULATED' }}</dd></div><div><dt>状态</dt><dd>{{ paymentStatusLabel }}</dd></div></dl><div v-if="selectedPayment?.status === 'PENDING'" class="payment-actions"><button class="primary-button" type="button" :disabled="paymentBusy" @click="simulatePayment('SUCCESS')">{{ paymentBusy ? '处理中…' : '模拟支付成功' }}</button><button class="secondary-button" type="button" :disabled="paymentBusy" @click="simulatePayment('FAILURE')">模拟支付失败</button><button class="text-button" type="button" :disabled="paymentBusy" @click="simulatePayment('CANCEL')">取消支付</button><button class="text-button" type="button" :disabled="paymentBusy" @click="simulatePayment('TIMEOUT')">模拟支付超时</button></div><div v-else class="result-banner" :class="selectedPayment?.status === 'SUCCESS' ? 'success-result' : 'warning-result'"><strong>{{ paymentStatusLabel }}</strong><span>{{ selectedPayment?.status === 'SUCCESS' ? '订单已确认，可以在订单详情中查看。' : '你可以返回订单列表查看最新状态。' }}</span></div></div><aside class="payment-help"><h3>安全提示</h3><p>这是栖野的模拟支付环境，不会收集真实银行卡信息。</p><button class="secondary-button full-width" type="button" @click="openPage('orders')">返回我的订单</button></aside></div>
        </template>

        <template v-else-if="page === 'guests'">
          <div class="page-heading"><div><p class="eyebrow">TRAVEL COMPANIONS</p><h2>房客资料</h2><p>证件信息会加密保存，页面仅展示脱敏结果。</p></div><button class="primary-button" type="button" @click="startGuestCreate">+ 新增房客</button></div>
          <div v-if="guestsBusy && !guestsList.length" class="loading-state" role="status">正在加载房客资料…</div><div v-else-if="!guestsList.length && !guestFormOpen" class="empty-state"><strong>还没有房客资料</strong><span>保存常用同行人，预订时更方便。</span><button class="primary-button" type="button" @click="startGuestCreate">新增第一位房客</button></div><div v-else class="guest-grid"><article v-for="guest in guestsList" :key="guest.id" class="guest-card"><div class="guest-avatar">{{ guest.name?.slice(0, 1) }}</div><div class="guest-info"><h3>{{ guest.name }}</h3><p>{{ guest.phone || '未填写手机号' }}</p><p>{{ guest.idType }} · {{ guest.idNoMasked }}</p><p v-if="guest.remark">{{ guest.remark }}</p></div><div class="guest-actions"><button class="secondary-button" type="button" @click="startGuestEdit(guest)">编辑</button><button class="danger-button" type="button" @click="deleteGuest(guest)">删除</button></div></article></div>
          <form v-if="guestFormOpen" class="inline-form-card" @submit.prevent="saveGuest"><div class="page-heading compact-heading"><div><p class="eyebrow">{{ editingGuestId ? 'UPDATE PROFILE' : 'NEW PROFILE' }}</p><h2>{{ editingGuestId ? '编辑房客' : '新增房客' }}</h2></div><button class="text-button" type="button" @click="guestFormOpen = false">关闭</button></div><div class="form-grid"><label for="guest-name">姓名<input id="guest-name" v-model="guestForm.name" autocomplete="name" required /></label><label for="guest-gender">性别<select id="guest-gender" v-model="guestForm.gender" autocomplete="sex"><option value="">请选择</option><option value="FEMALE">女</option><option value="MALE">男</option><option value="OTHER">其他</option></select></label><label for="guest-phone">手机号<input id="guest-phone" v-model="guestForm.phone" type="tel" autocomplete="tel" /></label><label for="guest-id-type">证件类型<select id="guest-id-type" v-model="guestForm.idType"><option value="ID_CARD">居民身份证</option><option value="PASSPORT">护照</option><option value="OTHER">其他</option></select></label><label for="guest-id-no">{{ editingGuestId ? '更新证件号码（可留空）' : '证件号码' }}<input id="guest-id-no" v-model="guestForm.idNo" inputmode="text" :required="!editingGuestId" :placeholder="editingGuestId ? '留空则保留原证件' : '请输入证件号码'" /></label><label for="guest-remark">备注<textarea id="guest-remark" v-model="guestForm.remark" rows="2" maxlength="255"></textarea></label></div><p v-if="guestError" class="form-error" role="alert">{{ guestError }}</p><button class="primary-button" type="submit" :disabled="guestsBusy">{{ guestsBusy ? '保存中…' : '保存资料' }}</button></form>
        </template>

        <template v-else-if="page === 'reviews'">
          <div class="review-layout"><div class="review-card"><p class="eyebrow">YOUR FEEDBACK</p><h2>评价一次入住</h2><p class="review-intro">完成入住后，告诉我们哪些细节让这段旅程更特别。</p><form class="review-form" @submit.prevent="submitReview"><label for="review-order">选择已完成订单<select id="review-order" v-model="reviewForm.orderNo" required><option value="" disabled>请选择订单</option><option v-for="order in completedOrders" :key="order.orderNo" :value="order.orderNo" :disabled="reviewedOrders.has(order.orderNo)">{{ order.orderNo }} · {{ order.checkIn }} → {{ order.checkOut }}{{ reviewedOrders.has(order.orderNo) ? '（已评价）' : '' }}</option></select></label><label for="review-score">评分<select id="review-score" v-model="reviewForm.score"><option :value="5">5 分 · 非常满意</option><option :value="4">4 分 · 满意</option><option :value="3">3 分 · 一般</option><option :value="2">2 分 · 需要改进</option><option :value="1">1 分 · 不满意</option></select></label><label for="review-content">评价内容<textarea id="review-content" v-model="reviewForm.content" rows="5" maxlength="2000" placeholder="分享这次入住的感受"></textarea></label><p v-if="reviewError" class="form-error" role="alert">{{ reviewError }}</p><button class="primary-button" type="submit" :disabled="reviewBusy || !completedOrders.length">{{ reviewBusy ? '提交中…' : '提交评价' }}</button></form></div><aside class="review-help"><h3>还没有可评价的订单</h3><p v-if="!completedOrders.length">订单完成退房后会出现在这里。感谢你把真实体验告诉下一位住客。</p><p v-else>每个已完成订单只能评价一次，提交后无法重复创建。</p><button class="secondary-button full-width" type="button" @click="openPage('orders')">查看我的订单</button></aside></div>
        </template>
      </section>
    </main>

    <footer class="footer">
      <div class="page-width footer-inner">
        <button class="brand" type="button" aria-label="返回栖野首页" @click="navigateHome()">
          <span class="brand-mark"><Trees :size="22" aria-hidden="true" /></span>
          <span class="brand-wordmark"><strong>栖野民宿</strong><small>QIYE HOMESTAY</small></span>
        </button>
        <div class="footer-links">
          <button type="button" @click="navigateHome('rooms')">探索房型</button>
          <button type="button" @click="navigateHome('story')">关于栖野</button>
          <a href="tel:+865728068899">+86 572 806 8899</a>
        </div>
      </div>
    </footer>

    <dialog ref="authDialog" class="modal" aria-labelledby="auth-title"><div class="modal-card"><button class="modal-close" type="button" aria-label="关闭" @click="closeDialog(authDialog)">×</button><p class="eyebrow">QIYE ACCOUNT</p><h2 id="auth-title">{{ authMode === 'login' ? '欢迎回来' : '加入栖野' }}</h2><p class="modal-intro">{{ authMode === 'login' ? '登录后即可预订房型并查看订单。' : '注册一个账号，保存你的山野旅程。' }}</p><form class="modal-form" @submit.prevent="submitAuth"><label for="auth-username">账号<input id="auth-username" v-model="authForm.username" autocomplete="username" required /></label><label v-if="authMode === 'register'" for="auth-display-name">姓名<input id="auth-display-name" v-model="authForm.displayName" autocomplete="name" required /></label><label v-if="authMode === 'register'" for="auth-phone">手机号<input id="auth-phone" v-model="authForm.phone" type="tel" inputmode="tel" autocomplete="tel" required /></label><label for="auth-password">密码<input id="auth-password" v-model="authForm.password" type="password" :autocomplete="authMode === 'login' ? 'current-password' : 'new-password'" minlength="8" required /></label><p v-if="authError" class="form-error" role="alert">{{ authError }}</p><button class="modal-submit" type="submit" :disabled="authBusy">{{ authBusy ? '处理中…' : authMode === 'login' ? '登录' : '注册' }} <span>→</span></button></form><button class="modal-switch" type="button" @click="authMode = authMode === 'login' ? 'register' : 'login'; authError = ''">{{ authMode === 'login' ? '还没有账号？立即注册' : '已有账号？返回登录' }}</button></div></dialog>
    <dialog ref="bookingDialog" class="modal" aria-labelledby="booking-title">
      <div class="modal-card">
        <button class="modal-close" type="button" aria-label="关闭" @click="closeDialog(bookingDialog)"><X :size="20" aria-hidden="true" /></button>
        <h2 id="booking-title">确认预订</h2>
        <p class="modal-intro">{{ selectedRoom?.name }} · {{ appliedStay?.checkIn }} 至 {{ appliedStay?.checkOut }} · {{ appliedStay?.guests }} 位</p>
        <form class="modal-form" @submit.prevent="submitBooking">
          <label for="contact-name">联系人姓名<input id="contact-name" v-model="bookingForm.contactName" autocomplete="name" required /></label>
          <label for="contact-phone">联系电话<input id="contact-phone" v-model="bookingForm.contactPhone" type="tel" inputmode="tel" autocomplete="tel" required /></label>
          <label for="booking-quantity">房间数量<input id="booking-quantity" v-model.number="bookingQuantity" type="number" min="1" :max="selectedRoom?.availableCount || 1" required /></label>
          <label v-if="guestsList.length" for="booking-guests">
            入住人资料
            <select id="booking-guests" v-model="bookingGuestIds" multiple size="3">
              <option v-for="guest in guestsList" :key="guest.id" :value="guest.id">{{ guest.name }} · {{ guest.idNoMasked }}</option>
            </select>
            <small>可多选常用入住人，订单会保存当时的资料快照。</small>
          </label>
          <div v-if="selectedRoom" class="booking-summary">
            <span>¥{{ formatPrice(selectedRoom.price) }} × {{ bookingQuantity }} 间 × {{ stayNights }} 晚</span>
            <strong>房费 ¥{{ formatPrice(selectedRoom.price * bookingQuantity * stayNights) }}</strong>
          </div>
          <p v-if="bookingError" class="form-error" role="alert">{{ bookingError }}</p>
          <button class="modal-submit" type="submit" :disabled="bookingBusy">{{ bookingBusy ? '正在创建订单…' : '进入支付' }} <ArrowRight :size="17" aria-hidden="true" /></button>
        </form>
      </div>
    </dialog>
    <Transition name="toast"><div v-if="toast" class="toast" role="status" aria-live="polite">{{ toast }}</div></Transition>
  </div>
</template>
