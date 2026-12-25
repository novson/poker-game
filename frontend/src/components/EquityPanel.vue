<script setup>
defineProps({ duel:Object, viewer:String, street:String })
</script>

<template>
  <section class="equity-panel" aria-label="全押对决">
    <header>
      <strong>全押 · {{ street }}主池胜率</strong>
      <small>{{ duel.estimated ? '4000 次模拟估算' : '全部组合' }} · 平局按份额</small>
    </header>
    <div class="equity-grid" :class="{ multi:duel.rows.length > 2 }">
      <div v-for="row in duel.rows" :key="row.id" :class="{ self:row.id === viewer }">
        <span>{{ row.id === viewer ? '你' : row.name }}</span>
        <strong>{{ row.percent.toFixed(1) }}%</strong>
        <i><b :style="{ transform:'scaleX(' + row.percent / 100 + ')' }"></b></i>
      </div>
    </div>
  </section>
</template>

<style scoped>
.equity-panel { width:min(100%,740px); margin:auto; min-width:0; }
header { display:flex; align-items:center; justify-content:space-between; font-size:12px; color:#ffe1a0; }
small { font-size:10px; color:#bbd0c9; }
.equity-grid { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:7px 14px; margin-top:6px; }
.equity-grid.multi { grid-template-columns:repeat(3,minmax(0,1fr)); }
.equity-grid div { display:grid; grid-template-columns:minmax(0,1fr) auto; align-items:center; gap:3px; color:#f3c66d; }
.equity-grid .self { color:#73e9c3; }
span { color:#e5f5f1; font-size:12px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
strong { font-variant-numeric:tabular-nums; }
i { grid-column:1/-1; background:#ffffff1a; height:5px; border-radius:5px; overflow:hidden; }
b { display:block; width:100%; height:100%; background:currentColor; transform-origin:left; }
@media (prefers-reduced-motion:no-preference) { b { transition:transform .33s ease-out; } }
@media (max-width:480px) {
  .equity-grid { gap:5px 9px; font-size:14px; }
  .multi { font-size:12px; }
  .multi span { font-size:11px; }
}
</style>
