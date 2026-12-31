import { expect, it } from 'vitest'
import { duelScene } from './duelScene'
import { equity } from './equity'

const players = [
  { id:'a', cards:['A♣','A♠'], nickname:'甲' },
  { id:'b', cards:['K♠','K♦'], nickname:'乙' }
]
const turn = ['9♥','5♣','2♦','J♠']
function view(board=turn, contenders=players) {
  return { enhancedAnimations:true, players:contenders, communityCards:board, duel:equity(contenders,board) }
}

it('uses two opposing marks, with the participating viewer closest, independent of the favourite', () => {
  const table = view()
  const scene = duelScene(table,'b')
  expect(scene.pair).toBe(true)
  expect(scene.seats.get('b')).toMatchObject({ side:'near', label:'一对 K', won:false })
  expect(scene.seats.get('a')).toMatchObject({ side:'far', label:'一对 A' })
  expect(scene.rows.map(row=>row.id)).toEqual(['b','a'])
  expect(duelScene(table,'watcher').seats.get('a').side).toBe('near')
  expect(table.duel.rows[0].id).toBe('a')
})

it('does not predict the winner, even during the 160ms handoff to the river face', () => {
  const table = view()
  table.communityCards = [...turn,'K♥']
  table.players = players.map(p => ({ ...p,winner:p.id==='b' }))
  table.lastHand = { awards:[{playerId:'b',pool:0,amount:1000}] }
  const before = duelScene(table,'b')
  expect(before.result).toBe('')
  expect(before.seats.get('b').label).toBe('一对 K')
  expect(before.highlight.size).toBe(0)
  const end = view(table.communityCards)
  const after = duelScene(end,'b')
  expect(after.result).toBe('comeback')
  expect(after.seats.get('b')).toMatchObject({ won:true,label:'三条 K' })
  expect(after.highlight).toEqual(new Set(['K♥','K♠','K♦','J♠','9♥']))
  const hidden = duelScene({...end,revealingOdds:true},'b')
  expect(hidden.result).toBe('')
  expect(hidden.seats.get('b').label).toBe('')
  expect(hidden.highlight.size).toBe(0)
})

it('lights every main-pot share in a split, without singling out five cards or moving multiway seats', () => {
  const all = [...players,{id:'c',nickname:'丙',cards:['2♠','3♠']}]
  const tie = duelScene(view(['T♥','J♥','Q♥','K♥','A♥'],all),'c')
  expect(tie.pair).toBe(false)
  expect(tie.result).toBe('split')
  expect(tie.highlight.size).toBe(0)
  expect([...tie.seats.values()].every(p=>p.won && p.side==='field')).toBe(true)
  const win = duelScene(view([...turn,'8♠']),'b')
  expect(win.result).toBe('win')
  expect(win.seats.get('b').won).toBe(false)
})

it('does not enter a shot on a regular board, paused play, or a concealed hand', () => {
  const t = view()
  for (const patch of [{duel:null},{enhancedAnimations:false},{tournament:{paused:true}},
    {tournament:{fastForward:true}},{players:[players[0]]},
    {players:[players[0],{...players[1],cards:['??','??']}]},
    {players:[players[0],{...players[1],status:'FOLDED'}]}]) {
    expect(duelScene({...t,...patch},'b')).toBeNull()
  }
})

it('keeps the heads-up readouts complementary, without changing odds or rounding by viewer', () => {
  const table = view()
  table.duel.rows[0].percent = 81.75
  table.duel.rows[1].percent = 18.25
  for (const viewer of ['a','b']) {
    const { seats } = duelScene(table,viewer)
    expect(seats.get('a').share).toBe('81.8%')
    expect(seats.get('b').share).toBe('18.2%')
    expect(table.duel.rows[1].percent).toBe(18.25)
  }
  expect(duelScene({...table,revealingOdds:true},'a').seats.get('a').share).toBe('')
})
