import { isoDate } from './test-time.mjs'

const playwrightModule = process.env.PLAYWRIGHT_MODULE || '/opt/codex/runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright/index.js'
const playwright = await import(playwrightModule)
const { chromium } = playwright.default || playwright
const api = process.env.API_BASE_URL || 'http://localhost:8080/api/v1'
const userUrl = process.env.USER_WEB_URL || 'http://localhost:5173'
const adminUrl = process.env.ADMIN_WEB_URL || 'http://localhost:5174'
const username = process.env.E2E_USERNAME || `e2euser${Date.now()}`
const password = process.env.E2E_PASSWORD || 'Pass1234'

async function apiRequest(path, options = {}) {
  const response = await fetch(`${api}${path}`, { ...options, headers: { 'Content-Type': 'application/json', ...(options.headers || {}) } })
  if (!response.ok) throw new Error(`${path} returned ${response.status}: ${await response.text()}`)
  return response.json()
}

function assert(condition, message) {
  if (!condition) throw new Error(message)
}

if (!process.env.E2E_USERNAME) {
  await apiRequest('/auth/register', { method: 'POST', body: JSON.stringify({ username, phone: `135${String(Date.now()).slice(-8)}`, password, displayName: '端到端用户' }) })
}

const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROMIUM_PATH || '/usr/bin/chromium', args: ['--no-sandbox'] })
try {
  const checkIn = isoDate(0)
  const checkOut = isoDate(1)
  const seededRoomTypes = await apiRequest(`/room-types?checkIn=${checkIn}&checkOut=${checkOut}&guests=2`)
  const selectedRoomType = seededRoomTypes.data?.[0]
  assert(selectedRoomType?.availableCount >= 2, 'the first seeded room type needs two available rooms for the multi-room stay')

  const user = await browser.newPage()
  await user.goto(userUrl, { waitUntil: 'networkidle' })
  await user.locator('#check-in').fill(checkIn)
  await user.locator('#check-out').fill(checkOut)
  await user.getByRole('button', { name: '登录 / 注册' }).click()
  await user.locator('#auth-username').fill(username)
  await user.locator('#auth-password').fill(password)
  await user.locator('dialog[aria-labelledby="auth-title"] .modal-submit').click()
  await user.locator('dialog[aria-labelledby="auth-title"]').waitFor({ state: 'hidden' })

  await user.getByRole('button', { name: '查询房源' }).click()
  const roomCard = user.locator('.room-card').filter({ hasText: selectedRoomType.name }).first()
  await roomCard.getByRole('button', { name: /立即预订/ }).waitFor()
  await roomCard.getByRole('button', { name: /立即预订/ }).click()
  await user.locator('#booking-quantity').fill('2')
  await user.locator('#contact-name').fill('端到端用户')
  await user.locator('#contact-phone').fill('13500000000')
  await user.getByRole('button', { name: '进入支付' }).click()
  await user.getByRole('heading', { name: '支付订单' }).waitFor()
  await user.getByRole('button', { name: '模拟支付成功' }).click()
  await user.locator('.result-banner strong').filter({ hasText: '支付成功' }).waitFor()

  await user.getByRole('button', { name: '我的订单', exact: true }).click()
  await user.getByRole('heading', { name: '我的订单' }).waitFor()
  const orderCard = user.locator('.order-card').first()
  await orderCard.waitFor()
  const orderNo = (await orderCard.locator('.eyebrow').textContent()).replace('ORDER', '').trim()
  assert(orderNo, 'the created order number should be visible in the user order list')

  await user.getByRole('button', { name: '房客资料' }).click()
  await user.locator('.account-hero h1').filter({ hasText: '房客资料' }).waitFor()
  await user.getByRole('button', { name: /新增房客/ }).first().click()
  await user.locator('#guest-name').fill('端到端房客')
  await user.locator('#guest-phone').fill('13800000000')
  await user.locator('#guest-id-no').fill('110101199001011234')
  await user.getByRole('button', { name: '保存资料' }).click()
  await user.locator('.guest-card').getByText(/1101\*{10}1234/).waitFor()
  await user.getByRole('button', { name: '编辑' }).first().click()
  await user.locator('#guest-phone').fill('13900000000')
  await user.getByRole('button', { name: '保存资料' }).click()
  await user.getByText('13900000000', { exact: true }).waitFor()

  const result = { user: true, admin: false, flow: ['login', 'book', 'pay', 'guest-crud'] }
  if (process.env.E2E_ADMIN_USERNAME && process.env.E2E_ADMIN_PASSWORD) {
    const staff = await apiRequest('/auth/login', { method: 'POST', body: JSON.stringify({
      username: process.env.E2E_ADMIN_USERNAME, password: process.env.E2E_ADMIN_PASSWORD,
    }) })
    const replacementRoomNo = `E2E-${Date.now()}`
    await apiRequest('/admin/rooms', { method: 'POST', headers: { Authorization: `Bearer ${staff.data.token}` },
      body: JSON.stringify({ roomTypeId: selectedRoomType.id, roomNo: replacementRoomNo, status: 'AVAILABLE' }),
    })
    const admin = await browser.newPage()
    await admin.goto(adminUrl, { waitUntil: 'networkidle' })
    await admin.locator('input[autocomplete="username"]').fill(process.env.E2E_ADMIN_USERNAME)
    await admin.locator('input[autocomplete="current-password"]').fill(process.env.E2E_ADMIN_PASSWORD)
    await admin.getByRole('button', { name: /进入管理台/ }).click()
    await admin.getByRole('button', { name: '订单管理' }).click()
    const orderRow = admin.locator('button.data-row.clickable').filter({ hasText: orderNo }).first()
    await orderRow.waitFor()
    await orderRow.click()
    const orderDialog = admin.locator('dialog[aria-labelledby="order-title"]')
    await orderDialog.getByRole('heading', { name: orderNo }).waitFor()
    await orderDialog.getByRole('button', { name: '登记入住人' }).click()
    await orderDialog.getByLabel('姓名', { exact: true }).fill('端到端入住人')
    await orderDialog.getByLabel('证件号码').fill('110101199001011234')
    await orderDialog.getByRole('button', { name: '保存入住人' }).click()
    await orderDialog.getByText('端到端入住人', { exact: false }).waitFor()

    const assignSelect = orderDialog.locator('select[multiple]')
    const matchingRooms = await assignSelect.locator('option').evaluateAll((options, roomTypeName) => options
      .filter((option) => option.textContent.includes(roomTypeName))
      .map((option) => ({ value: option.value, label: option.textContent.trim() })), selectedRoomType.name)
    const bookedRooms = matchingRooms.filter((room) => !room.label.startsWith(replacementRoomNo)).slice(0, 2)
    assert(bookedRooms.length === 2, 'the admin console should expose two rooms of the booked type')
    await assignSelect.selectOption(bookedRooms.map((room) => room.value))
    await orderDialog.getByRole('button', { name: '确认分房' }).click()

    const status = orderDialog.locator('.detail-grid strong').first()
    const [firstRoomNo, secondRoomNo] = bookedRooms.map((room) => room.label.split(' · ')[0])
    const roomCheckbox = (roomNo, roomStatus) =>
      orderDialog.getByRole('checkbox', { name: `${roomNo} · ${roomStatus}`, exact: true })
    const checkInButton = orderDialog.getByRole('button', { name: '办理入住' })
    const checkOutButton = orderDialog.getByRole('button', { name: '办理退房' })
    await roomCheckbox(firstRoomNo, '待入住').check()
    await checkInButton.click()
    await status.filter({ hasText: '部分入住' }).waitFor()

    // Leave the second room selected while checking out the first room.
    await roomCheckbox(secondRoomNo, '待入住').check()
    await roomCheckbox(firstRoomNo, '入住中').check()
    admin.once('dialog', (dialog) => dialog.accept())
    await checkOutButton.click()
    await status.filter({ hasText: '部分退房' }).waitFor()
    await checkInButton.click()
    const secondOccupant = roomCheckbox(secondRoomNo, '入住中')
    await secondOccupant.waitFor()
    await status.filter({ hasText: '部分退房' }).waitFor()

    await secondOccupant.check()
    await orderDialog.getByLabel('换房到').selectOption({ label: `${replacementRoomNo} · ${selectedRoomType.name}` })
    await orderDialog.locator('input[placeholder="例如：客人申请换房"]').fill('端到端测试换房')
    await orderDialog.getByRole('button', { name: '提交换房' }).click()
    const replacementOccupant = roomCheckbox(replacementRoomNo, '入住中')
    await replacementOccupant.waitFor()

    const chargeAmount = orderDialog.locator('label').filter({ hasText: '费用金额' }).locator('input')
    await orderDialog.locator('input[placeholder="例如：MINIBAR"]').fill('TEST')
    await chargeAmount.fill('2')
    await orderDialog.locator('input[placeholder="例如：房内饮料"]').fill('端到端测试费用')
    await orderDialog.getByRole('button', { name: '登记附加费用' }).click()
    await orderDialog.getByText('端到端测试费用', { exact: false }).waitFor()

    const collectAmount = orderDialog.locator('label').filter({ hasText: '收款金额' }).locator('input')
    await collectAmount.fill('2')
    const paymentCollected = admin.waitForResponse((response) =>
      response.url().endsWith('/admin/payments/collect') && response.request().method() === 'POST')
    await orderDialog.getByRole('button', { name: '登记收款' }).click()
    assert((await paymentCollected).ok(), 'the extra charge must be collected before checkout')
    await replacementOccupant.check()
    admin.once('dialog', (dialog) => dialog.accept())
    await checkOutButton.click()
    await status.filter({ hasText: '已完成' }).waitFor()
    await orderDialog.getByRole('button', { name: '关闭' }).click()

    await admin.getByRole('button', { name: '房务任务' }).click()
    for (const roomNo of [firstRoomNo, replacementRoomNo]) {
      const taskRow = admin.locator('.data-row').filter({ has: admin.getByText(roomNo, { exact: true }) })
      await taskRow.getByText('退房后待清洁', { exact: true }).waitFor()
    }

    result.admin = true
    result.flow.push('assign-room', 'check-in', 'change-room', 'collect', 'check-out')

    await user.getByRole('button', { name: '我的订单', exact: true }).click()
    const completedCard = user.locator('.order-card').filter({ hasText: orderNo }).first()
    await completedCard.getByRole('button', { name: '去评价' }).click()
    await user.getByRole('heading', { name: '完成你的评价' }).waitFor()
    await user.locator('#review-order').selectOption(orderNo)
    await user.locator('#review-content').fill('端到端测试入住体验很好')
    await user.getByRole('button', { name: '提交评价' }).click()
    await user.getByText('感谢你的评价', { exact: true }).waitFor()
    result.flow.push('review')

    await admin.getByRole('button', { name: '评价审核' }).click()
    await admin.locator('tbody tr').filter({ hasText: '端到端测试入住体验很好' }).waitFor()
  }
  console.log(JSON.stringify({ ok: true, ...result }))
} finally {
  await browser.close()
}
