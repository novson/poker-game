import { it, expect } from 'vitest'
import { equity, duelPlayers, reversal, riverOptions } from './equity'

const players = [{ id:'aa',cards:['A♣','A♥'] }, { id:'kk',status:'ALL_IN',cards:['K♣','K♥'] }]
const turn = ['3♦','5♠','7♥','T♦']

it('samples a stable preflop estimate and enumerates every flop pair and river card', () => {
  const pre = equity(players, [])
  expect(pre).toEqual(equity(players, []))
  expect(pre.estimated).toBe(true)
  expect(pre.rows[0].percent).toBeGreaterThan(78)
  expect(pre.rows[0].percent).toBeLessThan(86)
  const flop = equity(players,turn.slice(0,3))
  expect(flop.total).toEqual(45 * 44 / 2)
  expect(flop.rows[1].wins).toBe(83) // K plus one non-ace or both remaining kings
  const result = equity(players, turn)
  expect(result.estimated).toBe(false)
  expect(result.total).toBe(44)
  expect(result.rows.map(p => p.wins)).toEqual([42,2])
  expect(result.rows[1].percent).toBeCloseTo(100 / 22)
})

it('weights tied boards by share, including six-way ties', () => {
  const six = ['2','3','4','5','6','7'].map(id => ({ id,cards:[id+'♥',id+'♣'] }))
  const result = equity(six, ['A♠','K♠','Q♠','J♠'])
  expect(result.total).toBe(36)
  expect(result.rows.reduce((sum,row) => sum+row.percent,0)).toBeCloseTo(100)
  // Nine spades and three off-suit tens play the board. Only 2♦ wins outright.
  expect(result.rows[0].percent).toBeCloseTo(100 * (1 + 12/6) / 36)
  expect(result.rows[0].wins).toBe(1)
})

it('requires an explicit closed betting round and every contender to be public', () => {
  const lastHand = { handNumber:1, runoutFrom:0, contenders:['aa','kk'] }
  const table = { handNumber:1, phase:'SHOWDOWN', communityCards:[...turn,'K♠'], lastHand,
    players:[...players,{ id:'fold',status:'FOLDED',cards:['4♣','9♥'] }] }
  expect(duelPlayers(table)).toEqual(players)
  expect(duelPlayers({ ...table, players:players.map(p => ({ ...p, status:'ACTIVE' })) })).toBeNull()
  for (const patch of [{ runoutFrom:null },{ contenders:['aa','fold'] },{ contenders:['aa','gone'] },{ handNumber:0 }])
    expect(duelPlayers({ ...table,lastHand:{ ...lastHand,...patch } })).toBeNull()
  expect(duelPlayers({ ...table,phase:'TURN' })).toBeNull()
  expect(equity([...players,{ cards:['??','??'] }],turn)).toBeNull()
  expect(equity(players,[...turn.slice(0,3),'A♣'])).toBeNull()
})

it('distinguishes one winning river from two outs and a normal upset', () => {
  const table = { players, communityCards:[...turn,'K♠'] }
  expect(reversal(table,'kk').tier).toBe('rare')
  expect(reversal({ players,communityCards:['A♦','K♦','7♥','T♦','K♠'] },'kk').tier).toBe('one')
  expect(reversal({ players,communityCards:['2♣','3♣','5♣','7♦','4♣'] },'aa').tier).toBe('normal')
})

it('lets the viewer try each unknown river once, including the actual river, without changing the board', () => {
  const options = riverOptions(players, turn, 'kk')
  expect(options).toHaveLength(44)
  expect(options.filter(o => o.outcome === '独赢').map(o => o.card)).toEqual(['K♦','K♠'])
  expect(riverOptions(players,turn,'folded')).toEqual([])
  expect(riverOptions(players,['3♦','5♠','7♥','K♠'],'kk').map(o => o.card)).not.toContain('K♠')
  expect(riverOptions([players[0],{ ...players[1], cards:['??','??'] }],turn,'aa')).toEqual([])
  expect(turn[3]).toBe('T♦')
})

it('supports a nine-way all-in using only the 30 remaining river cards', () => {
  const nine = [...'23456789T'].map(id => ({ id, cards: [id+'♥',id+'♣'] }))
  const result = equity(nine, ['A♠','K♠','Q♠','J♠'])
  expect(result.total).toBe(30)
  expect(result.rows).toHaveLength(9)
  expect(result.rows.reduce((sum,row) => sum+row.percent,0)).toBeCloseTo(100)
})

it('lists only outright comeback cards and removes previously exposed run cards', () => {
  expect(equity(players, turn).rows.map(r => r.outs)).toEqual([[], ['K♦','K♠']])
  expect(equity(players, turn, ['K♦']).rows[1].outs).toEqual(['K♠'])
  expect(equity(players, [...turn,'K♦']).rows.map(r => r.percent)).toEqual([0,100])
  expect(equity(players, ['A♠','K♠','Q♠','J♠','T♠']).rows.map(r => r.percent)).toEqual([50,50])
})

it('rejects invalid second runs, mismatched shared streets and repeated cards', () => {
  const first = [...turn,'K♠']
  for (const second of [first, [...turn,'??'], [...turn,'A♥'], ['8♦',...turn.slice(1),'9♦']]) {
    expect(duelPlayers({ phase:'SHOWDOWN', players, communityCards:first, handNumber:1,
      lastHand:{ handNumber:1, runoutFrom:4, contenders:['aa','kk'], boards:[first,second] } })).toBeNull()
  }
})
