const positionSlots = {
  2: [0, 3],
  3: [0, 2, 4],
  4: [0, 1, 3, 5],
  5: [0, 1, 2, 4, 5],
  6: [0, 1, 2, 3, 4, 5]
}

export function seatsFromViewer(players, maxPlayers, viewerId) {
  const seatCount = Number(maxPlayers)
  if (!Number.isInteger(seatCount) || seatCount < 1) return []

  const viewer = players.find(player => player.id === viewerId)
  const viewerSeat = Number.isInteger(viewer?.seat) ? viewer.seat : 0
  const positions = positionSlots[seatCount] || Array.from({ length: seatCount }, (_, index) => index)

  return Array.from({ length: seatCount }, (_, visualSeat) => {
    const actualSeat = (viewerSeat + visualSeat) % seatCount
    return {
      actualSeat,
      position: positions[visualSeat],
      player: players.find(value => value.seat === actualSeat) || null
    }
  })
}

// Clockwise from the viewer. The side seats leave a clear lane for all five cards.
const fullRing = {
  7: [[50,86],[13,70],[13,30],[36,12],[64,12],[87,30],[87,70]],
  8: [[50,86],[13,74],[11,50],[13,26],[50,12],[87,26],[89,50],[87,74]],
  9: [[50,86],[13,74],[11,50],[13,26],[36,12],[64,12],[87,26],[89,50],[87,74]]
}

export function ringPosition(count, position) {
  const point = fullRing[count]?.[position]
  if (!point) return
  return { '--sx': point[0] + '%', '--sy': point[1] + '%' }
}
