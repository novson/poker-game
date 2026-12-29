<script setup>
import { computed, ref, watch } from 'vue'
import { seatTitle, titleRules } from '../services/friendTitles'
const props = defineProps({ table:Object, viewer:String, awards: { type:Array, default:() => [] } })
const showTitles = computed(() => !props.table.privateTable && !props.table.tournament &&
  props.table.players.some(p => p.honors))
const dialog = ref(null)
const race = computed(() => props.table.tournament)
const field = computed(() => race.value?.field)
const short = chips => chips >= 10000 ? (chips/10000).toFixed(1).replace(/\.0$/, '') + '万' : chips
const rows = computed(() => [...props.table.players].sort((a,b) => {
  const rank = p => race.value?.places[p.id] ?? 0
  return rank(a) - rank(b) || b.chips - a.chips || a.seat - b.seat
}))
const hero = computed(() => rows.value.find(p => p.id === props.viewer))
const place = computed(() => race.value?.places[props.viewer])
const champion = computed(() => rows.value.find(p => p.id === race.value?.champion))
const title = computed(() => {
  if (!race.value) return '本桌战绩'
  if (field.value) return field.value.finalTable ? '决赛桌' : '900 人主赛'
  return race.value.format === 'MAIN' ? '深筹主赛' : '极速赛'
})
function open() { dialog.value?.showModal() }
defineExpose({ open })
watch(() => hero.value?.currentTurn, active => { if (active && dialog.value?.open) dialog.value.close() })
</script>

<template>
  <button v-if="race" class="race-strip" @click="open" aria-label="查看锦标赛排名和升盲">
    <span><strong>♛ {{ title }} · L{{ race.level }}</strong>
      <b>{{ short(table.smallBlind) }}/{{ short(table.bigBlind) }} · 前注 {{ short(race.ante) }}</b></span>
    <span v-if="champion"><strong>冠军 · {{ champion.id === viewer ? '你' : champion.nickname }}</strong><b>你第 {{ place }} 名 · 总榜 ›</b></span>
    <span v-else-if="field"><strong>{{ table.handNumber <= 1 && table.phase !== 'SHOWDOWN' ? '开赛' : '第 ' + (place || field.rank) + ' 名' }} · {{ race.alive }} 人在赛 ›</strong>
      <b>{{ field.finalTable ? '正常节奏' : field.tables + ' 桌' }} · {{ race.remaining < 0 ? '末级' : race.remaining ? race.remaining + ' 手升盲' : '下手升盲' }}</b></span>
    <span v-else><strong>{{ place ? '你第 ' + place + ' 名' : race.alive + ' 人在赛' }} · 排名 ›</strong>
      <b>{{ race.remaining < 0 ? '最终级别' : race.remaining ? '还剩 ' + race.remaining + ' 手升盲' : '下手升盲' }}</b></span>
  </button>
  <dialog class="poker-dialog standings" ref="dialog" :aria-label="title">
    <header><h2>♛ {{ title }}</h2><button aria-label="关闭排名" @click="dialog.close()">×</button></header>
    <template v-if="race">
      <div class="level-line">
        <strong v-if="champion">{{ champion.nickname }} 夺冠 · 你第 {{ place }} 名</strong>
        <strong v-else>第 {{ race.level }} 级 · {{ race.alive }}/{{ field?.entrants || table.maxPlayers }} 人在赛</strong>
        <small v-if="field" class="field-summary">{{ field.tables }} 桌 · {{ place ? '最终' : '全场' }}第 {{ place || field.rank }} 名 · 平均 {{ field.average.toLocaleString('zh-CN') }} 筹码</small>
        <small>{{ table.smallBlind }}/{{ table.bigBlind }} · 大盲前注 {{ race.ante }} · 每 {{ race.interval }} 手升盲</small>
        <small v-if="race.remaining >= 0">下一级 {{ race.nextSmall }}/{{ race.nextBig }} · {{ race.remaining ? '还剩 ' + race.remaining + ' 手' : '下一手生效' }}</small>
        <small v-if="hero">你的筹码 {{ (hero.chips / table.bigBlind).toFixed(1) }} BB · 峰值 {{ Math.max(hero.chips,hero.form?.peak || hero.buyIn || 0) }}</small>
      </div>
      <progress v-if="race.remaining >= 0" :value="race.interval-race.remaining" :max="race.interval"></progress>
    </template>
    <details v-if="field && !field.finalTable" class="leaders">
      <summary>全场筹码榜 · 前九名</summary>
      <small>按最近一次结算排名，同筹码并列。</small>
      <div v-for="(row,i) in field.leaders" :key="i"><b>{{ row.rank }}</b><span>{{ row.nickname }}</span>
        <strong>{{ row.chips.toLocaleString('zh-CN') }}</strong></div>
    </details>
    <section v-if="showTitles" class="friend-titles">
      <h3>本桌趣味称号</h3>
      <div v-for="award in awards" :key="award.key" class="honor">
        <strong><i aria-hidden="true">{{ award.icon }}</i>{{ award.name }}</strong>
        <span>{{ award.leaders.map(p => p.id === viewer ? '你' : p.nickname).join('、') }}</span>
        <b>{{ award.result }}</b>
      </div>
      <details>
        <summary>{{ awards.length ? '称号规则' : '还没有人上榜，查看称号规则' }}</summary>
        <small>在桌玩家各项最高者上榜，允许并列和一人多项。</small>
        <div v-for="rule in titleRules" :key="rule.key" class="honor-rule">
          <b>{{ rule.name }}</b><span>{{ rule.rule }}</span>
        </div>
      </details>
    </section>
    <h3 v-if="field">本桌战绩</h3>
    <div class="rank-list">
      <div class="rank-head"><span>#</span><span>玩家 / 称号</span><span>筹码</span><span>赢 / 手</span></div>
      <div v-for="(p,i) in rows" :key="p.id" :class="{ self:p.id===viewer, out:race?.places[p.id]>1 }">
        <strong>{{ race?.places[p.id] ?? (field ? '–' : i+1) }}</strong>
        <span>{{ p.nickname }}<small v-if="seatTitle(awards, p)">{{ seatTitle(awards, p) }}</small></span>
        <strong>{{ race?.places[p.id] > 1 ? '已淘汰' : p.chips }}</strong>
        <span>{{ p.form?.wins ?? 0 }}/{{ p.form?.played ?? 0 }}</span>
      </div>
    </div>
    <p v-if="table.privateTable && hero?.form">AI 观察 · 最近 {{ hero.form.sample }} 手，你有 {{ hero.form.raises }} 手加注、{{ hero.form.folds }} 手弃牌、{{ hero.form.shoves }} 手全押。满 4 手后，对手会按各自性格调整打法。</p>
    <template v-if="race?.highlights.length">
      <h3>{{ field ? '本桌最大底池' : '最大底池' }}</h3>
      <p v-for="h in race.highlights" :key="h.hand">第 {{ h.hand }} 手 · 底池 {{ h.pot }}<br>{{ h.result }}</p>
    </template>
    <small v-if="race">同手出局按开局筹码排名，同筹码并列。比赛筹码不计入账号金币。</small>
  </dialog>
</template>
<style scoped>
.race-strip { width:min(780px,calc(100% - 136px)); margin:0 auto 4px; min-height:49px; border:1px solid #a4854e88;
  flex:none; display:flex; justify-content:space-between; color:#ffdd95; padding:5px 16px; text-align:left;
  border-radius:11px; background:linear-gradient(100deg,#423728,#12332b 65%,#122d28); }
.race-strip span { display:grid; font-size:13px; gap:2px; min-width:0; }
.race-strip span+span {text-align:right}
.race-strip strong { white-space:nowrap; text-overflow:ellipsis; overflow:hidden; }
.race-strip b { font-size:11px; color:#d7e4d9; font-weight:500; white-space:nowrap }
.standings { width:min(450px,94vw); max-height:86dvh; overflow:auto; padding-top:0; }
header { position:sticky; top:0; z-index:1; background:#112621; display:flex; align-items:center; justify-content:space-between; padding:12px 0; }
header button { width:38px; height:38px; font-size:18px; }
h2,h3 { margin:0; color:#ffdc90; font-size:18px; }
.friend-titles {
  padding:12px; border:1px solid #dbb96755; border-radius:12px;
  background:linear-gradient(120deg,#40382199,#173930 70%);
}
.friend-titles h3 { font-size:15px; margin-bottom:5px; }
.honor,.honor-rule { display:grid; grid-template-columns:auto minmax(0,1fr) auto; align-items:center;
  gap:10px; padding:7px 0; font-size:13px; border-bottom:1px solid #ffffff12; }
.honor strong { display:flex; gap:5px; align-items:center; color:#ffdd91; min-width:7em; }
.honor i { display:grid; place-items:center; width:20px; height:20px; color:#ffdc87;
  background:#141b1777; border-radius:50%; font:700 15px/1 serif; }
.honor:nth-child(odd) i { color:#ffa88e; }
.honor span { overflow-wrap:anywhere; }
.honor b { color:#94eaca; font-variant-numeric:tabular-nums; }
.friend-titles details { border:0; padding:0; margin:8px 0 0; }
.friend-titles summary { font-size:12px; color:#c0d2c7; }
.friend-titles small { display:block; margin-top:8px; }
.honor-rule { grid-template-columns:5.2em 1fr; font-size:12px; line-height:1.5; color:#d9e6de; }
.level-line { display:grid; gap:4px; font-size:14px; }
progress { width:100%; height:6px; accent-color:#e9bf68; }
.rank-list { margin:12px 0; }
.rank-list > div { display:grid; grid-template-columns:26px 1fr 72px 54px; gap:4px; align-items:center; font-size:13px;
  padding:7px 4px; border-top:1px solid #ffffff18; font-variant-numeric:tabular-nums; }
.rank-list > div > :nth-child(n+3) { text-align:right; }
.rank-list span { overflow-wrap:anywhere }
.rank-list small { display:block; color:#e9be76; }
.self { background:#23645755; color:#91eacc; }
.rank-list .rank-head,.out,small,p { color:#bbcbc2; font-size:12px; line-height:1.6; }
@media(max-width:700px) {
  .race-strip { width:calc(100% - 12px); margin-inline:6px; padding:5px calc(8px + var(--social-space) + var(--strategy-space)) 5px 9px; }
  .race-strip span { font-size:11px; }
  .race-strip b { font-size:10px; }
}
details { margin:12px 0; padding:9px; border:1px solid #b69a5b55; border-radius:8px; }
summary,.field-summary { color:#f9ce7d; font-size:13px; cursor:pointer; }
.leaders div { display:grid; grid-template-columns:24px 1fr auto; padding:4px; font-size:12px; }
.leaders div b { color:#edc57b; }
.final-table .race-strip { background:linear-gradient(115deg,#ad803c,#3c2715 58%,#563614); border-color:#edc987; color:#fff3cc; }
</style>
