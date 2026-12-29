// The shell moves in the plane of the felt. Only its two-sided inner surface
// rotates in depth, so its cast shadow stays on the table throughout the turn.
export function cardMotion({ dx=0, dy=0, zoom=1, hidden=false, reveal=false, board=false, rest='none' }) {
  const x = dx / zoom, y = dy / zoom
  const side = x < 0 ? -1 : 1
  const lift = reveal ? 8 : board ? 18 : 13
  const base = rest === 'none' ? '' : ' ' + rest
  const at = (x, y, roll) => 'translate(' + x + 'px,' + y + 'px) rotate(' + roll + 'deg)' + base
  const pose = (yaw, pitch, z) => 'perspective(460px) translateZ(' + z + 'px) rotateX(' + pitch +
    'deg) rotateY(' + (hidden ? 0 : yaw) + 'deg)'
  return {
    path: [
      { transform:reveal ? rest : at(x,y,-12*side), opacity:reveal ? 1 : 0 },
      { offset:.13, opacity:1 },
      { offset:.48, transform:at(x*.39, y*.39 - lift, -5*side) },
      { offset:.88, transform:at(0,-1,side) },
      { transform:rest }
    ],
    turn: [
      { transform:pose(180, reveal ? 0 : 27, 0) },
      { offset:reveal ? .12 : .33, transform:pose(180, 18, lift) },
      { offset:reveal ? .43 : .59, transform:pose(90, -7, lift*2) },
      { offset:.86, transform:pose(-5, -5, 4) },
      { transform:pose(0,0,0) }
    ],
    shadow: [
      { opacity:0, transform:'translateY(0) scale(1)' },
      { offset:.47, opacity:.54, transform:'translateY(' + (lift + 8) + 'px) scale(.86)' },
      { offset:.84, opacity:.34, transform:'translateY(6px) scale(.96)' },
      { opacity:0, transform:'translateY(0) scale(1)' }
    ]
  }
}
