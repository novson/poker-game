import { it, expect } from 'vitest'
import { payoutMessage, payoutSummary, presentation } from './payout'

it('combines multiple wins and reports refunds separately without losing the squid notice', () => {
  const me = { id:'a', winner:true, handBet:150, cards:['A♣','A♦'] }
  const other = { id:'b', winner:true, handBet:170 }
  const table = { phase:'SHOWDOWN', handNumber:4, message:'分池结果 · 新标记', players:[me,other],
    lastHand:{ handNumber:4, result:'分池结果', awards:[
      { pool:0, playerId:'a', nickname:'Alice', amount:100 },
      { pool:1, playerId:'a', nickname:'Alice', amount:200 },
      { pool:2, playerId:'b', nickname:'Bob', amount:20, refund:true }
    ] } }
  expect(payoutMessage(table,'a')).toBe('你 赢得 300 · Bob 退回 20 · 新标记')
  expect(payoutSummary(table, me)).toEqual({ received:300, net:'+150' })
  expect(presentation(table).players[1].winner).toBe(false)
  expect(other.winner).toBe(true)
  table.handNumber++
  expect(presentation(table)).toBe(table)
  expect(payoutSummary(table,me)).toBeNull()
})
