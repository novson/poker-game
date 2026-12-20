import { expect, it } from 'vitest'
import { handTrend } from './trend'

const records = (...amounts) => amounts.map(netChips => ({ netChips }))

it('uses the newest matching hands in chronological order without mutating history', () => {
  const history = records(10, -35, 20, 400)
  const trend = handTrend(history, 3)
  expect(trend.points.map(p => p.total)).toEqual([0, 20, -15, -5])
  expect(trend.average).toBe(-1.7)
  expect(trend.drawdown).toBe(35)
  expect(history[0].netChips).toBe(10)
})

it('includes the opening baseline and handles flat or empty history', () => {
  expect(handTrend(records(-10, -20), 20).drawdown).toBe(30)
  expect(handTrend(records(0), 20).points.map(p => p.y)).toEqual([50, 50])
  expect(handTrend([], 20).points).toEqual([{ total: 0, x: 0, y: 50 }])
})
