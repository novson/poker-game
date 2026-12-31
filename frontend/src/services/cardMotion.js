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

// Cards share the same centre line and rotation through the flip. Each shell
// then slides out to its own layout slot without changing the hit boxes.
export function flopMotion(dx, zoom) {
  const x = dx / zoom
  const at = (fraction, y, roll) => 'translate(' + x*fraction + 'px,' + y + 'px) rotate(' + roll + 'deg)'
  const turn = (angle, height) => 'perspective(460px) translateZ(' + height + 'px) rotateY(' + angle + 'deg)'
  return {
    path: [
      { opacity:0, transform:at(1,-11,-9) },
      { opacity:1, offset:.1 },
      { offset:.42, transform:at(.99,-5,-4) },
      { offset:.62, transform:at(.65,-1,-1) },
      { offset:.91, transform:at(-.015,0,0) },
      { transform:'none' }
    ],
    turn: [
      { transform:turn(180,0) }, { offset:.14, transform:turn(168,6) },
      { offset:.31, transform:turn(90,18) }, { offset:.51, transform:turn(-4,3) },
      { offset:.63, transform:turn(0,0) }, { transform:turn(0,0) }
    ],
    shadow: [
      { opacity:0 }, { opacity:.55, offset:.31, transform:'translate(3px,11px) scale(.37,1)' },
      { opacity:.4, offset:.58, transform:'translate(1px,4px) scale(.96)' }, { opacity:0 }
    ]
  }
}

function smooth(t, start, end) {
  const x = Math.min(1, Math.max(0, (t - start) / (end - start)))
  return x * x * (3 - 2 * x)
}

// Absolute bend is bounded by the edge-on angle so no part of the paper
// turns to the other side before the public cover -> face transition.
export function riverPose(face, t) {
  const half = Math.PI / 2
  const angle = face ? Math.PI - half * Math.max(0, 1 - t/.66)**2
    : half * Math.max(0, (t - .36)/.64)**2
  const focus = face ? 1 - smooth(t,.44,1) : smooth(t,0,.34)
  const lift = face ? 1 - smooth(t,0,.78) : smooth(t,.21,.92)
  const bend = Math.min(1.05, Math.abs(half - angle)*1.65, 1.5*Math.min(angle, Math.PI-angle))
  return { angle, bend, focus, lift }
}
