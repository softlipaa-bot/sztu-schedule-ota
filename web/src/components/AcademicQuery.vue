<script setup lang="ts">
import { computed, ref, onMounted, onBeforeUnmount, watch, nextTick } from "vue";
import AppIcon from "./AppIcon.vue";
import { detailTransition } from "@/lib/theme";
import "../styles/query.css";

type Kind = "exams" | "grades";
type Item = { code: string; title: string; term: string };
type Grade = Item & {
  score: string; grade: string; credits: number | string; hours: number | string; points: string;
  property: string; nature: string; assessment: string; examType: string; category?: string;
  mark?: string; retakeTerm?: string;
};
type Exam = Item & {
  date: string; start: string; end: string; room: string; teacher: string; session: string;
  type: string; when?: string; campus: string; examCampus: string; seat?: string; ticket?: string; note?: string;
};
type Summary = {
  count: number; totalCredits: string; credits: string; gpa: string; average: string;
  rank: string; students: string;
};
type Results = {
  terms: string[]; exams?: Exam[]; grades?: Grade[]; summary?: Summary;
  error?: string; cancelled?: boolean; activeTerm?: string; incomplete?: boolean; preview?: boolean;
  cached?: boolean; updatedAt?: number; memoryOnly?: boolean;
};
// 本地读写只由原生端负责。页面不向 Web 存储写入学生信息。
declare global {
  interface Window {
    AcademicBridge?: {
      load?: (kind: Kind, requestId: string, term: string) => void;
      query: (kind: Kind, requestId: string, term: string, manual: boolean) => void;
      cancel?: (id: string) => void;
      clearSaved?: () => void;
    };
    onAcademicCleared?: (ok: boolean) => void;
    onAcademicIdentityChanged?: () => void;
    onAcademicResult?: (requestId: string, json: string) => void;
  }
}
const props = defineProps<{ kind: Kind; term: string; tick: number }>();
const emit = defineEmits<{ close: [] }>();
const isGrades = props.kind === "grades";
const native = typeof window.AcademicBridge?.cancel === "function";
const title = isGrades ? "成绩查询" : "考试安排";
const result = ref<Results>({ terms: [] });
const loading = ref(false);
const error = ref("");
const term = ref(isGrades ? "" : props.term);
const search = ref("");
const nature = ref("");
const property = ref("");
const examType = ref("");
const order = ref("original");
const filterOpen = ref(false);
const hide = ref(false);
const selected = ref<{ title: string; sub: string; rows: [string,string | number | undefined][] } | null>(null);
const scroller = ref<HTMLElement | null>(null);
const pageHeading = ref<HTMLElement | null>(null);
const sheet = ref<HTMLElement | null>(null);
let previous: HTMLElement | null = null;
let request = "";
let timeout = 0;
let revealLoading = 0;
const waiting = ref(false);
const displaying = computed(() => !!result.value[props.kind] &&
  (!native || result.value.activeTerm === undefined || result.value.activeTerm === term.value));
const savedAt = computed(() => {
  if (!displaying.value || !result.value.updatedAt) return "";
  const d = new Date(result.value.updatedAt);
  const pad = (v: number) => String(v).padStart(2, "0");
  return d.getFullYear() + "/" + pad(d.getMonth()+1) + "/" + pad(d.getDate()) + " " + pad(d.getHours()) + ":" + pad(d.getMinutes());
});
function resetIdentity() {
  result.value = { terms: [] };
  selected.value = null;
  error.value = "";
  search.value = nature.value = property.value = examType.value = "";
}
function loadTerm() { refresh(false, true); }
function receive(id: string, json: string) {
  if (id !== request || !loading.value) return;
  clearTimeout(timeout);
  clearTimeout(revealLoading);
  waiting.value = false;
  loading.value = false;
  try {
    const parsed = JSON.parse(json) as Results;
    if (parsed.cancelled) {
      if (!result.value[props.kind]) emit("close");
      else if (result.value.activeTerm !== undefined) term.value = result.value.activeTerm;
      return;
    }
    if (parsed.error) {
      window.ScheduleBridge?.reportUi?.("query_error");
      if (result.value.activeTerm !== undefined) term.value = result.value.activeTerm;
      error.value = parsed.error;
      return;
    }
    if (!Array.isArray(parsed[props.kind]) || !Array.isArray(parsed.terms)) throw new Error();
    if (parsed.incomplete && displaying.value && result.value.updatedAt) {
      error.value = "教务返回的数据不完整，已保留上次结果。";
      return;
    }
    result.value = parsed;
    nextTick(() => window.ScheduleBridge?.reportUi?.(props.kind + "_rendered"));
    if (native && parsed.activeTerm !== undefined) term.value = parsed.activeTerm;
    if (!isGrades) examType.value = "";
    if (term.value && !parsed.terms.includes(term.value)) term.value = isGrades ? "" : parsed.terms[0] || "";
  } catch {
    if (result.value.activeTerm !== undefined) term.value = result.value.activeTerm;
    error.value = "教务数据格式有变化，请稍后重试。";
  }
}
function refresh(manual = false, localFirst = false) {
  if (loading.value) return;
  if (!window.AcademicBridge?.query) {
    error.value = "当前版本尚未连接教务查询服务。";
    return;
  }
  loading.value = true;
  error.value = "";
  request = props.kind + "-" + performance.now();
  revealLoading = window.setTimeout(() => { waiting.value = true; }, 160);
  if (!native) timeout = window.setTimeout(() => receive(request, JSON.stringify({error: "查询超时，请重试。"})), 20000);
  try {
    if (localFirst && window.AcademicBridge.load) window.AcademicBridge.load(props.kind, request, term.value);
    else window.AcademicBridge.query(props.kind, request, term.value, manual);
  }
  catch { receive(request, JSON.stringify({ error: "教务查询失败，请重试。" })); }
}
const grades = computed(() => result.value.grades || []);
const summary = computed(() => result.value.summary);
const filterCount = computed(() => Number(!!nature.value) + Number(!!property.value) + Number(order.value !== "original"));
const filtered = computed(() => {
  const q = search.value.trim().toLowerCase();
  const rows = grades.value.filter(c => (!term.value || c.term === term.value) &&
    (!nature.value || c.nature === nature.value) && (!property.value || c.property === property.value) &&
    (!q || (c.title + " " + c.code).toLowerCase().includes(q)));
  if (order.value !== "original") {
    const value = (s: string) => s.trim() && Number.isFinite(Number(s)) ? Number(s) : null;
    rows.sort((a,b) => {
      const x = value(a.score), y = value(b.score);
      if (x === null || y === null) return Number(x === null) - Number(y === null);
      return order.value === "desc" ? y-x : x-y;
    });
  }
  return rows;
});
function reset() {
  nature.value = property.value = search.value = "";
  order.value = "original";
  const former = term.value;
  term.value = "";
  if (native && former) loadTerm();
}
function masked(value?: string | number) {
  return hide.value ? "•••" : (value === undefined || value === "" ? "—" : value);
}
function gradeDetails(c: Grade) {
  selected.value = {
    title: c.title, sub: [c.term,c.code].join("  ·  "),
    rows: [["成绩", masked(c.score)], ["总评成绩", masked(c.grade)], ["绩点", masked(c.points)],
      ["学分", masked(c.credits)], ["总学时", c.hours], ["考核方式", c.assessment], ["考试性质", c.examType],
      ["课程属性", c.property], ["课程性质", c.nature], ["通选课类别", c.category],
      ["成绩标识", c.mark ? masked(c.mark) : ""], ["补重学期", c.retakeTerm]],
  };
}
const exams = computed(() => result.value.exams || []);
const examList = computed(() => exams.value.filter(e => (!term.value || e.term === term.value) &&
  (!examType.value || e.type === examType.value)).sort((a,b) => (a.date+a.start).localeCompare(b.date+b.start)));
function dateTime(c: Exam, hm: string) {
  return new Date(c.date + "T" + hm + ":00+08:00").getTime();
}
function day(c: Exam) {
  const dt = new Date(c.date + "T12:00:00");
  return isNaN(dt.getTime()) ? "" : "周" + "日一二三四五六"[dt.getDay()];
}
function finished(c: Exam) {
  void props.tick;
  return dateTime(c, c.end) <= Date.now();
}
const nextExam = computed(() => examList.value.find(c => Number.isFinite(dateTime(c,c.start)) &&
  dateTime(c,c.end) > dateTime(c,c.start) && !finished(c)));
const otherExams = computed(() => examList.value.filter(c => c !== nextExam.value));
const remaining = computed(() => {
  void props.tick;
  const c = nextExam.value;
  if (!c) return "";
  const now = Date.now();
  if (dateTime(c, c.start) <= now) return "考试中";
  const today = new Date(now + 8 * 3600000).toISOString().slice(0,10);
  const days = (Date.parse(c.date) - Date.parse(today)) / 86400000;
  return days === 0 ? "今天开考" : days === 1 ? "明天开考" : "还有 " + days + " 天";
});
function examDetails(c: Exam) {
  selected.value = {
    title: c.title, sub: c.start && c.end && c.date ? [c.date, day(c), c.start+" – "+c.end].join("  ·  ") : c.when || "考试时间待公布",
    rows: [["考场", c.room || "待公布"], ["座位号", c.seat || "未公布"], ["考试场次", c.session],
      ["授课教师", c.teacher], ["课程编号", c.code], ["学年学期", c.term], ["校区", c.campus],
      ["考试校区", c.examCampus], ["准考证号", c.ticket || "未公布"], ["备注", c.note]],
  };
}
function back() {
  if (selected.value) { selected.value = null; return true; }
  if (filterOpen.value) { filterOpen.value = false; return true; }
  return false;
}
defineExpose({ back });
watch([term,search,nature,property,order,examType], () => { if (scroller.value) scroller.value.scrollTop = 0; });
watch(selected, value => {
  if (value) previous = document.activeElement as HTMLElement | null;
});
// Android WebView 可能尝试把屏幕外的焦点滚入视口，等面板停稳后再聚焦。
function focusDetails() {
  if (selected.value) sheet.value?.focus({preventScroll: true});
}
function restoreFocus() {
  if (selected.value) return;
  if (previous?.isConnected && previous !== document.body) previous.focus({preventScroll: true});
  previous = null;
}
onMounted(() => {
  window.onAcademicResult = receive;
  window.onAcademicIdentityChanged = resetIdentity;
  pageHeading.value?.focus({preventScroll:true});
  loadTerm();
});
onBeforeUnmount(() => {
  clearTimeout(timeout);
  clearTimeout(revealLoading);
  if (window.onAcademicIdentityChanged === resetIdentity) delete window.onAcademicIdentityChanged;
  if (loading.value) window.AcademicBridge?.cancel?.(request);
  if (window.onAcademicResult === receive) delete window.onAcademicResult;
});
</script>

<template>
  <div class="query-view" role="dialog" aria-modal="true" :aria-label="title">
    <div class="query-frame" :inert="!!selected">
      <header class="query-top">
        <button class="icon-btn" aria-label="返回今日" @click="emit('close')"><AppIcon name="back"/></button>
        <div class="query-heading">
          <h1 ref="pageHeading" tabindex="-1">{{ title }}</h1>
          <span v-if="savedAt" class="query-stamp">{{ result.cached ? '本地记录' : '更新于' }} {{ savedAt }}</span>
        </div>
        <button class="icon-btn" aria-label="重新查询" :disabled="loading" @click="refresh()"><AppIcon name="refresh" :size="20" :class="{spin:waiting}"/></button>
      </header>
      <div class="query-content" ref="scroller" :aria-busy="loading">
        <p v-if="waiting && !displaying" class="notice" role="status">正在读取{{ isGrades ? "课程成绩" : "考试安排" }}…</p>
        <div v-if="error && !displaying" role="alert" class="state-card">
          <p class="state-title">暂时无法查询</p>
          <p class="state-desc">{{ error }}</p>
          <button class="btn btn-soft retry" @click="refresh()">重新查询</button>
          <button v-if="native" class="inline-link" @click="refresh(true)">打开教务原页</button>
        </div>
        <template v-if="displaying">
          <p v-if="error" class="update-warning" role="alert">更新未完成，仍显示上次结果。{{ error }}</p>
          <p v-if="result.memoryOnly" class="update-warning">本次结果未能保存到设备，关闭应用后可能需要重新查询。</p>
          <div class="query-picks">
            <label class="pick-term">
              <select v-model="term" aria-label="查询学期" :disabled="loading" @change="native && loadTerm()">
                <option v-if="isGrades || !native || !term" value="">{{ !isGrades && native ? "当前学期" : "全部学期" }}</option>
                <option v-for="id in result.terms" :key="id" :value="id">{{ id }}</option>
              </select><AppIcon name="down" :size="16"/>
            </label>
            <button v-if="isGrades" class="filter-toggle" :class="{on: filterOpen || filterCount}" :aria-expanded="filterOpen" @click="filterOpen = !filterOpen">
              <AppIcon name="filter" :size="17"/>筛选{{ filterCount ? ' (' + filterCount + ')' : '' }}
            </button>
            <label v-else class="pick-term">
              <select v-model="examType" aria-label="学期类别">
                <option value="">全部类别</option>
                <option v-for="v in new Set(exams.map(e=>e.type).filter(Boolean))" :key="v">{{ v }}</option>
              </select><AppIcon name="down" :size="16"/>
            </label>
          </div>
          <p v-if="native && result.incomplete" class="notice">结果可能不完整，可在教务原页查看更多记录。</p>
          <template v-if="isGrades">
            <div class="expand" :class="{expanded:filterOpen}" :inert="!filterOpen" :aria-hidden="!filterOpen">
              <div><div class="grade-filters">
              <label>课程性质<select v-model="nature"><option value="">全部</option><option v-for="v in new Set(grades.map(g=>g.nature))" :key="v">{{ v }}</option></select></label>
              <label>课程属性<select v-model="property"><option value="">全部</option><option v-for="v in new Set(grades.map(g=>g.property))" :key="v">{{ v }}</option></select></label>
              <label>排序方式<select v-model="order"><option value="original">教务顺序</option><option value="desc">成绩从高到低</option><option value="asc">成绩从低到高</option></select></label>
              <div class="filter-actions"><button @click="reset">重置</button><button class="btn btn-primary" @click="filterOpen = false">查看 {{ filtered.length }} 门</button></div>
              </div></div>
            </div>
            <div v-if="summary" class="blue-card grade-summary" :class="{masked:hide}">
              <svg class="ribbons" aria-hidden="true" viewBox="0 0 214 144" fill="none">
                <path v-for="i in 22" :key="i" :d="'M0 '+(130+i*2)+' Q67 '+(6+i*4)+' 120 '+(50+i*2)+' T240 '+(-30+i*5)" stroke="currentColor" stroke-width=".8"/>
              </svg>
              <div class="grade-main">
                <div><span>平均学分绩点</span><strong class="num">{{ masked(summary.gpa) }}</strong></div>
                <div class="rank"><span>专业排名</span><b class="num">{{ masked(summary.rank) }}<small> / {{ masked(summary.students) }}</small></b></div>
                <button class="privacy" :aria-label="hide ? '显示成绩' : '隐藏成绩'" @click="hide = !hide"><AppIcon :name="hide ? 'hide' : 'eye'" :size="18"/></button>
              </div>
              <div class="metrics">
                <div><span>已获学分</span><b>{{ masked(summary.credits) }}</b></div>
                <div><span>平均学分绩</span><b>{{ masked(summary.average) }}</b></div>
                <div><span>所修门数</span><b>{{ masked(summary.count) }}</b></div>
              </div>
            </div>
            <p class="scope" v-if="summary">{{ result.activeTerm || "全部学期" }}汇总 · 所修总学分 {{ masked(summary.totalCredits) }}</p>
            <label class="grade-search">
              <AppIcon name="search" :size="19"/>
              <input v-model="search" type="search" aria-label="搜索课程" placeholder="搜索课程名称或编号" />
            </label>
            <div class="section-head">
              <h2 class="section-title">课程成绩</h2>
              <span class="query-count">{{ result.incomplete ? (result.preview ? '截图可见 ' : '已加载 ') + grades.length + ' 门' : '' }}{{ search || term || filterCount ? ' · 匹配 ' + filtered.length + ' 门' : (!result.incomplete ? '共 ' + grades.length + ' 门' : '') }}</span>
            </div>
            <div v-if="filtered.length" class="record-list" :key="[term, nature, property, order, search].join('|')">
              <button v-for="(c,i) in filtered" :key="c.term+c.code+i" class="record grade-row" @click="gradeDetails(c)">
                <span class="cc-body"><span class="cc-name">{{ c.title }}</span>
                  <span class="cc-meta">{{ c.property || "课程" }} · {{ c.credits === "" ? "—" : c.credits }} 学分{{ c.points ? ' · 绩点 ' + masked(c.points) : '' }}</span>
                </span>
                <span class="score" :class="{pass:c.score === '通过'}">{{ masked(c.score) }}</span>
                <AppIcon class="row-arrow" name="next" :size="15"/>
              </button>
            </div>
            <div v-else class="state-card">
              <p class="state-title">{{ grades.length ? '没有匹配的成绩' : '暂未查询到成绩' }}</p>
              <p class="state-desc" v-if="result.incomplete">当前只检索已加载的课程。</p>
              <button v-if="grades.length" class="inline-link" @click="reset">清除筛选</button>
            </div>
          </template>
          <template v-else>
            <button v-if="nextExam" :key="nextExam.code+nextExam.date" class="blue-card exam-next" @click="examDetails(nextExam)">
              <span class="exam-intro">{{ remaining === "考试中" ? "当前考试" : "下一场考试" }}<span>{{ remaining }}</span></span>
              <strong>{{ nextExam.title }}</strong>
              <span class="exam-line num"><AppIcon name="time" :size="16"/>{{ nextExam.date }} {{ day(nextExam) }}　{{ nextExam.start }} – {{ nextExam.end }}</span>
              <span class="exam-place"><AppIcon name="pin" :size="18"/>{{ nextExam.room || '考场待公布' }}
                <span v-if="nextExam.seat">{{ nextExam.seat }} 号座</span><AppIcon name="next" :size="17"/>
              </span>
            </button>
            <div v-if="examList.length" class="section-head">
              <h2 class="section-title">{{ nextExam ? '其他场次' : '考试列表' }}</h2>
              <span class="query-count">共 {{ examList.length }} 场考试</span>
            </div>
            <div class="record-list" v-if="otherExams.length" :key="term+examType">
              <button v-for="e in otherExams" :key="e.code+e.date+e.start" class="record exam-row" :class="{past:finished(e)}" @click="examDetails(e)">
                <span class="exam-date"><strong>{{ e.date.slice(5).replace('-','/') || "待定" }}</strong><span>{{ day(e) }}</span></span>
                <span class="cc-body">
                  <span class="cc-name">{{ e.title }}</span>
                  <span class="exam-time num">{{ e.start && e.end ? e.start + " – " + e.end : e.when || "时间待定" }}<span v-if="finished(e)">已结束</span></span>
                  <span class="exam-room"><AppIcon name="pin" :size="14"/>{{ e.room || '考场待公布' }}</span>
                </span>
                <AppIcon class="row-arrow" name="next" :size="15"/>
              </button>
            </div>
            <div v-if="!examList.length" class="state-card"><p class="state-title">暂未查询到考试安排</p><p class="state-desc">可切换学期或类别，查看其他场次。</p></div>
            <p v-if="examList.length" class="scope">时间和考场以教务系统最新安排为准</p>
          </template>
          <p v-if="native && savedAt" class="scope">本地记录不会自动更新，点右上角刷新可获取最新信息。</p>
          <button v-if="native" class="inline-link source-link" :disabled="loading" @click="refresh(true)">打开教务原页<AppIcon name="next" :size="15"/></button>
        </template>
      </div>
    </div>
    <Transition name="detail" v-bind="detailTransition()" @after-enter="focusDetails" @after-leave="restoreFocus">
    <div class="sheet-root" v-if="selected">
      <div class="sheet-mask" @click="back"/>
      <div class="sheet-panel" role="dialog" :aria-label="selected.title" aria-modal="true" ref="sheet" tabindex="-1">
        <div class="sheet-handle"/>
        <h2 class="sheet-title">{{ selected.title }}</h2>
        <p class="sheet-sub">{{ selected.sub }}</p>
        <div class="sheet-rows">
          <div class="sheet-row" v-for="[k,v] in selected.rows" :key="k"><span class="k">{{ k }}</span><span class="v">{{ v === 0 ? 0 : v || '—' }}</span></div>
        </div>
        <button class="sheet-close" @click="back">关闭</button>
      </div>
    </div>
    </Transition>
  </div>
</template>
