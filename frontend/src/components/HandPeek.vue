<script setup>
import { onBeforeUnmount, ref } from 'vue'
import { curlRows, peekProgress } from '../services/handFeel'
import { displayRank } from '../services/cards'
import backUrl from '../assets/river-back.svg'
import PlayingCard from './PlayingCard.vue'

const props = defineProps({ cards:Array, face:String })
const emit = defineEmits(['lift','seen'])
const canvas = ref(null)
const simple = ref(false)
const visible = ref(false)
const label = ref('')
const back = new Image()
back.src = backUrl
let contact, startY, started, drag, frame, pictures, progress, lifted, seen

// Paint the printed corner in the direction it faces the viewer after curling.
function print(card) {
  const surface = document.createElement('canvas')
  surface.width = 280
  surface.height = 400
  const ctx = surface.getContext('2d')
  const dark = props.face === 'dark'
  ctx.fillStyle = dark ? '#20272b' : '#fffcf4'
  ctx.fillRect(0,0,280,400)
  const suit = card.slice(-1)
  const color = props.face === 'four' && ({ '♣':'#047650','♦':'#164cbb' })[suit]
  ctx.fillStyle = color || (/[♥♦]/.test(suit) ? dark ? '#ff837b' : '#bd2122' : dark ? '#ffe7ab' : '#132322')
  ctx.textBaseline = 'middle'
  ctx.textAlign = 'center'
  ctx.font = 'bold 98px Arial, sans-serif'
  ctx.fillText(displayRank(card),77,64,120)
  ctx.font = '100px sans-serif'
  ctx.fillText(suit,193,61,105)
  return surface
}

function drawCard(ctx, side, progress, front) {
  const rows = curlRows(progress)
  ctx.save()
  ctx.translate(130 + side*(42+16*progress), 93)
  ctx.rotate(side*(.14-.068*progress))
  ctx.translate(0,-73 + progress*25)
  const project = p => 146*(p.y - .31*p.z)
  const bottom = Math.max(...rows.map(project))
  ctx.save()
  ctx.beginPath()
  ctx.roundRect(-51,0,102,bottom,7)
  ctx.clip()
  ctx.drawImage(back, -51,0,102,146)
  const shadow = ctx.createLinearGradient(0,0,0,bottom)
  shadow.addColorStop(0,'#030f1200')
  shadow.addColorStop(1,'rgba(0,10,14,' + .76*progress + ')')
  ctx.fillStyle = shadow
  ctx.fillRect(-52,0,104,bottom)
  ctx.restore()

  const lip = project(rows.at(-1))
  const step = front.height / (rows.length - 1)
  for (let i = 1; i < rows.length; i++) {
    const row = rows[i]
    const y = project(row)
    const h = project(rows[i-1]) - y
    if (h <= 0) continue
    const w = 102 * (1 + .21*row.z)
    const inset = Math.max(0,7-(y-lip))
    const round = 7 - Math.sqrt(49-inset*inset)
    const width = w - round*2
    ctx.drawImage(front,0,front.height - i*step,front.width,step,-width/2,y,width,h+.55)
    ctx.fillStyle = 'rgba(44,27,9,' + Math.max(0,.42*(1+row.normal)) + ')'
    ctx.fillRect(-width/2,y,width,h+.55)
  }
  if (lip < bottom-1) {
    const light = ctx.createLinearGradient(0,lip,0,bottom)
    light.addColorStop(0,'#fff5ca66')
    light.addColorStop(.72,'#fff5ca00')
    light.addColorStop(.9,'#fff5ca55')
    light.addColorStop(1,'#53381277')
    ctx.fillStyle = light
    ctx.fillRect(-50,lip,100,bottom-lip)
  }
  ctx.restore()
}

function markSeen() {
  label.value = props.cards.join(' ')
  if (seen) return
  seen = true
  emit('seen')
}
function paint(values) {
  progress = values
  if (!lifted && values[0] > .04) {
    lifted = true
    emit('lift')
  }
  if (contact != null && values[1] >= .97) markSeen()
  else label.value = ''
  const ctx = canvas.value.getContext('2d')
  ctx.setTransform(2,0,0,2,0,0)
  ctx.clearRect(0,0,260,186)
  for (let i=0; i<2; i++) drawCard(ctx,i ? 1 : -1,values[i],pictures[i])
}
function advance() {
  const elapsed = performance.now()-started
  paint(peekProgress(elapsed,drag))
  if (drag === null && elapsed < 635) frame = requestAnimationFrame(advance)
}
function move(event) {
  if (event.pointerId !== contact) return
  const dy = startY-event.clientY
  if (drag === null && Math.abs(dy)<5) return
  drag = dy/70
  cancelAnimationFrame(frame)
  frame = requestAnimationFrame(advance)
}
function end() {
  contact = null
  window.removeEventListener('pointermove',move)
  window.removeEventListener('pointerup',release)
  window.removeEventListener('pointercancel',cancel)
  window.removeEventListener('keyup',release)
  window.removeEventListener('blur',cancel)
  document.removeEventListener('visibilitychange',cancel)
  label.value = ''
  cancelAnimationFrame(frame)
}
function cancel() {
  end()
  if (!simple.value && pictures) canvas.value?.getContext('2d')?.clearRect(0,0,260,186)
  pictures = null
  visible.value = simple.value = false
}
function release(event) {
  if (contact === 'key' ? !['Enter',' '].includes(event.key) : event.pointerId !== contact) return
  end()
  if (!progress || simple.value) return cancel()
  const from = progress, now = performance.now()
  function settle() {
    const t = Math.min(1,(performance.now()-now)/185)
    if (t === 1) return cancel()
    paint(from.map(v=>v*(1-t)**2))
    canvas.value.style.opacity = Math.min(1,2*(1-t))
    frame = requestAnimationFrame(settle)
  }
  frame = requestAnimationFrame(settle)
}
function begin(event) {
  const key = event.type === 'keydown'
  if (contact != null || (key ? event.repeat || !['Enter',' '].includes(event.key) : event.button !== 0)) return
  event.preventDefault()
  cancelAnimationFrame(frame)
  progress = drag = null
  lifted = seen = false
  started = performance.now()
  contact = key ? 'key' : event.pointerId
  startY = event.clientY
  if (!key) event.currentTarget.setPointerCapture?.(contact)
  window.addEventListener('pointerup',release)
  window.addEventListener('pointercancel',cancel)
  window.addEventListener('keyup',release)
  window.addEventListener('blur',cancel)
  document.addEventListener('visibilitychange',cancel)
  simple.value = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ||
    !back.naturalWidth || !canvas.value.getContext('2d')?.roundRect
  visible.value = true
  if (simple.value) {
    markSeen()
    return
  }
  if (!key) window.addEventListener('pointermove',move)
  canvas.value.style.opacity = '1'
  pictures = props.cards.map(print)
  advance()
}
onBeforeUnmount(end)
defineExpose({ begin, cancel })
</script>

<template>
  <div v-show="visible" class="hand-peek" role="status" :aria-label="label">
    <canvas v-show="!simple" ref="canvas" width="520" height="372" aria-hidden="true"></canvas>
    <template v-if="simple">
      <PlayingCard v-for="card in cards" :key="card" :value="card" spatial />
    </template>
  </div>
</template>

<style scoped>
.hand-peek {
  position:absolute; left:50%; bottom:10%; z-index:12; width:min(274px,76%);
  translate:-50% 0; display:flex; gap:6px; justify-content:center; pointer-events:none;
  filter:drop-shadow(0 7px 9px #041211c9);
}
.ring .hand-peek { width:min(234px,64%); bottom:13%; }
.hand-peek canvas { display:block; width:100%; }
.hand-peek .playing-card { width:37%; }
@media (max-width:700px) and (max-height:540px) {
  .short-table .hand-peek { width:62%; bottom:-7%; }
}
</style>
