// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createApp } from 'vue'
import App from './App.vue'
import { api } from './services/api'

vi.mock('./services/api', () => ({ api: {
  settings: vi.fn(), listTables: vi.fn(), createAccount: vi.fn(), createTable: vi.fn(),
  activeAccountSeat: vi.fn(), accountProfile: vi.fn()
} }))
vi.mock('./services/socket', () => ({ watchTable: vi.fn(() => () => {}) }))

let app, root
const settle = () => new Promise(resolve => setTimeout(resolve, 0))
const rules = { minBuyIn: 1000, maxBuyIn: 4000, defaultBuyIn: 2000, totalChips: 10000, bigBlind: 20 }
beforeEach(() => {
  vi.resetAllMocks()
  localStorage.clear()
  localStorage.setItem('poker.nickname', '测试玩家')
  api.settings.mockResolvedValue(rules)
  api.listTables.mockResolvedValue([])
  root = document.createElement('div')
  document.body.append(root)
})
async function mount() { app = createApp(App); app.mount(root); await settle() }
afterEach(() => { app?.unmount(); root.remove(); localStorage.clear() })

it('distinguishes loading from an empty lobby', async () => {
  api.listTables.mockReturnValue(new Promise(() => {}))
  await mount()
  expect(root.querySelector('#open-tables').textContent).toContain('正在加载牌桌')
  expect(root.querySelector('.empty-lobby')).toBeNull()
})

it('shows an inline error and recovers after retry', async () => {
  api.listTables.mockRejectedValueOnce(new Error('网络连接失败')).mockResolvedValue([])
  await mount()
  expect(root.querySelector('#open-tables').textContent).toContain('网络连接失败')
  expect(root.querySelector('.empty-lobby')).toBeNull()
  root.querySelector('[data-testid="refresh-lobby"]').click()
  await settle()
  expect(root.querySelector('.empty-lobby')).not.toBeNull()
  expect(root.querySelector('.lobby-error')).toBeNull()
})

it('does not replace an edited buy-in during a lobby refresh', async () => {
  api.listTables.mockResolvedValue([{ ...rules, id: 'one', name: '好友桌', phase: 'WAITING', playerCount: 1, maxPlayers: 6 }])
  await mount()
  const input = root.querySelector('.row-buy-in input')
  input.value = '999'
  input.dispatchEvent(new Event('input', { bubbles: true }))
  root.querySelector('[data-testid="refresh-lobby"]').click()
  await settle()
  expect(input.value).toBe('999')
  expect(root.querySelector('.table-row > button').disabled).toBe(true)
})

it('blocks duplicate submission through the entire account and seat lookup', async () => {
  let resolveSeat
  api.createAccount.mockResolvedValue({ accountId: 'a', accountToken: 't', profile: { nickname: '测试玩家', chips: 10000 } })
  api.activeAccountSeat.mockReturnValue(new Promise(resolve => { resolveSeat = resolve }))
  api.createTable.mockRejectedValue(new Error('测试结束'))
  await mount()
  const form = root.querySelector('.create-card')
  form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
  await settle()
  form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
  await settle()
  expect(api.activeAccountSeat).toHaveBeenCalledTimes(1)
  expect(root.querySelector('.create-submit').disabled).toBe(true)
  resolveSeat(null)
  await settle()
  expect(api.createTable).toHaveBeenCalledTimes(1)
})

it.each([true, false])('submits the selected animation and squid options (%s)', async enabled => {
  api.createAccount.mockResolvedValue({ accountId: 'a', accountToken: 't', profile: { nickname: '测试玩家', chips: 10000 } })
  api.activeAccountSeat.mockResolvedValue(null)
  api.createTable.mockRejectedValue(new Error('测试结束'))
  await mount()
  const buttons = root.querySelectorAll('.motion-choice button')
  const squid = root.querySelector('.squid-toggle input')
  expect(buttons[0].getAttribute('aria-pressed')).toBe('true')
  const autoClose = root.querySelector('.auto-close-toggle input')
  const twice = root.querySelector('.run-twice-toggle input')
  const seven = root.querySelector('.seven-toggle input')
  expect(seven.checked).toBe(false)
  if (enabled) seven.click()
  expect(twice.checked).toBe(true)
  expect(autoClose.checked).toBe(true)
  expect(squid.checked).toBe(true)
  if (!enabled) {
    buttons[1].click()
    squid.click()
    autoClose.click()
    twice.click()
    await settle()
  }
  expect(buttons[enabled ? 0 : 1].getAttribute('aria-pressed')).toBe('true')
  root.querySelector('.create-submit').click()
  await settle()
  expect(api.createTable).toHaveBeenCalledWith(expect.objectContaining({
    bombPot: null, sevenTwoBB: enabled ? 2 : 0, runTwice: enabled, autoClose: enabled, enhancedAnimations: enabled, squidGame: enabled, squidMarkerCount: enabled ? 6 : null,
    squidPenaltyBigBlinds: enabled ? 2 : null
  }))
})

it('shows the price of 72 and lets a player decline before joining', async () => {
  api.listTables.mockResolvedValue([{ ...rules, id:'one', name:'好友桌', phase:'WAITING',
    playerCount:1, maxPlayers:6, sevenTwoBB:3 }])
  const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
  try {
    await mount()
    expect(root.querySelector('.seven-tag').textContent).toContain('3 BB')
    root.querySelector('.table-row button').click()
    await settle()
    expect(confirm).toHaveBeenCalledWith(expect.stringContaining('3 BB（60）'))
    expect(api.createAccount).not.toHaveBeenCalled()
  } finally { confirm.mockRestore() }
})

it('defaults hand equity on in both AI modes and remembers the device preference', async () => {
  await mount()
  const toggle = () => root.querySelector('.equity-toggle input')
  expect(toggle()).toBeNull()
  root.querySelector('.create-mode button:last-child').click()
  await settle()
  expect(toggle().checked).toBe(true)
  root.querySelector('.tournament-choice').click()
  await settle()
  expect(toggle().checked).toBe(true)
  toggle().click()
  await settle()
  app.unmount()
  await mount()
  root.querySelector('.create-mode button:last-child').click()
  await settle()
  expect(toggle().checked).toBe(false)
})

it('keeps bomb pots off by default, configurable in cash games and unavailable for tournaments', async () => {
  api.createAccount.mockResolvedValue({ accountId:'a', accountToken:'t', profile:{ nickname:'测试玩家', chips:10000 } })
  api.activeAccountSeat.mockResolvedValue(null)
  api.createTable.mockRejectedValue(new Error('测试结束'))
  await mount()
  const toggle = () => root.querySelector('.bomb-toggle input')
  expect(toggle().checked).toBe(false)
  toggle().click()
  await settle()
  const [frequency, amount] = root.querySelectorAll('.bomb-option select')
  expect([frequency.value,amount.value]).toEqual(['10','5'])
  frequency.value = '1'
  frequency.dispatchEvent(new Event('change'))
  amount.value = '3'
  amount.dispatchEvent(new Event('change'))
  root.querySelector('.create-submit').click()
  await settle()
  expect(api.createTable).toHaveBeenCalledWith(expect.objectContaining({ bombPot:{ interval:1, blinds:3 } }))
  root.querySelector('.create-mode button:last-child').click()
  await settle()
  expect(toggle()).toBeTruthy()
  root.querySelector('.tournament-choice').click()
  await settle()
  expect(toggle()).toBeNull()
})

it('discloses bomb stakes before a friend joins and combines them with the 72 notice', async () => {
  api.listTables.mockResolvedValue([{ ...rules, id:'one', name:'好友桌', phase:'WAITING', playerCount:1,
    maxPlayers:6, sevenTwoBB:2, bombPot:{ interval:5, blinds:3 } }])
  const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
  try {
    await mount()
    expect(root.querySelector('.table-row').textContent).toContain('每 5 手')
    root.querySelector('.table-row button').click()
    await settle()
    expect(confirm).toHaveBeenCalledTimes(1)
    expect(confirm.mock.calls[0][0]).toContain('3 BB（60）')
    expect(confirm.mock.calls[0][0]).toContain('72')
    expect(api.createAccount).not.toHaveBeenCalled()
  } finally { confirm.mockRestore() }
})
