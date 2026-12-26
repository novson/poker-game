// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createApp, h, nextTick, reactive } from 'vue'
import TableSocial from './TableSocial.vue'
import { botResponse, publicRound } from '../services/social'

let app, vm, root, table, react, send, settings
const event = { tableId: 't', playerId: 'me', type: 'EMOTE', emoteId: 'gift-beer', targetPlayerId: 'bot' }
beforeEach(() => {
  vi.useFakeTimers()
  root = document.createElement('div')
  const stage = document.createElement('div')
  stage.innerHTML = '<div data-avatar="me"></div><div data-avatar="bot"></div>'
  table = reactive({ id: 't', handNumber: 1, privateTable: true, phase: 'FLOP',
    players: [{ id: 'me' }, { id: 'bot', ai: true, nickname: 'AI·梅花' }] })
  react = vi.fn()
  send = vi.fn()
  settings = reactive({ muted: false, connected: true })
  app = createApp({ render: () => h(TableSocial, { ...settings, ref: 'social', table, stage,
    playerId: 'me', onReact: react, onSend: send }) })
  vm = app.mount(root).$refs.social
})
afterEach(() => {
  app.unmount()
  vi.useRealTimers()
})

it('targets the selected seat and throttles another click', async () => {
  vm.open('bot')
  await nextTick()
  const button = root.querySelector('[data-item="gift-beer"]')
  button.click()
  button.click()
  expect(send).toHaveBeenCalledExactlyOnceWith('gift-beer', 'bot')
})
it('shows separate faces in the same tick and ignores other tables and unknown seats', () => {
  const face = { ...event, emoteId: 'face-laugh' }
  vm.receive({ ...face, tableId: 'other' })
  vm.receive({ ...face, playerId: 'absent' })
  vm.receive(face)
  vm.receive({ ...face, playerId: 'bot' })
  expect(react.mock.calls.map(([id]) => id)).toEqual(['me', 'bot'])
})
it('lands on the recipient then sends a toast back to the sender', async () => {
  vm.receive(event)
  await vi.advanceTimersByTimeAsync(2710)
  expect(react.mock.calls.filter(([, r]) => r).map(([id, r]) => [id, r.kind]))
    .toEqual([['bot', 'beer'], ['bot', 'salute'], ['me', 'beer']])
})
it('does not carry delayed replies across hands', async () => {
  vm.receive(event)
  await vi.advanceTimersByTimeAsync(700)
  table.handNumber++
  await vi.advanceTimersByTimeAsync(3000)
  expect(react.mock.calls.filter(([, r]) => r)).toHaveLength(1)
})
it('awards a crown on the third consecutive win only', async () => {
  for (let hand = 1; hand <= 3; hand++) {
    table.handNumber = hand
    table.phase = 'RIVER'
    await nextTick()
    table.players[0].winner = true
    table.phase = 'SHOWDOWN'
    await nextTick()
    await vi.advanceTimersByTimeAsync(600)
    expect(react.mock.calls.some(([id, r]) => id === 'me' && r?.kind === 'crown')).toBe(hand === 3)
  }
})
it('keeps private cards out of reactions and varies counter throws by personality', () => {
  const before = publicRound(table, 'me')
  table.players[1].cards = ['Ah', 'As']
  table.players[0].cards = ['Kd', 'Kh']
  expect(publicRound(table, 'me')).toEqual(before)
  expect(botResponse(table.players[1], 'egg', .5).reply).toBe('fish')
  expect(botResponse({ nickname: 'AI·阿福' }, 'egg', .5).reply).toBeNull()
})

it.each([{ muted: true }, { connected: false }])('cancels flights and blocks new events with %o', async change => {
  vm.receive(event)
  await nextTick()
  expect(root.querySelector('.gift-flight')).toBeTruthy()
  Object.assign(settings, change)
  await nextTick()
  expect(root.querySelector('.gift-flight')).toBeNull()
  vm.receive(event)
  await vi.advanceTimersByTimeAsync(3000)
  expect(react).not.toHaveBeenCalled()
})

it.each(['mirror', 'shield'])('consumes a %s once, without changing the game', async defense => {
  table.privateTable = false
  vm.receive({ ...event, emoteId: 'gift-' + defense })
  vm.receive({ ...event, emoteId: 'gift-freeze' })
  await vi.advanceTimersByTimeAsync(1300)
  const hits = () => react.mock.calls.filter(([, r]) => r?.kind === 'freeze').map(([id]) => id)
  expect(hits()).toEqual(defense === 'mirror' ? ['me'] : [])
  vm.receive({ ...event, emoteId: 'gift-freeze' })
  await vi.advanceTimersByTimeAsync(600)
  expect(hits().at(-1)).toBe('bot')
  expect(table.phase).toBe('FLOP')
})

it('expires a shield at the next deal', async () => {
  vm.receive({ ...event, emoteId: 'gift-shield' })
  table.handNumber++
  await nextTick()
  vm.receive({ ...event, emoteId: 'gift-cloud' })
  await vi.advanceTimersByTimeAsync(600)
  expect(react.mock.calls.some(([id, r]) => id === 'bot' && r?.kind === 'cloud')).toBe(true)
})
