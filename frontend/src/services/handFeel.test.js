import { it, expect } from 'vitest'
import { curlRows, peekProgress, actionKind, motionStacks, scatterPoint, checkTarget, pushOrigin } from './handFeel'

it('unrolls two corners in order on a hold and lets a drag override either direction', () => {
  expect(peekProgress(60, null)).toEqual([0,0])
  const mid = peekProgress(355, null)
  expect(mid[0]).toBeGreaterThan(mid[1])
  expect(peekProgress(740, null)).toEqual([1,1])
  expect(peekProgress(0, 1.3)).toEqual([1,1])
  expect(peekProgress(1400, -.2)).toEqual([0,0])
})

it('bends strips continuously without stretching the paper or turning a flat back face up', () => {
  const flat = curlRows(0), raised = curlRows(1)
  expect(flat.every(p=>p.z === 0 && !p.front)).toBe(true)
  expect(raised[0].y).toBe(0)
  expect(raised.at(-1).front).toBe(true)
  expect(raised.at(-1).z).toBeGreaterThan(.2)
  for (const p of [0,.2,.5,.9,1]) {
    const rows = curlRows(p)
    const length = rows.slice(1).reduce((n,r,i) => n + Math.hypot(r.y-rows[i].y,r.z-rows[i].z),0)
    expect(length).toBeCloseTo(1,3)
  }
})

it('only infers a check from a completed free turn and gives stack exhaustion precedence', () => {
  const before = { handBet:100, streetBet:60, chips:600, status:'ACTIVE', turn:true }
  const next = { ...before, turn:false }
  expect(actionKind(before,before,60)).toBe('')
  expect(actionKind(before,next,60)).toBe('check')
  expect(actionKind(before,next,80)).toBe('')
  expect(actionKind(before,{...next,status:'FOLDED'},60)).toBe('fold')
  expect(actionKind(before,{...next,handBet:120},80)).toBe('call')
  expect(actionKind(before,{...next,handBet:240},80)).toBe('raise')
  expect(actionKind(before,{...next,handBet:700,streetBet:0},80)).toBe('shove')
  expect(actionKind(null,next,60)).toBe('')
})

it('preserves chip values from small calls through the full all-in scatter', () => {
  for (const n of [1,10,25,200,1473,2000,1000000,2147483647]) {
    for (const kind of ['call','raise','shove']) {
      const stacks = motionStacks(n,20,kind)
      expect(stacks.flat().reduce((sum,c)=>sum+c.face*c.count,0)).toBe(n)
      expect(stacks.length).toBeLessThanOrEqual(kind === 'shove'?18:kind === 'call'?1:3)
    }
  }
  expect(motionStacks(100,20,'raise').length).toBeGreaterThan(1)
  expect(motionStacks(2000,20,'shove').length).toBeGreaterThan(6)
  const positions = Array.from({length:18},(_,i)=>scatterPoint(i))
  expect(positions.every(p=>Math.hypot(p.x,p.y)<34)).toBe(true)
  expect(new Set(positions.map(p=>p.x+','+p.y)).size).toBe(18)
})

it('routes the check and chip push around a bottom seat with tall cards', () => {
  const seat = { x:195, y:600 }
  const cards = { left:149, right:241, width:92, top:512, bottom:572 }
  const hub = { x:195, y:396 }
  const bounds = { left:0, top:58, right:390, bottom:680 }
  const label = checkTarget(seat,hub,cards,bounds,[cards],1)
  expect(label.y + 14).toBeLessThan(cards.top)
  expect(label.y).toBeGreaterThan(hub.y)
  const launch = pushOrigin(seat,cards,{ x:195, y:502 },1)
  expect(launch.x).toBeGreaterThan(cards.right)
  expect(launch.y).toBeLessThanOrEqual(cards.top+5)
  expect(pushOrigin(seat,cards,{ x:195, y:680 },1)).toEqual(seat)
})
