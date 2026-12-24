// @vitest-environment jsdom
import { createApp, ref, nextTick } from 'vue'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useRiver, comebackWinner } from './river'

const board = ['2♥','6♠','9♣','J♦','K♠']
function snapshot(count) {
  const end = count === 5
  return { id: 't', handNumber: 1, enhancedAnimations: true, phase: end ? 'SHOWDOWN' : 'TURN',
    communityCards: board.slice(0,count), pot: end ? 0 : 40, lastHand: end ? { pot: 500 } : null,
    players: [{ id:'a', cards:['K♥','Q♥'], chips:end ? 500 : 230, winner:end },
      { id:'b', cards:end ? ['J♠','T♠'] : ['??','??'], chips:end ? 0 : 230, winner:false }] }
}
let app, live, online, river
beforeEach(() => {
  vi.useFakeTimers()
  live = ref(snapshot(4))
  online = ref(true)
  app = createApp({ setup() { river = useRiver(live, online); return () => null } })
  app.mount(document.createElement('div'))
})
afterEach(() => { app.unmount(); vi.useRealTimers() })

it('keeps all-in results out of the view until after the fifth card lands', async () => {
  live.value = snapshot(0)
  live.value.players[1].handBet = 20
  await nextTick()
  live.value = snapshot(5)
  await nextTick()
  live.value.players[1].handBet = 250
  expect(river.display.value.players[1]).toMatchObject({ chips: 0, status: 'ALL_IN' })
  for (let i = 1; i <= 4; i++) {
    expect(river.display.value.communityCards).toHaveLength(i)
    await vi.advanceTimersByTimeAsync(240)
  }
  await vi.advanceTimersByTimeAsync(500)
  expect(river.step.value).toBe('cover')
  expect(river.display.value.lastHand).toBeNull()
  expect(river.display.value.pot).toBe(500)
  expect(river.display.value.players[1].cards).toEqual(['??','??'])
  live.value = { ...snapshot(5), version: 7 }
  await vi.advanceTimersByTimeAsync(1000)
  expect(river.step.value).toBe('face')
  expect(river.display.value.players[0].winner).toBe(false)
  await vi.advanceTimersByTimeAsync(420)
  expect(river.display.value.version).toBe(7)
  expect(river.comeback.value).toBe('a')
})
it('can skip without replaying on duplicate snapshots', async () => {
  live.value = { ...snapshot(5), phase: 'RIVER' }
  await nextTick()
  expect(river.step.value).toBe('cover')
  river.finish()
  live.value = snapshot(5)
  await nextTick()
  expect(river.step.value).toBe('')
  expect(river.comeback.value).toBe('a')
})
it('clears pending timers on disconnect and never replays after reconnect', async () => {
  live.value = snapshot(5)
  await nextTick()
  online.value = false
  await nextTick()
  online.value = true
  await vi.advanceTimersByTimeAsync(3500)
  expect(river.step.value).toBe('')
  expect(river.comeback.value).toBeNull()
})
it('bypasses classic tables and short action deadlines', async () => {
  live.value = { ...snapshot(5), enhancedAnimations:false }
  await nextTick()
  expect(river.step.value).toBe('')
  live.value = snapshot(4)
  await nextTick()
  live.value = { ...snapshot(5), phase:'RIVER', actionDeadline:Date.now()+3000 }
  await nextTick()
  expect(river.step.value).toBe('')
})
it('does not claim a reversal on a tie, a folded hand or concealed cards', () => {
  for (const change of [{ winner:true }, { status:'FOLDED' }, { cards:['??','??'] }, { cards:['K♦','Q♣'] }]) {
    const t = snapshot(5)
    Object.assign(t.players[1], change)
    expect(comebackWinner(t)).toBeNull()
  }
})
