import { expect, it } from 'vitest'
import { cardMotion, flopMotion, riverPose } from './cardMotion'

it('deals from the same point at table zoom and lands at the original card angle', () => {
  const move = cardMotion({ dx:80, dy:-120, zoom:.8, rest:'rotate(-4deg)', hidden:true })
  expect(move.path[0].transform).toContain('100px,-150px')
  expect(move.path.at(-1).transform).toBe('rotate(-4deg)')
  expect(move.turn.every(f => f.transform.includes('rotateY(0deg)'))).toBe(true)
  expect(move.shadow.at(-1).opacity).toBe(0)
})

it('keeps visible faces turned away until the card is in flight and lifts it above the felt', () => {
  const move = cardMotion({ dx:-60, dy:30, board:true })
  expect(move.turn[0].transform).toContain('rotateY(180deg)')
  expect(move.turn[1].transform).toContain('rotateY(180deg)')
  expect(move.turn.some(f => f.transform.includes('rotateY(90deg)'))).toBe(true)
  expect(move.turn.at(-1).transform).toContain('rotateY(0deg)')
  expect(move.path.at(-1).transform).toBe('none')
  expect(move.shadow[1].opacity).toBeGreaterThan(move.shadow[0].opacity)
})

it('reveals an existing card in place without dealing from the pot', () => {
  const move = cardMotion({ reveal:true, rest:'rotate(5deg)' })
  expect(move.path[0]).toMatchObject({ opacity:1, transform:'rotate(5deg)' })
  expect(move.turn[0].transform).toContain('rotateY(180deg)')
  expect(JSON.stringify(move)).not.toContain('NaN')
})

it('turns the flop as one packet before sliding to the three measured slots', () => {
  const moves = [-1, 0, 1].map(i => flopMotion(-i*36, .75))
  expect(moves[0].path[0].transform).toContain('48px')
  expect(moves[2].path[0].transform).toContain('-48px')
  for (const m of moves) {
    expect(m.turn).toEqual(moves[0].turn)
    expect(m.turn[0].transform).toContain('rotateY(180deg)')
    expect(m.turn.at(-1).transform).toContain('rotateY(0deg)')
    expect(m.path.at(-1).transform).toBe('none')
    expect(m.shadow.at(-1).opacity).toBe(0)
  }
})

it('keeps a curved river face edge-on at the public boundary and lands flush', () => {
  const start = riverPose(false, 0)
  const lift = riverPose(false, .74)
  expect(start.angle).toBe(0)
  expect(lift.bend).toBeGreaterThan(.1)
  expect(lift.lift).toBeGreaterThan(0)
  expect(riverPose(false, 1)).toEqual(riverPose(true, 0))
  expect(riverPose(false, 1).angle).toBeCloseTo(Math.PI / 2)
  expect(riverPose(true, 1)).toMatchObject({ angle:Math.PI, bend:0, lift:0, focus:0 })
  for (let i=0; i<=100; i++) {
    const back = riverPose(false, i/100), front = riverPose(true, i/100)
    expect(back.angle + back.bend / 2).toBeLessThanOrEqual(Math.PI / 2)
    expect(front.angle - front.bend / 2).toBeGreaterThanOrEqual(Math.PI / 2)
  }
})
