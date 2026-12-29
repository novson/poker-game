import { expect, it } from 'vitest'
import { bombLabel, buyInState, defaultSessionBuyIn, tableAvailability } from './lobby'

const rules = { minBuyIn: 1000, maxBuyIn: 4000, totalChips: 10000 }

it('limits the session buy-in to the actual account balance', () => {
  expect(buyInState(rules, 2000, 1500)).toMatchObject({ maximum: 1500, valid: false })
  expect(buyInState(rules, 1500, 1500).valid).toBe(true)
  expect(buyInState(rules, 1000, 900).message).toContain('余额不足')
})

it('accepts integer session buy-ins above the table max stack, up to the balance', () => {
  expect(buyInState(rules, 1001).valid).toBe(true)
  // 比赛带入可以高于最高带入：多出来的留在比赛备用，不是上桌金额
  expect(buyInState(rules, 8000).valid).toBe(true)
  for (const amount of ['', NaN, Infinity, 1000.5, 999, 10001]) {
    expect(buyInState(rules, amount).valid).toBe(false)
  }
})

it('defaults the session buy-in to the smaller of the table default and the balance', () => {
  expect(defaultSessionBuyIn(rules)).toBe(10000)
  expect(defaultSessionBuyIn(rules, 3000)).toBe(3000)
  expect(defaultSessionBuyIn({ ...rules, totalChips: 5000 }, 50000)).toBe(5000)
})

it('explains table availability without hiding occupied tables', () => {
  expect(tableAvailability({ phase: 'WAITING', playerCount: 6, maxPlayers: 6 }).label).toBe('已满座')
  expect(tableAvailability({ phase: 'FLOP', playerCount: 6, maxPlayers: 6 }).label).toBe('已满座')
  expect(tableAvailability({ phase: 'SHOWDOWN', playerCount: 2, maxPlayers: 6 }).available).toBe(true)
})

it('lets a player take a free seat while a hand is running', () => {
  for (const phase of ['PRE_FLOP', 'FLOP', 'TURN', 'RIVER']) {
    const state = tableAvailability({ phase, playerCount: 3, maxPlayers: 6 })
    expect(state.available).toBe(true)
    expect(state.label).toBe('入座（下一局）')
  }
  // 两手之间仍显示常规入座
  expect(tableAvailability({ phase: 'WAITING', playerCount: 2, maxPlayers: 6 }).label).toBe('入座')
})

it('shows the next scheduled hand, including every-hand and results', () => {
  expect(bombLabel({})).toBe('')
  const t = { bombPot:{ interval:10, blinds:5 }, handNumber:0, phase:'WAITING' }
  expect(bombLabel(t)).toBe('第 10 手炸弹')
  t.handNumber = 9
  expect(bombLabel(t)).toBe('下手炸弹')
  Object.assign(t, { handNumber:10, bombHand:true, phase:'FLOP' })
  expect(bombLabel(t)).toBe('炸弹 · 5 BB')
  t.phase = 'SHOWDOWN'
  expect(bombLabel(t)).toBe('第 20 手炸弹')
  t.bombPot.interval = 1
  expect(bombLabel(t)).toBe('下手炸弹')
})
