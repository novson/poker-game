<script setup>
import { computed } from 'vue'

const props = defineProps({ duel:Object, shot:Object, viewer:String, street:String, run:Number, revealing:Boolean })
// During the flip keep the last public bar in place. No future value in CSS.
const bars = computed(previous => props.revealing ? previous ?? {} :
  Object.fromEntries(props.duel.rows.map(row => [row.id, row.percent / 100])))
const multi = computed(() => !props.shot.pair)
const near = computed(() => bars.value[props.shot.rows[0].id])
const title = computed(() => {
  if (props.revealing) return '亮牌中'
  if (!props.duel.complete) return props.street + '主池胜率'
  if (props.shot.result === 'split') return '平分主池'
  return props.shot.result === 'comeback' ? '河牌逆转' : '河牌主池份额'
})
</script>

<template>
  <section class="equity-panel" :class="{ paired:!multi }" aria-label="全押对决" :aria-busy="revealing">
    <header>
      <strong>全押对决 · <template v-if="run">第 {{ run }} 次 · </template>{{ title }}</strong>
      <small v-if="!revealing">{{ duel.complete ? '主池结果' : duel.estimated ? '4000 次模拟估算' : duel.total + ' 种组合' }} · 平局均分</small>
    </header>
    <div class="equity-grid" :class="{ multi }">
      <div v-for="row in shot.rows" :key="row.id" class="lane"
        :class="{ self:row.id === viewer, hit:shot.seats.get(row.id)?.won }">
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
          <strong>{{ shot.seats.get(row.id).share }}</strong>
        </template>
        <i v-if="multi" aria-hidden="true"><b :style="{ transform:'scaleX(' + (bars[row.id] ?? 0) + ')' }"></b></i>
      </div>
    </div>
    <div v-if="!multi" class="duel-meter" :class="{ pending:near == null }" aria-hidden="true">
      <b :style="{ transform:'scaleX(' + (near ?? 0) + ')' }"></b>
      <span v-if="near != null" class="boundary" :style="{ left:near*100+'%' }"></span>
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

.paired { --near:#76f2d9; --far:#ffd186; container-type:inline-size; }
.paired header { min-height:17px; }
.paired .equity-grid { margin:4px 0 7px; column-gap:16px; }
.paired .lane {
  grid-template-columns:minmax(0,1fr) auto; grid-template-rows:24px 20px;
  gap:2px 4px; padding:0; color:var(--near); background:none; box-shadow:none; border:none;
}
.paired .lane + .lane { color:var(--far); }
.paired .lane strong { grid-column:2; grid-row:1; font-size:clamp(16px,5.4cqw,21px); letter-spacing:-.02em; }
.paired .lane .name { font-weight:700; font-size:13px; }
.paired .lane + .lane .name { grid-column:2; grid-row:1; text-align:right; }
.paired .lane + .lane strong { grid-column:1; }
.paired .lane + .lane { grid-template-columns:auto minmax(0,1fr); }
.paired .lane .outs { grid-row:2; grid-column:1/-1; font-size:11px; }
.paired .lane + .lane .outs { justify-content:end; }
.paired .lane.hit strong { text-shadow:0 0 14px currentColor; }
.duel-meter {
  position:relative; background:linear-gradient(#efc97c,#d68235); height:6px;
  border-radius:2px; box-shadow:0 1px #fff2,0 2px 6px #0006;
}
.duel-meter.pending { background:#ffffff17; }
.duel-meter b { color:var(--near); border-radius:2px; }
.boundary {
  position:absolute; width:3px; top:-2px; bottom:-2px; translate:-50% 0;
  background:white; border-radius:3px; box-shadow:0 0 9px 2px #fff9;
}
@media (prefers-reduced-motion:no-preference) {
  .boundary { transition:left .24s ease-out; }
}
@container (min-width:510px) {
  .paired .lane { grid-template-rows:28px; grid-template-columns:minmax(0,1fr) auto auto; gap:10px; }
  .paired .lane + .lane { grid-template-columns:auto auto minmax(0,1fr); }
  .paired .lane .outs { grid-row:1; grid-column:2; }
  .paired .lane:first-child strong,.paired .lane + .lane .name { grid-column:3; }
}
@container (max-width:312px) {
  .paired header { font-size:11px; }
  .paired header small { font-size:9px; }
  .paired .lane .outs { font-size:10px; gap:2px; }
  .paired .outs em { font-size:10px; padding:0 2px; }
}
</style>
