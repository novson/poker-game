import { describe, expect, it } from 'vitest'
import { seatsFromViewer, ringPosition } from './tableView'

describe('seatsFromViewer', () => {
  it('places the viewer at the bottom while preserving relative seat order', () => {
    const players = [
      { id: 'left', seat: 1 },
      { id: 'me', seat: 4 },
      { id: 'next', seat: 5 }
    ]

    const seats = seatsFromViewer(players, 6, 'me')

    expect(seats[0]).toMatchObject({ actualSeat: 4, position: 0, player: players[1] })
    expect(seats[1]).toMatchObject({ actualSeat: 5, position: 1, player: players[2] })
    expect(seats[3]).toMatchObject({ actualSeat: 1, position: 3, player: players[0] })
  })

  it('places the opponent opposite the viewer at a heads-up table', () => {
    const players = [{ id: 'other', seat: 0 }, { id: 'me', seat: 1 }]

    const seats = seatsFromViewer(players, 2, 'me')

    expect(seats.map(seat => seat.position)).toEqual([0, 3])
    expect(seats.map(seat => seat.player.id)).toEqual(['me', 'other'])
  })
})

it.each([7,8,9])('assigns %i seats unique positions relative to the viewer', count => {
  const players = Array.from({ length: count }, (_, seat) => ({ id: String(seat), seat }))
  const seats = seatsFromViewer(players, count, String(count-1))
  expect(seats[0].actualSeat).toBe(count-1)
  expect(seats[1].actualSeat).toBe(0)
  const styles = seats.map(s => ringPosition(count, s.position))
  expect(styles[0]).toEqual({ '--sx': '50%', '--sy': '86%' })
  expect(new Set(styles.map(s => JSON.stringify(s))).size).toBe(count)
})
