// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, h } from 'vue'
import PokerRoom from './PokerRoom.vue'

/**
 * 摊牌时赢家的成牌牌高亮、其余牌变暗。
 * 变暗是「层次」不是「藏起来」：CSS 里 .playing-card.muted 原本 opacity .27 + brightness .68，
 * 叠在深绿桌面上几乎读不出点数，放大四倍才认得清。现在调到 .5 / brightness .92，
 * 保留层次但看得见牌面——这里锁定 muted/highlighted 的归属，别退回「全暗」。
 */
function seat(id, nickname, chips, extra = {}) {
  return { id, nickname, chips, reserveChips: 0, streetBet: 0, handBet: 0, cards: [],
    status: 'ACTIVE', seat: 0, leaving: false, ai: false, winner: false, bestCards: [],
    ...extra }
}

function tableWith(players, extra = {}) {
  return { id: 't1', version: 5, name: '摊牌桌', phase: 'SHOWDOWN', handNumber: 2,
    pot: 120, currentBet: 20, minRaise: 20, communityCards: ['Qs', 'Ah', 'Qd', 'Jc', '3s'],
    message: 'Alice 以三条 Q 赢得主池 120',
    minBuyIn: 1000, maxBuyIn: 4000, defaultBuyIn: 2000, smallBlind: 10, bigBlind: 20,
    totalChips: 10000, maxPlayers: 6, privateTable: false, actionTimeSeconds: 25,
    actionDeadline: 0, showdownHoldUntil: 0, canShowCards: false, isOwner: true,
    canSettle: false, settlementOpen: false, settlement: null, players, ...extra }
}

let app, root

function mountRoom(table, playerId = 'bob') {
  root = document.createElement('div')
  document.body.append(root)
  app = createApp({
    render: () => h(PokerRoom, {
      table, playerId, busy: false, connected: true, refreshing: false
    })
  })
  app.mount(root)
}

const nextTick = () => new Promise(resolve => setTimeout(resolve, 0))

beforeEach(() => {
  vi.stubGlobal('ResizeObserver', class { observe() {} disconnect() {} })
})

afterEach(() => {
  app?.unmount()
  root?.remove()
  localStorage.clear()
  vi.unstubAllGlobals()
})

describe('摊牌时的卡牌层次', () => {
  it('highlights the winner’s best cards and mutes the rest', async () => {
    mountRoom(tableWith([
      seat('alice', 'Alice', 2600, {
        winner: true, bestCards: ['Qs', 'Qd', 'Ah', 'Jc', '3s'], cards: ['Qh', 'Ks'] }),
      seat('bob', 'Bob', 1400, { cards: ['5c', '3c'] })
    ]))
    await nextTick()

    const cards = [...root.querySelectorAll('.playing-card')]
    expect(cards.length).toBeGreaterThan(0)
    // 赢家的成牌牌高亮
    expect(root.querySelectorAll('.playing-card.highlighted').length).toBeGreaterThan(0)
    // 对手的牌是 muted（变暗但不是隐藏）
    expect(root.querySelectorAll('.playing-card.muted').length).toBeGreaterThan(0)
    // muted 的牌仍然显示点数，不是牌背
    const muted = root.querySelector('.playing-card.muted')
    expect(muted.classList.contains('hidden')).toBe(false)
    expect(muted.querySelector('.rank').textContent.trim()).not.toBe('')
  })

  it('does not mute anything before the showdown', async () => {
    mountRoom(tableWith([
      seat('alice', 'Alice', 2600, { cards: ['Qh', 'Ks'] }),
      seat('bob', 'Bob', 1400, { cards: ['5c', '3c'] })
    ], { phase: 'FLOP', communityCards: ['Qs', 'Ah', 'Qd'] }))
    await nextTick()
    expect(root.querySelectorAll('.playing-card.muted').length).toBe(0)
  })
})
