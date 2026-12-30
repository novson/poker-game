// @vitest-environment jsdom
import { createApp, ref, nextTick } from 'vue'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useRiver, comebackWinner } from './river'

const board = ['2♥','6♠','9♣','J♦','K♠']
function snapshot(count) {
  const end = count === 5
  return { id: 't', handNumber: 1, bigBlind: 10, enhancedAnimations: true, phase: end ? 'SHOWDOWN' : 'TURN',
    communityCards: board.slice(0,count), pot: end ? 0 : 40, lastHand: end ? { handNumber: 1, pot: 500 } : null,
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
  live.value = { ...snapshot(5), phase: 'RIVER', pot: 400 }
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
  live.value = { ...snapshot(5), phase:'RIVER', pot:400, actionDeadline:Date.now()+3000 }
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

function allIn(from = 0) {
  const end = snapshot(5)
  end.players[1].status = 'ALL_IN'
  return { ...end, lastHand:{ handNumber:1, pot:500, contenders:['a','b'], runoutFrom:from,
    awards:[{ pool:0, playerId:'a', amount:500 }] } }
}
it('plays only exposed contenders and keeps the payouts hidden through the river flip', async () => {
  live.value = snapshot(0)
  await nextTick()
  live.value = allIn()
  await nextTick()
  for (const [count, total] of [[0,4000],[3,990],[4,44]]) {
    const shown = river.display.value
    expect(shown.communityCards).toHaveLength(count)
    expect(shown.duel.total).toBe(total)
    expect(shown.players[1].cards).toEqual(['J♠','T♠'])
    expect(shown.lastHand).toBeNull()
    expect(shown.players.every(p => !p.winner)).toBe(true)
    await vi.advanceTimersByTimeAsync(1050)
  }
  await vi.advanceTimersByTimeAsync(300)
  expect(river.step.value).toBe('face')
  expect(river.display.value.lastHand).toBeNull()
  await vi.advanceTimersByTimeAsync(500)
  expect(river.display.value.duel).toBeUndefined()
  expect(river.display.value.lastHand.awards[0].amount).toBe(500)
})

it('starts at the server street and never restarts on updates, skip or the next hand', async () => {
  live.value = snapshot(0)
  await nextTick()
  live.value = allIn(3)
  await nextTick()
  expect(river.display.value.duel.total).toBe(990)
  await vi.advanceTimersByTimeAsync(800)
  live.value = { ...allIn(3), version:10 }
  await vi.advanceTimersByTimeAsync(300)
  expect(river.display.value.duel.total).toBe(44)
  river.finish()
  expect(river.display.value.version).toBe(10)
  live.value = { ...allIn(3), version:11 }
  await nextTick()
  expect(river.step.value).toBe('')
  live.value = { ...snapshot(0),handNumber:2 }
  await vi.advanceTimersByTimeAsync(5000)
  expect(river.comeback.value).toBeNull()
  expect(river.display.value.handNumber).toBe(2)
})

it('clears an active duel on disconnect and ignores returned chips when finding the main winner', async () => {
  const t = allIn(4)
  t.players[1].winner = true
  t.lastHand.awards.push({ playerId:'b', pool:1, amount:100, refund:true })
  live.value = t
  await nextTick()
  expect(river.display.value.duel.total).toBe(44)
  online.value = false
  await nextTick()
  expect(river.display.value.duel).toBeUndefined()
  expect(river.display.value.players[1].winner).toBe(false)
  expect(comebackWinner(t)).toBe('a')
  expect(t.players[1].winner).toBe(true)
})

it('skips folded-hand reveals, restores the final-table river and cancels it on pause', async () => {
  live.value = { ...snapshot(5), tournament:{ fastForward:true } }
  await nextTick()
  expect(river.step.value).toBe('')
  expect(river.display.value.phase).toBe('SHOWDOWN')
  live.value = { ...snapshot(4), handNumber:2, tournament:{ field:{finalTable:true} } }
  await nextTick()
  live.value = { ...snapshot(5), handNumber:2, lastHand:{ handNumber:2, pot:500 }, tournament:{ fastForward:false, field:{finalTable:true} } }
  await nextTick()
  expect(river.step.value).toBe('cover')
  live.value = { ...live.value, tournament:{ paused:true } }
  await nextTick()
  expect(river.step.value).toBe('')
  expect(river.display.value.tournament.paused).toBe(true)
})

it('reveals two boards in order, excluding the first river from the second equity calculation', async () => {
  const end = allIn(4)
  end.lastHand.boards = [board, [...board.slice(0,4),'2♣']]
  end.lastHand.awards = [{ pool:0, run:1, playerId:'a', amount:250 }, { pool:0, run:2, playerId:'b', amount:250 }]
  live.value = { ...snapshot(4), runVote:{ canVote:true } }
  await nextTick()
  live.value = end
  await nextTick()
  expect(river.display.value.runVote).toBeNull()
  expect(river.display.value.runBoards.map(b => b.length)).toEqual([4,4])
  expect(river.display.value.duel.total).toBe(44)
  expect(river.display.value.runAwards).toEqual([])
  await vi.advanceTimersByTimeAsync(2250)
  expect(river.display.value.runBoards.map(b => b.length)).toEqual([5,4])
  expect(river.display.value.duel.total).toBe(43)
  expect(river.display.value.runAwards).toEqual([end.lastHand.awards[0]])
  expect(river.display.value.lastHand).toBeNull()
  await vi.advanceTimersByTimeAsync(2250)
  expect(river.display.value.lastHand.boards).toEqual(end.lastHand.boards)
  expect(river.comeback.value).toBeNull()
})

it.each([['RIVER', 399, ''], ['RIVER', 400, 'cover'], ['SHOWDOWN', 399, ''], ['SHOWDOWN', 400, 'cover']])(
  'uses the current hand pot at %s with %i chips for the 40 BB cutoff', async (phase, pot, expected) => {
    const end = allIn(4)
    end.phase = phase
    if (phase === 'SHOWDOWN') {
      end.lastHand.pot = pot
      end.lastHand.awards[0].amount = pot
    } else {
      end.pot = pot
      end.lastHand = { handNumber: 0, pot: 900 }
    }
    live.value = end
    await nextTick()
    expect(river.step.value).toBe(expected)
    if (!expected) expect(river.display.value.communityCards).toEqual(board)
  }
)

it('leaves time for settlement when the showdown arrives late', async () => {
  live.value = { ...allIn(4), showdownHoldUntil:Date.now()+900 }
  await nextTick()
  expect(river.step.value).toBe('')
})
it('drops odds when a refreshed snapshot loses an exposed hand', async () => {
  live.value = allIn(4)
  await nextTick()
  const next = allIn(4)
  next.players[1].cards = ['??','??']
  live.value = next
  await nextTick()
  expect(river.display.value.duel).toBeUndefined()
})

it.each([399,400])('counts contested side pots but never uncalled returns (%i)', async pot => {
  const end = allIn(4)
  end.lastHand.pot = pot + 200
  end.lastHand.awards = [
    { pool:0, playerId:'a', amount:300 },
    { pool:1, playerId:'b', amount:pot-300 },
    { pool:2, playerId:'b', amount:200, refund:true }
  ]
  live.value = end
  await nextTick()
  if (pot < 400) expect(river.step.value).toBe('')
  else {
    expect(river.display.value.pot).toBe(400)
    expect(river.display.value.duel.rows).toHaveLength(2)
    river.finish()
    expect(river.display.value.lastHand.pot).toBe(600)
  }
})

it('reveals the river result only after the face turns and before server payouts', async () => {
  live.value = allIn(4)
  await nextTick()
  const row = () => river.display.value.duel.rows[0]
  expect(row().outs).toContain('K♠')
  expect(river.display.value.communityCards).toHaveLength(4)
  await vi.advanceTimersByTimeAsync(1299)
  expect(row().percent).toBeLessThan(100)
  await vi.advanceTimersByTimeAsync(200)
  expect(row()).toMatchObject({ percent:100, comeback:true })
  expect(river.display.value.lastHand).toBeNull()
})

it.each([{ runVote:{} }, { actionDeadline:Date.now()+30000 }, { phase:'RIVER' }])(
  'never shows a duel with a live decision %j', async patch => {
    live.value = { ...allIn(4), ...patch }
    await nextTick()
    expect(river.display.value.duel).toBeFalsy()
  }
)

it('does not guess the matched pot if a runout lacks its awards', async () => {
  const end = allIn(4)
  end.lastHand.awards = []
  live.value = end
  await nextTick()
  expect(river.step.value).toBe('')
})

it('holds back turn percentages until all cards from a missed street have flipped', async () => {
  live.value = snapshot(0)
  await nextTick()
  live.value = allIn(4)
  await vi.advanceTimersByTimeAsync(500)
  expect(river.display.value.revealingOdds).toBe(true)
  await vi.advanceTimersByTimeAsync(100)
  expect(river.display.value.revealingOdds).toBe(false)
})
