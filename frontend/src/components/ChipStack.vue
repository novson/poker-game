<script setup>
import { computed } from 'vue'
import { chipPile } from '../services/chipPile'
import { motionStacks, scatterPoint } from '../services/handFeel'

const props = defineProps({ amount:Number, blind:Number, compact:Boolean, moving:Boolean, move:String })
const stacks = computed(() => props.moving
  ? motionStacks(props.amount, props.blind, props.move)
  : chipPile(props.amount, props.blind, props.compact))
function flight(i) {
  if (!props.moving) return null
  if (props.move !== 'shove') return { '--trail-index':i, '--spread':i - (stacks.value.length-1)/2 }
  const { x, y } = scatterPoint(i)
  return { '--trail-index':i, '--scatter-x':x+'px', '--scatter-y':y+'px',
    '--roll':(i%2 ? -1 : 1)*(7+i%9)+'deg', '--height':(i%6)*2+'px' }
}
const breakdown = computed(() => {
  const counts = new Map()
  for (const chip of stacks.value.flat()) counts.set(chip.face, (counts.get(chip.face) || 0) + chip.count)
  return [...counts].map(([face, n]) => face + ' × ' + n).join(' + ')
})
</script>

<template>
  <span v-if="stacks.length" class="chip-pile" :class="{ compact }" :data-amount="amount"
    :title="compact ? undefined : breakdown" aria-hidden="true">
    <span v-for="(column,i) in stacks" :key="i" class="pile-column"
      :style="flight(i)">
      <i v-for="(chip,n) in column" :key="n" :data-face="chip.face" :data-count="chip.count"
        :style="{ '--level': n }"></i>
    </span>
  </span>
</template>

<style scoped>
.chip-pile {
  --diameter:32px; --step:3px;
  position:relative; display:inline-flex; align-items:end; justify-content:center; flex:none;
  height:calc(var(--diameter) * .61 + 5 * var(--step)); padding:0 2px 3px;
  filter:drop-shadow(0 3px 2px #00191699); isolation:isolate;
}
.pile-column { position:relative; width:var(--diameter); height:calc(var(--diameter) * .61); }
.pile-column + .pile-column { margin-left:calc(var(--diameter) * -.21); }
.pile-column:nth-child(2) { z-index:1; top:calc(var(--step) * 1.3); }
.pile-column i {
  --stripe:#fff4d6; --ink:#fff9e7;
  position:absolute; inset:0; translate:0 calc(-1 * var(--step) * var(--level));
  border-radius:50%;
  background:linear-gradient(145deg,#ffffff70,transparent 38%,#0002 78%,#fff3),
    repeating-conic-gradient(from calc(12deg + 17deg * var(--level)),var(--stripe) 0 15deg,var(--rim) 16deg 45deg);
  box-shadow:inset 0 0 0 .7px #ffffff8c,0 1px var(--edge),0 var(--step) var(--edge),
    0 calc(var(--step) + .9px) #080e14bf;
}
.pile-column i[data-face="1"]    { --rim:#f5f2df; --edge:#9c9c91; --stripe:#488cc4; --ink:#182e43; }
.pile-column i[data-face="5"]    { --rim:#e53e40; --edge:#8d1522; }
.pile-column i[data-face="25"]   { --rim:#0eaa74; --edge:#04604c; }
.pile-column i[data-face="100"]  { --rim:#283447; --edge:#10141e; --stripe:#8bdafa; }
.pile-column i[data-face="500"]  { --rim:#9857df; --edge:#562994; }
.pile-column i[data-face="1000"] { --rim:#ffbf3f; --edge:#ac540c; --stripe:#cf352b; --ink:#56230b; }
.pile-column i:last-child::after {
  content:attr(data-face); position:absolute; inset:14% 15%; border-radius:50%; display:grid; place-items:center;
  background:linear-gradient(155deg,#ffffff40,transparent 70%),var(--rim);
  color:var(--ink); box-shadow:0 0 0 .8px var(--stripe),inset 0 1px 1px #0004;
  font:900 calc(var(--diameter) * .29)/1 var(--font-numeric); letter-spacing:-.055em;
}
.pile-column i[data-face="1000"]::after { font-size:calc(var(--diameter) * .24); }
.compact { --diameter:18px; --step:1.65px; padding:0 0 1px; pointer-events:none; }
@media(max-width:700px) {
  .chip-pile:not(.compact) { --diameter:24px; --step:2.3px; }
  .compact { --diameter:14px; --step:1.2px; }
}
</style>
