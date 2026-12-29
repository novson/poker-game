import { expect, it } from 'vitest'
import { cardMotion } from './cardMotion'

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
