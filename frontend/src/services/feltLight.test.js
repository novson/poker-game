import { expect, it } from 'vitest'
import { aimLight, lightSubject } from './feltLight'

it('follows visible action, stays neutral for split pots and follows only the active river', () => {
  const table = { phase:'TURN', players:[{id:'a',currentTurn:true},{id:'b'}] }
  expect(lightSubject(table,'')).toBe('turn:a')
  expect(lightSubject(table,'cover')).toBe('river:0')
  table.activeRun=2
  expect(lightSubject(table,'face')).toBe('river:2')
  table.phase='SHOWDOWN'
  table.players[1].winner=true
  expect(lightSubject(table,'')).toBe('win:b')
  table.players[0].winner=true
  expect(lightSubject(table,'')).toBe('split')
  expect(lightSubject(table,'',new Set(['a']))).toBe('win:a')
})

it('keeps an off-table seat light inside the rail and is independent of zoom', () => {
  const felt = { left:100, top:20, width:300, height:400 }
  const seat = { left:360, top:350, width:100, height:80 }
  const a = aimLight(felt,seat)
  expect(a.x).toBeGreaterThan(20)
  expect(a.y).toBeGreaterThan(15)
  expect(Math.hypot(a.x,a.y)).toBeLessThanOrEqual(43.01)
  expect(aimLight({left:50,top:10,width:150,height:200},{left:180,top:175,width:50,height:40})).toEqual(a)
  expect(aimLight(felt,null)).toEqual({ x:0,y:0 })
})
