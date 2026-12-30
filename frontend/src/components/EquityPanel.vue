<script setup>
import { computed } from 'vue'

const props = defineProps({ duel:Object, viewer:String, street:String, run:Number, revealing:Boolean })
// During the flip keep the last public bar in place. No future value in CSS.
const bars = computed(previous => props.revealing ? previous ?? {} :
  Object.fromEntries(props.duel.rows.map(row => [row.id, row.percent / 100])))
const multi = computed(() => props.duel.rows.length > 2)
const title = computed(() => {
  if (props.revealing) return '亮牌中'
  if (!props.duel.complete) return props.street + '主池胜率'
  return props.duel.rows.some(row => row.comeback) ? '河牌逆转' : '河牌主池份额'
})
</script>

<template>
  <section class="equity-panel" aria-label="全押对决" :aria-busy="revealing">
    <header>
      <strong>全押对决 · <template v-if="run">第 {{ run }} 次 · </template>{{ title }}</strong>
      <small v-if="!revealing">{{ duel.complete ? '主池结果' : duel.estimated ? '4000 次模拟估算' : duel.total + ' 种组合' }} · 平局均分</small>
    </header>
    <div class="equity-grid" :class="{ multi }">
      <div v-for="row in duel.rows" :key="row.id" class="lane"
        :class="{ self:row.id === viewer, hit:!revealing && row.comeback }">
        <span class="name">{{ row.id === viewer ? '你' : row.name }}</span>
        <template v-if="!revealing">
          <span v-if="row.outs?.length" class="outs">
            {{ row.outs.length }} 张胜张
            <template v-if="!multi">
              <em v-for="card in row.outs.slice(0,3)" :key="card" :class="{ red:/[♥♦]/.test(card) }">{{ card.replace('T','10') }}</em>
              <small v-if="row.outs.length > 3">+{{ row.outs.length - 3 }}</small>
            </template>
          </span>
          <span v-else-if="row.comeback" class="outs">逆转</span>
          <strong>{{ row.percent.toFixed(1) }}%</strong>
        </template>
        <i aria-hidden="true"><b :style="{ transform:'scaleX(' + (bars[row.id] ?? 0) + ')' }"></b></i>
      </div>
    </div>
  </section>
</template>

<style scoped>
.equity-panel { width:min(100%,820px); margin:auto; min-width:0; }
header { display:flex; align-items:center; flex-wrap:wrap; justify-content:space-between; font-size:12px; color:#ffe1a0; }
small { font-size:10px; font-weight:500; color:#bbd0c9; }
.equity-grid { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:5px 16px; margin-top:5px; perspective:700px; }
.multi { grid-template-columns:repeat(3,minmax(0,1fr)); font-size:14px; }
.lane {
  display:grid; grid-template-columns:minmax(0,1fr) auto auto; align-items:center; gap:3px 7px; color:#ffce72;
  background:linear-gradient(120deg,#f5c06812,#f5c06803); padding:4px 9px 6px;
  border:1px solid #eac07938; border-radius:8px; box-shadow:inset 0 1px #fff1,0 3px 6px #0003;
}
.self { color:#73efce; background:linear-gradient(120deg,#45fcca13,#45fcca03); border-color:#6df7cc35; }
.hit { box-shadow:0 0 14px #ffd06d55,inset 0 0 0 1px #ffe1a0; }
.name { color:#e5f5f1; font-size:13px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
.lane strong { grid-column:3; font:800 19px/24px var(--font-numeric); font-variant-numeric:tabular-nums; }
.outs { display:flex; align-items:center; gap:3px; font-size:11px; white-space:nowrap; }
em { font:800 12px/19px var(--font-numeric); font-style:normal; padding:0 3px; background:linear-gradient(#fff,#ebe7db);
  color:#112324; border-radius:3px; box-shadow:0 2px #b7a883,0 3px 5px #0006; }
.red { color:#b62b3e; }
i { grid-column:1/-1; background:#02181599; height:5px; border-radius:5px; overflow:hidden; box-shadow:0 1px #fff2; }
b { display:block; height:100%; background:linear-gradient(#fff7,transparent 65%),currentColor; transform-origin:left; border-radius:inherit; }
@media (prefers-reduced-motion:no-preference) {
  b { transition:transform .24s ease-out; }
  .lane { animation:rise .28s ease-out; }
  .outs em { animation:rise .19s ease-out; }
}
@keyframes rise { from { transform:translateY(5px) rotateX(-38deg); opacity:.2; } }
@media (max-width:660px) {
  .equity-grid { gap:4px 6px; }
  .lane { gap:2px 4px; padding:3px 6px 5px; }
  .name { font-size:12px; }
  .lane strong { font-size:16px; line-height:20px; }
  .lane .outs { grid-row:2; grid-column:1/-1; font-size:10px; }
  .multi .lane { padding:2px 4px 4px; }
  .multi .name { font-size:11px; }
  .multi .lane strong { font-size:13px; }
  .multi .outs { line-height:12px; }
  .multi i { height:3px; }
}
</style>
