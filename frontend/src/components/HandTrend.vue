<script setup>
import { computed, ref, watch } from 'vue'
import { handTrend } from '../services/trend'

const props = defineProps({ hands: { type: Array, required: true } })
const limit = ref(20)
const trend = computed(() => handTrend(props.hands, limit.value))
const line = computed(() => trend.value.points.map(p => [p.x, p.y].join(',')).join(' '))
const selected = ref(0)
watch(trend, value => { selected.value = value.hands.length }, { immediate: true })
const point = computed(() => trend.value.points[selected.value])
const hand = computed(() => trend.value.hands[selected.value - 1])
const signed = n => n > 0 ? '+' + n : String(n)
function inspect(event) {
  const rect = event.currentTarget.getBoundingClientRect()
  const fraction = Math.max(0, Math.min(1, (event.clientX - rect.left) / rect.width))
  selected.value = Math.round(fraction * trend.value.hands.length)
}
</script>

<template>
  <section v-if="hands.length" class="trend" aria-label="近期筹码走势">
    <header>
      <strong>累计盈亏 · {{ trend.hands.length }} 手</strong>
      <div>
        <button v-for="size in [20, 50, 100]" :key="size" type="button"
          :aria-pressed="limit === size" @click="limit = size">{{ size }} 手</button>
      </div>
    </header>
    <div class="metrics">
      <span>区间净筹码<b :class="{ positive: trend.net > 0, negative: trend.net < 0 }">{{ signed(trend.net) }}</b></span>
      <span>每手平均<b>{{ signed(trend.average) }}</b></span>
      <span title="从区间内累计盈亏高点到随后低点的最大落差">最大回撤<b>{{ trend.drawdown }}</b></span>
    </div>
    <div class="plot" @pointerdown="inspect" @pointermove="event => { if (event.buttons) inspect(event) }">
      <svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
        <line x1="0" x2="100" :y1="trend.points[0].y" :y2="trend.points[0].y" stroke="#c2d5c4" stroke-dasharray="4 4" />
        <polyline :points="line" fill="none" stroke="#e7c575" stroke-width="2" stroke-linejoin="round" />
      </svg>
      <i :style="{ left: point.x + '%', top: point.y + '%' }"></i>
    </div>
    <input type="range" min="0" :max="trend.hands.length" v-model.number="selected" aria-label="逐手查看累计盈亏" />
    <output><span>{{ hand ? hand.tableName + ' · 第 ' + hand.handNumber + ' 手 · ' + signed(hand.netChips) : '区间起点' }}</span>
      <strong>累计 {{ signed(point.total) }}</strong></output>
    <small>从账号最近 100 手中按当前类型筛选，虚线为盈亏零点。</small>
  </section>
</template>

<style scoped>
.trend { margin: 0 0 18px; padding: 12px; background: #051b17; border: 1px solid var(--line-soft); border-radius: 12px; }
header, output, .metrics { display: flex; justify-content: space-between; align-items: center; gap: 6px; font-size: 12px; }
header div { display: flex; }
button { min-height: 34px; padding: 5px 8px; border: 0; font-size: 11px; color: var(--ink-3); background: transparent; white-space: nowrap; }
button[aria-pressed=true] { background: #3d3924; color: var(--gold-1); border-radius: 7px; }
.metrics { margin: 12px 0; color: var(--ink-3); font-size: 11px; }
.metrics b { display: block; margin-top: 4px; font: 700 15px var(--font-numeric); overflow-wrap: anywhere; }
.plot { position: relative; height: 106px; margin: 0 8px; cursor: crosshair; touch-action: pan-y; }
svg { width: 100%; height: 100%; }
svg * { vector-effect: non-scaling-stroke; }
i { position: absolute; width: 10px; height: 10px; border-radius: 50%; background: var(--gold-1); box-shadow: 0 0 0 4px #e7c57533; transform: translate(-50%, -50%); }
input[type=range] { display: block; width: 100%; height: 28px; accent-color: #e7c575; margin: 0; padding: 0; }
output span { overflow-wrap: anywhere; }
output strong { color: var(--gold-1); white-space: nowrap; }
small { display: block; margin-top: 8px; color: var(--ink-3); font-size: 10px; }
</style>
