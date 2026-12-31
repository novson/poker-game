import { watch } from 'vue'

// Only the public table on screen is eligible. In particular the winner of an
// unfinished river must never be hinted at by either the light or its movement.
export function lightSubject(table, step, focused) {
  if (step) return step === 'runout' ? 'board' : 'river:' + (table.activeRun || 0)
  if (table.phase === 'SHOWDOWN') {
    const winners = table.players.filter(p => focused ? focused.has(p.id) : p.winner)
    return winners.length === 1 ? 'win:' + winners[0].id : 'split'
  }
  const actor = table.players.find(p => p.currentTurn)
  return actor ? 'turn:' + actor.id : 'board'
}

// Express the light in felt-relative percentages. Keep its centre inside
// the oval even for full-ring seats positioned outside the physical rail.
export function aimLight(felt, target) {
  if (!target || !felt.width || !felt.height) return { x:0, y:0 }
  const dx = (target.left + target.width/2 - felt.left)/felt.width - .5
  const dy = (target.top + target.height/2 - felt.top)/felt.height - .5
  const gain = Math.min(78, 43 / Math.hypot(dx,dy))
  return { x:dx*gain, y:dy*gain }
}

export function useFeltLight(props, stage, layout, focused) {
  const key = () => props.connected && props.table.enhancedAnimations && !props.table.tournament?.paused &&
    !props.table.tournament?.fastForward ? lightSubject(props.table, props.riverStep, focused.value) : ''
  watch([key, stage, layout, () => props.playerId, () => props.table.maxPlayers], ([subject, root]) => {
    if (!root || !subject) return
    const light = root.querySelector('.felt-light')
    if (!light) return
    const mode = subject.split(':')[0]
    let target
    if (mode === 'river') target = root.querySelector('.river-cover,.river-face')
    if (mode === 'turn' || mode === 'win') {
      const id = subject.slice(subject.indexOf(':') + 1)
      target = [...root.querySelectorAll('[data-avatar]')].find(el => el.dataset.avatar === id)?.closest('.player-chip')
    }
    const { x, y } = aimLight(light.getBoundingClientRect(), target?.getBoundingClientRect())
    light.dataset.mode = mode
    light.style.setProperty('--lamp-x', x + '%')
    light.style.setProperty('--lamp-y', y + '%')
  }, { flush:'post' })
}
