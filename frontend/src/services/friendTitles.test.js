import { describe, expect, it } from 'vitest'
import { friendTitles } from './friendTitles.js'

const player = (id, honors) => ({ id, nickname: id, honors })
const table = (...players) => ({ players, bigBlind: 20, privateTable: false })

describe('朋友局趣味称号', () => {
  it('respects thresholds and leaves missing counters, AI and tournaments alone', () => {
    const t = table(player('甲'), player('乙', { allIns: 2, steals: 1, squids: 1, bestGain: 199 }))
    expect(friendTitles(t)).toEqual([])
    t.players[0].honors = { rivers: 1 }
    expect(friendTitles({ ...t, privateTable: true })).toEqual([])
    expect(friendTitles({ ...t, tournament: {} })).toEqual([])
  })

  it('shares leads, allows multiple titles and reassigns after a lead change', () => {
    const a = player('甲', { rivers: 1, steals: 2, bombs: 1, sevenTwos: 1, bestGain: 200 })
    const b = player('乙', { rivers: 1, steals: 3, allIns: 3, squids: 2 })
    const awards = friendTitles(table(a, b))
    expect(awards.map(x => x.name)).toEqual(['河牌之王', '72大师', '炸弹专家', '偷鸡大师', '全押狂魔', '鱿鱼专业户', '一手暴富'])
    expect(awards[0].leaders).toEqual([a, b])
    expect(awards[3].leaders).toEqual([b])
    expect(awards[6].value).toBe(200)
    a.honors.rivers++
    expect(friendTitles(table(a, b))[0].leaders).toEqual([a])
    expect(friendTitles(table(a))[3].leaders).toEqual([a])
  })
})
