// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createApp, h } from 'vue'
import App from './App.vue'
import { api } from './services/api'
import { watchTable } from './services/socket'

vi.mock('./services/api', () => ({ api: {
  createTable: vi.fn(), settings: vi.fn(), listTables: vi.fn(), accountProfile: vi.fn(), activeAccountSeat: vi.fn(),
  reconnect: vi.fn(), getTable: vi.fn(), advice: vi.fn(), start: vi.fn(), leave: vi.fn()
} }))
vi.mock('./services/socket', () => ({ watchTable: vi.fn(() => () => {}) }))
vi.mock('./components/PokerRoom.vue', () => ({ default: {
  emits: ['start', 'settle-leave'],
  setup(_, { emit }) { return () => h('div', { 'data-testid': 'room' }, [
    h('button', { onClick: () => emit('start') }, '测试开局'),
    h('button', { onClick: () => emit('settle-leave') }, '测试离桌')
  ]) }
} }))

let app, root
const table = { id: 'a', version: 1, phase: 'WAITING', name: '测试牌桌', players: [{ id: 'p' }] }
const settle = () => new Promise(resolve => setTimeout(resolve, 0))

beforeEach(async () => {
  vi.clearAllMocks()
  localStorage.clear()
  localStorage.setItem('poker.session', JSON.stringify({ tableId: 'a', playerId: 'p', reconnectToken: 't', autoResume: true }))
  api.settings.mockResolvedValue({ minBuyIn: 1000, maxBuyIn: 4000, defaultBuyIn: 2000, bigBlind: 20 })
  api.listTables.mockResolvedValue([])
  api.reconnect.mockResolvedValue({ reconnectToken: 't', table })
  api.getTable.mockResolvedValue(table)
  root = document.createElement('div')
  document.body.append(root)
  app = createApp(App)
  app.mount(root)
  await settle()
})

afterEach(() => { app.unmount(); root.remove(); localStorage.clear() })

it('shows a failed action in a global alert while the room is open', async () => {
  api.start.mockRejectedValue(new Error('至少需要两名还有筹码的玩家'))
  root.querySelector('[data-testid="room"] button').click()
  await settle()
  expect(root.querySelector('[data-testid="room"]')).not.toBeNull()
  expect(root.querySelector('[role="alert"]').textContent).toContain('至少需要两名还有筹码的玩家')
})

it('clears the saved seat and returns to the lobby after settled departure', async () => {
  api.leave.mockResolvedValue({ pending: false, table: null })
  root.querySelectorAll('[data-testid="room"] button')[1].click()
  await settle()
  expect(root.querySelector('[data-testid="room"]')).toBeNull()
  expect(localStorage.getItem('poker.session')).toBeNull()
  expect(root.querySelector('[role="status"]').textContent).toContain('已结算离桌')
})

it('requests advice only on the human turn and skips duplicate AI updates', async () => {
  const change = watchTable.mock.calls[0][1]
  const training = { ...table, phase: 'FLOP', privateTable: true, version: 2,
    players: [{ id: 'p' }, { id: 'ai', ai: true, currentTurn: true }] }
  api.getTable.mockResolvedValue(training)
  change(2)
  await settle()
  expect(api.advice).not.toHaveBeenCalled()
  api.getTable.mockClear()
  change(2)
  expect(api.getTable).not.toHaveBeenCalled()
  api.getTable.mockResolvedValue({ ...training, version: 3, players: [{ id: 'p', currentTurn: true }] })
  change(3)
  await settle()
  change()
  await settle()
  expect(api.advice).toHaveBeenCalledTimes(1)
})

it('requires fresh data after reconnecting even if a fallback poll succeeded', async () => {
  const [, change, status] = watchTable.mock.calls[0]
  const room = () => root.querySelector('[data-testid="room"]')
  status(false)
  change()
  await settle()
  status(true)
  await settle()
  expect(room().getAttribute('connected')).toBe('false')
  change()
  await settle()
  expect(room().getAttribute('connected')).toBe('true')
  window.dispatchEvent(new Event('online'))
  await settle()
  expect(room().getAttribute('connected')).toBe('true')
})

async function createAiFromLobby(previous, accept = true, mode = ".create-mode button:last-child", format, aiChips = 5000) {
  app.unmount()
  localStorage.clear()
  localStorage.setItem('poker.account', JSON.stringify({ accountId: 'account', accountToken: 'key' }))
  const profile = { nickname: 'Alice', chips: 5000, aiChips }
  api.accountProfile.mockResolvedValue(profile)
  api.settings.mockResolvedValue({ totalChips: 5000, minBuyIn: 1000, maxBuyIn: 4000, defaultBuyIn: 1000 })
  api.activeAccountSeat.mockResolvedValue(previous && { table: previous, playerId: 'p', reconnectToken: 't' })
  api.leave.mockResolvedValue({ pending: false, table: null })
  api.createTable.mockResolvedValue({ table: { ...table, id: 'ai', privateTable: true }, playerId: 'p', reconnectToken: 'u' })
  app = createApp(App)
  app.mount(root)
  await settle()
  root.querySelector(mode).click()
  await settle()
  if (format) {
    const select = root.querySelector('option[value="MAIN_900"]').parentElement
    select.value = format
    select.dispatchEvent(new Event('change'))
    await settle()
    expect(root.querySelector('.field-intro').textContent).toContain('弃牌快进')
  }
  const confirm = vi.spyOn(window, 'confirm').mockReturnValue(accept)
  try {
    root.querySelector('.create-submit').click()
    await settle()
  } finally { confirm.mockRestore() }
}

it('creates a private table with opponents after confirming departure from a solo waiting seat', async () => {
  await createAiFromLobby(table)
  expect(api.leave).toHaveBeenCalledWith('a', 'p', 't')
  expect(api.createTable).toHaveBeenCalledWith(expect.objectContaining({ privateTable: true, aiPlayers: 5 }))
  expect(api.leave.mock.invocationCallOrder[0]).toBeLessThan(api.createTable.mock.invocationCallOrder[0])
})

it('keeps the previous seat when switching to AI is cancelled', async () => {
  await createAiFromLobby(table, false)
  expect(api.leave).not.toHaveBeenCalled()
  expect(api.createTable).not.toHaveBeenCalled()
  expect(root.querySelector('.resume-banner')).not.toBeNull()
})

it('does not leave if another player joined during confirmation', async () => {
  api.getTable.mockResolvedValue({ ...table, version: 2, players: [{ id: 'p' }, { id: 'friend' }] })
  await createAiFromLobby(table)
  expect(api.leave).not.toHaveBeenCalled()
  expect(api.createTable).not.toHaveBeenCalled()
  expect(root.querySelector('[role="alert"]').textContent).toContain('状态已变化')
})

it('protects an ongoing game and explains why the previous seat was restored', async () => {
  await createAiFromLobby({ ...table, phase: 'FLOP', players: [{ id: 'p' }, { id: 'friend' }] })
  expect(api.leave).not.toHaveBeenCalled()
  expect(api.createTable).not.toHaveBeenCalled()
  expect(root.querySelector('[role="status"]').textContent).toContain('已返回原桌')
})

it('creates the requested AI seats directly when there is no older seat', async () => {
  await createAiFromLobby(null)
  expect(api.leave).not.toHaveBeenCalled()
  expect(api.createTable).toHaveBeenCalledWith(expect.objectContaining({ privateTable: true, aiPlayers: 5 }))
})

it('creates a full nine-handed main event with disclosed wallet fee and no training tips', async () => {
  await createAiFromLobby(null, true, '.tournament-choice')
  expect(api.createTable).toHaveBeenCalledWith(expect.objectContaining({
    maxPlayers: 9, aiPlayers: 8, tournament: 'MAIN', buyIn: undefined, tournamentEntryFee: 1000,
    privateTable: true, squidGame: false, aiProfile: { level: 'STANDARD', style: 'MIXED' }
  }))
  const change = watchTable.mock.calls.at(-1)[1]
  api.getTable.mockResolvedValue({ ...table, id: 'ai', privateTable: true, tournament: { format: 'MAIN' },
    phase: 'PRE_FLOP', version: 9, players: [{ id: 'p', currentTurn: true }] })
  change(9)
  await settle()
  expect(api.advice).not.toHaveBeenCalled()
})

it('sends nine local seats and eight local AI for the 900-player field', async () => {
  await createAiFromLobby(null, true, '.tournament-choice', 'MAIN_900')
  expect(api.createTable).toHaveBeenCalledWith(expect.objectContaining({
    tournament:'MAIN_900', maxPlayers:9, aiPlayers:8, privateTable:true, buyIn:undefined, tournamentEntryFee:1000, squidGame:false
  }))
})

it('uses separate AI balance for race affordability and fee preview', async () => {
  await createAiFromLobby(null, true, '.tournament-choice', undefined, 999)
  expect(root.querySelector('.race-fee').textContent).toContain('报名费 1000 AI 金币')
  expect(root.querySelector('.race-fee').textContent).toContain('余额 999')
  expect(root.querySelector('.create-submit').disabled).toBe(true)
  expect(root.querySelector('.account-link').textContent).toContain('朋友 5000 · AI 999')
  expect(api.createTable).not.toHaveBeenCalled()
  root.querySelector('.create-mode button:first-child').click()
  await settle()
  expect(root.querySelector('#create-buy-in-help').textContent).toContain('朋友局金币 5000')
  expect(root.querySelector('.create-submit').disabled).toBe(false)
})
