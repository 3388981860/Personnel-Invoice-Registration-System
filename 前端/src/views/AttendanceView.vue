<template>
  <div class="fill-page">
    <div class="panel">
      <div class="panel-hd">
        <el-radio-group v-model="tab" size="small" style="margin-right:12px">
          <el-radio-button value="today">今日</el-radio-button>
          <el-radio-button value="month">月度</el-radio-button>
          <el-radio-button value="records">打卡明细</el-radio-button>
        </el-radio-group>
        <span>{{ tab === 'today' ? '今日考勤' : tab === 'month' ? '月度统计' : '打卡明细' }}</span>
        <span class="sub">{{ data.date }} {{ data.weekday }}
          <span v-if="data.weekend" class="rest-tag">休息日</span>
        </span>
        <span v-if="tab === 'today'" class="sub" style="margin-left:8px">同步于 {{ shortTime(data.synced_at) }}</span>
        <div style="margin-left:auto;display:flex;gap:8px">
          <el-button size="small" :loading="loading" @click="load(true)">刷新</el-button>
        </div>
      </div>

      <template v-if="tab === 'today'">
      <el-row :gutter="12" class="kpi-row">
        <el-col :span="6">
          <div class="kpi"><div class="kpi-label">应到</div><div class="kpi-num">{{ data.total }}</div></div>
        </el-col>
        <el-col :span="6">
          <div class="kpi ok"><div class="kpi-label">已打卡</div><div class="kpi-num">{{ data.checked }}</div></div>
        </el-col>
        <el-col :span="6">
          <div class="kpi warn"><div class="kpi-label">迟到</div><div class="kpi-num">{{ data.late }}</div></div>
        </el-col>
        <el-col :span="6">
          <div class="kpi danger"><div class="kpi-label">未打卡</div><div class="kpi-num">{{ data.absent }}</div></div>
        </el-col>
      </el-row>

      <el-table :data="data.rows" v-loading="loading" size="small"
                class="att-table"
                empty-text="还没有打卡数据，点右上角「刷新」">
        <el-table-column label="姓名" width="120">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click.stop="openPerson(row.name, null, 'day')">
              {{ row.name }}
            </el-link>
          </template>
        </el-table-column>
        <el-table-column label="上班打卡" width="170">
          <template #default="{ row }">
            <span v-if="row.on_duty" class="mono">{{ row.on_duty.slice(11) }}</span>
            <span v-else class="text-muted">—</span>
            <el-tag v-if="row.on_result && row.on_result !== '正常'" size="small"
                    :type="row.on_result.includes('迟到') ? 'warning' : 'info'"
                    style="margin-left:6px">{{ row.on_result }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="下班打卡" width="170">
          <template #default="{ row }">
            <span v-if="row.off_duty" class="mono">{{ row.off_duty.slice(11) }}</span>
            <span v-else class="text-muted">—</span>
            <el-tag v-if="row.off_result && row.off_result !== '正常'" size="small"
                    :type="row.off_result.includes('早退') ? 'warning' : 'info'"
                    style="margin-left:6px">{{ row.off_result }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="address" label="打卡地点" min-width="220" show-overflow-tooltip />
      </el-table>
      </template>

      <!-- 月度统计 -->
      <template v-else-if="tab === 'month'">
        <div class="month-bar">
          <el-date-picker v-model="month" type="month" value-format="YYYY-MM"
                          :clearable="false" style="width:140px" @change="loadMonth" />
          <el-button size="small" :loading="syncing" @click="syncMonth">同步本月数据</el-button>
          <el-button size="small" type="primary" plain :loading="exporting" @click="exportMonth">导出 Excel</el-button>
          <el-button size="small" @click="openCalendar">工作日设置</el-button>
          <el-button size="small" @click="openExempt">免考勤人员</el-button>
          <el-button size="small" :loading="reminding" @click="sendRemind">发未打卡提醒</el-button>
          <span class="text-muted" style="font-size:12px">
            应出勤 {{ monthData.workdays }} 天
            <span v-if="monthData.syncing" style="margin-left:8px;color:#E6A23C">
              正在同步 {{ jobPercent }}%（可以先去忙别的）
            </span>
          </span>
        </div>

        <el-table :data="monthData.rows" v-loading="monthLoading" size="small"
                  class="att-table"
                  empty-text="这个月还没有数据，点「同步本月数据」">
          <el-table-column label="姓名" min-width="140">
            <template #default="{ row }">
              <el-link type="primary" :underline="false" @click.stop="openPerson(row.name, month)">
                {{ row.name }}
              </el-link>
            </template>
          </el-table-column>
          <el-table-column prop="attended" label="出勤" min-width="100" align="center" />
          <el-table-column prop="late" label="迟到" min-width="100" align="center">
            <template #default="{ row }">
              <span :class="{ 'bad': row.late > 0 }">{{ row.late }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="early" label="早退" min-width="100" align="center" />
          <el-table-column prop="leave_days" label="请假" min-width="100" align="center" />
          <el-table-column prop="fix_days" label="补卡" min-width="100" align="center" />
          <el-table-column prop="absent" label="缺卡" min-width="100" align="center">
            <template #default="{ row }">
              <span :class="{ 'bad': row.absent > 0 }">{{ row.absent }}</span>
            </template>
          </el-table-column>
          <el-table-column label="出勤率" min-width="110" align="center">
            <template #default="{ row }">
              <span :class="{ 'bad': row.rate < 80 }">{{ row.rate }}%</span>
            </template>
          </el-table-column>
        </el-table>
      </template>

      <!-- 打卡明细 -->
      <template v-if="tab === 'records'">
        <div class="rec-bar">
          <el-select v-model="recName" placeholder="全部人员" clearable filterable
                     size="small" style="width:150px" @change="loadRecords">
            <el-option v-for="n in recNames" :key="n" :label="n" :value="n" />
          </el-select>
          <el-date-picker
            v-model="recRange" type="daterange" size="small"
            value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期"
            style="width:230px;flex:none" @change="loadRecords"
          />
          <el-checkbox v-model="recShowRest" size="small" @change="loadRecords">显示休息日</el-checkbox>
          <el-button size="small" @click="loadRecords">查询</el-button>
          <el-button size="small" type="primary" plain @click="exportRecords">导出 Excel</el-button>
          <span class="rec-sum">
            共 <b>{{ recSummary.total }}</b> 条 ·
            正常 <b class="ok">{{ recSummary.normal }}</b> ·
            迟到 <b class="warn">{{ recSummary.late }}</b> ·
            缺卡 <b class="bad">{{ recSummary.absent }}</b> ·
            请假 <b>{{ recSummary.leave }}</b>
          </span>
        </div>
        <el-table :data="recRows" v-loading="recLoading" size="small" border stripe
                  class="att-table" empty-text="这个时间段没有记录">
          <el-table-column prop="work_date" label="日期" width="120" />
          <el-table-column prop="weekday" label="星期" width="80" align="center" />
          <el-table-column label="姓名" width="100">
            <template #default="{ row }">
              <el-link type="primary" :underline="false" @click.stop="openPerson(row.name)">
                {{ row.name }}
              </el-link>
            </template>
          </el-table-column>
          <el-table-column label="上班打卡" width="120">
            <template #default="{ row }">
              <span class="mono">{{ row.on_time || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="下班打卡" width="120">
            <template #default="{ row }">
              <span class="mono">{{ row.off_time || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="row.status === 'normal' ? 'success'
                : row.status === 'late' ? 'warning'
                : row.status === 'absent' ? 'danger'
                : row.status === 'leave' ? 'primary' : 'info'">
                {{ row.status_text }}
              </el-tag>
              <el-tag v-if="row.approval_note && row.approval_note !== row.status_text"
                      size="small" type="info" effect="plain" style="margin-left:4px">
                {{ row.approval_note }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="打卡地点" min-width="260" show-overflow-tooltip>
            <template #default="{ row }">
              <span v-if="row.address">{{ row.address }}</span>
              <span v-else class="text-muted">—</span>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </div>

    <!-- 个人考勤 -->
    <el-drawer v-model="personDlg" :title="'个人考勤 · ' + personName" size="560px" direction="rtl">
      <div class="per-wrap">
        <div class="per-bar">
          <el-radio-group v-model="personSpan" size="small" @change="loadPerson">
            <el-radio-button value="day">日</el-radio-button>
            <el-radio-button value="week">周</el-radio-button>
            <el-radio-button value="month">月</el-radio-button>
          </el-radio-group>
          <span class="per-range">{{ personFrom }} ~ {{ personTo }}</span>
        </div>

        <!-- 周：选第几周（未来的周不可点） -->
        <div v-if="personSpan === 'week'" class="per-chips">
          <el-button
            v-for="w in monthWeeks" :key="w.idx"
            size="small"
            :type="personWeek === w.idx ? 'primary' : 'default'"
            :disabled="w.future"
            :plain="personWeek !== w.idx"
            @click="pickWeek(w)"
          >
            第{{ ['一', '二', '三', '四', '五', '六'][w.idx - 1] }}周
            <span class="chip-sub">{{ w.label }}</span>
          </el-button>
        </div>

        <!-- 月：最近 6 个月 -->
        <div v-if="personSpan === 'month'" class="per-chips">
          <el-button
            v-for="m in recentMonths" :key="m.value"
            size="small"
            :type="personMonth === m.value ? 'primary' : 'default'"
            :disabled="m.future"
            :plain="personMonth !== m.value"
            @click="pickMonth(m)"
          >
            {{ m.label }}
          </el-button>
        </div>

        <!-- 日：钉钉样式的月历 + 当日明细 -->
        <template v-if="personSpan === 'day'">
          <div class="cal-head">
            <b>{{ calYear }}年{{ calMonth }}月</b>
            <span class="cal-back" @click="backToToday">回到今天</span>
          </div>
          <div class="cal-grid">
            <div v-for="w in ['日', '一', '二', '三', '四', '五', '六']" :key="'h' + w" class="cal-wd">{{ w }}</div>
            <div v-for="(c, i) in calCells" :key="i" class="cal-cell"
                 :class="{ blank: !c.day, today: c.isToday, sel: c.date === personDate }"
                 @click="c.day && pickDay(c.date)">
              <span v-if="c.day" class="cal-day">{{ c.day }}</span>
              <i v-if="c.dot" class="cal-dot"></i>
            </div>
          </div>

          <div class="day-sum">
            <div class="ds-line">
              <span class="ds-k">当日班次</span>
              <span class="ds-v">固定上下班 默认班次 {{ dayDetail.shift || '08:30-17:00' }}</span>
            </div>
            <div class="ds-line">
              <span class="ds-k">出勤统计</span>
              <span class="ds-v">
                打卡 {{ dayDetail.punchCount || 0 }} 次，时长 {{ dayDetail.spanHours || 0 }} 小时
                <template v-if="dayDetail.overtime"> ，加班 {{ dayDetail.overtime }} 小时</template>
              </span>
            </div>
          </div>

          <div v-if="dayDetail.punches && dayDetail.punches.length" class="punch-list">
            <div v-for="(p, i) in dayDetail.punches" :key="i" class="punch-row">
              <i class="punch-dot"></i>
              <div class="punch-main">
                <div class="punch-title">
                  <b>{{ p.type }} {{ (p.time || '').slice(11, 16) }}</b>
                  <el-tag v-if="p.result && p.result !== 'Normal'" size="small" type="info" effect="plain">
                    {{ punchResultText(p.result) }}
                  </el-tag>
                </div>
                <div v-if="i > 0 && p.type === '上班'" class="punch-note">
                  已经打过卡了，上班时间以最早打卡时间为准
                </div>
                <div v-if="p.address" class="punch-addr">📍 {{ p.address }}</div>
              </div>
            </div>
          </div>
          <div v-else class="punch-empty">
            {{ dayDetail.status === '休息' ? '当天休息' : dayDetail.status === '请假' ? '当天请假' : '当天没有打卡记录' }}
          </div>

          <div class="day-foot">统计截至 {{ dayStamp }}</div>
        </template>

        <div v-if="personSpan !== 'day'" class="per-grid">
          <div class="per-cell"><b>{{ person.summary.avgHours }}</b><span>平均工时</span></div>
          <div class="per-cell"><b>{{ person.summary.attendDays }}</b><span>出勤天数</span></div>
          <div class="per-cell"><b>{{ person.summary.shifts }}</b><span>出勤班次</span></div>
          <div class="per-cell"><b>{{ person.summary.restDays }}</b><span>休息天数</span></div>
          <div class="per-cell" :class="{ warn: person.summary.late > 0 }">
            <b>{{ person.summary.late }}</b><span>迟到</span>
          </div>
          <div class="per-cell" :class="{ warn: person.summary.early > 0 }">
            <b>{{ person.summary.early }}</b><span>早退</span>
          </div>
          <div class="per-cell" :class="{ bad: person.summary.miss > 0 }">
            <b>{{ person.summary.miss }}</b><span>缺卡</span>
          </div>
          <div class="per-cell" :class="{ bad: person.summary.absent > 0 }">
            <b>{{ person.summary.absent }}</b><span>旷工</span>
          </div>
          <div class="per-cell"><b>{{ person.summary.leave }}</b><span>请假</span></div>
        </div>

        <div v-if="personSpan !== 'day'" class="per-list">
          <div v-for="d in person.days" :key="d.date" class="per-row">
            <span class="per-date">{{ d.date }} {{ d.weekday }}</span>
            <span class="per-time">
              <template v-if="d.on_time || d.off_time">
                {{ d.on_time || '—' }}<template v-if="d.off_time"> → {{ d.off_time }}</template>
              </template>
              <template v-else>—</template>
            </span>
            <el-tag size="small" :type="d.status === '正常' ? 'success'
              : d.status === '迟到' ? 'warning'
              : d.status === '旷工' || d.status === '缺卡' ? 'danger' : 'info'">
              {{ d.status }}
            </el-tag>
            <span class="per-hours">{{ d.hours ? d.hours + ' 小时' : '' }}</span>
          </div>
        </div>
      </div>
    </el-drawer>

    <!-- 免考勤人员 -->
    <el-dialog v-model="exemptDlg" title="免考勤人员" width="560px" append-to-body>
      <div class="text-muted" style="font-size:12.5px;margin-bottom:12px">
        勾上的人不参与考勤统计，也不会收到「未打卡」提醒。适合外包、兼职、不打卡的岗位。
      </div>
      <el-input v-model="exemptKw" placeholder="搜索姓名" size="small" clearable
                style="width:200px;margin-bottom:10px" />
      <div class="exempt-list">
        <div v-for="m in filteredMembers" :key="m.userid" class="exempt-item">
          <el-checkbox :model-value="m.exempt" @change="toggleExempt(m)">
            {{ m.name }}
            <span v-if="m.mobile" class="text-muted" style="font-size:11px">· {{ m.mobile }}</span>
          </el-checkbox>
        </div>
        <div v-if="!filteredMembers.length" class="text-muted" style="padding:16px 0;text-align:center">
          没有这个人
        </div>
      </div>
      <template #footer>
        <span class="text-muted" style="margin-right:auto;font-size:12px">
          已免考勤 {{ exemptCount }} 人
        </span>
        <el-button @click="exemptDlg = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 工作日设置 -->
    <el-dialog v-model="calDlg" title="工作日设置" width="820px" append-to-body>
      <div class="cal-bar">
        <el-select v-model="holidayJump" placeholder="假期" clearable
                   style="width:130px" @change="jumpToHoliday">
          <el-option v-for="h in holidayList" :key="h.date"
                     :label="h.name + ' · ' + h.date.slice(5)" :value="h.date" />
        </el-select>
        <el-button size="small" :loading="calSyncing" @click="syncHolidays">同步国家节假日</el-button>
        <span class="text-muted" style="font-size:12px">
          点日期格切换 工作日 ↔ 休息日；虚线框是自动同步的，实线框是你手动标的
        </span>
      </div>

      <el-calendar v-model="calCursor">
        <template #date-cell="{ data }">
          <div class="cal-cell" :class="cellClass(data)" @click.stop="toggleDay(data)">
            <div class="cal-cell-top">
              <span class="cal-cell-day">{{ Number(data.day.slice(-2)) }}</span>
              <span v-if="isToday(data.day)" class="cal-cell-today">今</span>
            </div>
            <div v-if="markOf(data.day)" class="cal-cell-name">{{ markOf(data.day).name }}</div>
            <div v-else class="cal-cell-lunar">{{ lunarOf(data.day) }}</div>
          </div>
        </template>
      </el-calendar>

      <template #footer>
        <span class="text-muted" style="margin-right:auto;font-size:12px">
          本月工作日 {{ monthWorkdayCount }} 天
        </span>
        <el-button @click="calDlg = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api'
import { Solar } from 'lunar-javascript'

const tab = ref('today')

/* ---------------- 打卡明细 ---------------- */
const recRows = ref([])
const recNames = ref([])
const recLoading = ref(false)
const recName = ref('')
const recShowRest = ref(false)      // 默认不显示休息日
const recRange = ref([])
const recSummary = reactive({ total: 0, normal: 0, late: 0, absent: 0, leave: 0 })

async function loadRecords() {
  recLoading.value = true
  try {
    const q = { rest: recShowRest.value ? 'true' : 'false' }
    if (recName.value) q.name = recName.value
    if (recRange.value && recRange.value.length === 2) {
      q.from = recRange.value[0]
      q.to = recRange.value[1]
    }
    const r = await api.attendanceRecords(q)
    recRows.value = r.rows || []
    recNames.value = r.names || []
    Object.assign(recSummary, r.summary || {})
  } catch (e) {
    ElMessage.error(e.message || '读取打卡明细失败')
  } finally {
    recLoading.value = false
  }
}

/* ---------------- 个人考勤 ---------------- */
const personDlg = ref(false)
const personName = ref('')
const personSpan = ref('month')
const personFrom = ref('')
const personTo = ref('')
const person = reactive({
  summary: { avgHours: 0, attendDays: 0, shifts: 0, restDays: 0, late: 0, early: 0, miss: 0, absent: 0, outside: 0, leave: 0 },
  days: []
})

const isoOf = (d) => d.getFullYear() + '-' +
  String(d.getMonth() + 1).padStart(2, '0') + '-' +
  String(d.getDate()).padStart(2, '0')

function todayDate() {
  const n = new Date()
  return new Date(n.getFullYear(), n.getMonth(), n.getDate())
}

/** 当前选中的月份（YYYY-MM），周/月视图都在这个月里选 */
const personMonth = ref(isoOf(new Date()).slice(0, 7))
const personWeek = ref(1)

/** 这个月按自然周（周一起）切分：第 1 周从 1 号所在的周一开始 */
function weeksOfMonth(ym) {
  const [y, m] = String(ym).split('-').map(Number)
  const first = new Date(y, m - 1, 1)
  const last = new Date(y, m, 0)
  const mon = new Date(first)
  mon.setDate(first.getDate() - ((first.getDay() + 6) % 7))
  const out = []
  let idx = 1
  for (let d = new Date(mon); d <= last; d.setDate(d.getDate() + 7)) {
    const s = new Date(d)
    const e = new Date(d)
    e.setDate(s.getDate() + 6)
    const s2 = s < first ? first : s
    const e2 = e > last ? last : e
    out.push({
      idx,
      from: isoOf(s2),
      to: isoOf(e2),
      label: isoOf(s2).slice(5) + '~' + isoOf(e2).slice(5),
      future: s2 > todayDate()
    })
    idx++
  }
  return out
}

const monthWeeks = computed(() => weeksOfMonth(personMonth.value))

/** 最近 6 个月（含本月），未来不出现 */
const recentMonths = computed(() => {
  const now = todayDate()
  const out = []
  for (let i = 5; i >= 0; i--) {
    const d = new Date(now.getFullYear(), now.getMonth() - i, 1)
    const ym = isoOf(d).slice(0, 7)
    out.push({
      value: ym,
      label: (d.getMonth() + 1) + '月',
      future: false
    })
  }
  return out
})

function spanRange(span) {
  const today = todayDate()
  if (span === 'day') return [isoOf(today), isoOf(today)]
  if (span === 'week') {
    const w = monthWeeks.value.find((x) => x.idx === personWeek.value)
    if (w) return [w.from, w.to]
    return [isoOf(today), isoOf(today)]
  }
  const [y, m] = String(personMonth.value).split('-').map(Number)
  return [isoOf(new Date(y, m - 1, 1)), isoOf(new Date(y, m, 0))]
}

function pickWeek(w) {
  if (w.future) return
  personWeek.value = w.idx
  personFrom.value = w.from
  personTo.value = w.to
  loadPersonRange(w.from, w.to)
}

function pickMonth(m) {
  personMonth.value = m.value
  const [y, mo] = m.value.split('-').map(Number)
  const f = isoOf(new Date(y, mo - 1, 1))
  const t2 = isoOf(new Date(y, mo, 0))
  // 月份切过去的同时，把周重置到该月第一周
  personWeek.value = 1
  personFrom.value = f
  personTo.value = t2
  loadPersonRange(f, t2)
}

async function openPerson(name, monthStr, span) {
  personName.value = name
  personDlg.value = true
  if (span) {
    personSpan.value = span
  }
  if (monthStr) {
    personMonth.value = String(monthStr).slice(0, 7)
    personSpan.value = 'month'
  } else if (!personMonth.value) {
    personMonth.value = isoOf(new Date()).slice(0, 7)
  }
  // 周：默认选中「当前这一周」
  if (personSpan.value === 'week') {
    const today = isoOf(todayDate())
    const cur = monthWeeks.value.find((w) => today >= w.from && today <= w.to)
    personWeek.value = cur ? cur.idx : 1
  }
  await loadPerson()
}

async function loadPersonRange(f, t2) {
  try {
    const r = await api.attendancePerson({ name: personName.value, from: f, to: t2 })
    Object.assign(person.summary, r.summary || {})
    person.days = r.days || []
  } catch (e) {
    ElMessage.error(e.message || '读取个人考勤失败')
  }
}

/* ---------- 日视图：月历 ---------- */
const personDate = ref(isoOf(new Date()))
const dayStamp = ref('')

const calYear = computed(() => Number(personDate.value.slice(0, 4)))
const calMonth = computed(() => Number(personDate.value.slice(5, 7)))

/** 当月日历格子（周日开头），带「有没有打卡」的小圆点 */
const calCells = computed(() => {
  const y = calYear.value
  const m = calMonth.value
  const first = new Date(y, m - 1, 1)
  const last = new Date(y, m, 0)
  const lead = first.getDay()                    // 周日=0
  const todayStr = isoOf(todayDate())
  const dotSet = new Set((person.days || []).filter((d) => d.punches && d.punches.length).map((d) => d.date))
  const cells = []
  for (let i = 0; i < lead; i++) cells.push({ day: null })
  for (let d = 1; d <= last.getDate(); d++) {
    const date = isoOf(new Date(y, m - 1, d))
    cells.push({ day: d, date, isToday: date === todayStr, dot: dotSet.has(date) })
  }
  while (cells.length % 7 !== 0) cells.push({ day: null })
  return cells
})

const dayDetail = computed(() => {
  const d = (person.days || []).find((x) => x.date === personDate.value)
  return d || { punches: [], punchCount: 0, spanHours: 0, overtime: 0, status: '' }
})

function punchResultText(r) {
  if (r === 'Normal') return '正常'
  if (r === 'Late') return '迟到'
  if (r === 'SeriousLate') return '严重迟到'
  if (r === 'Early') return '早退'
  if (r === 'Absenteeism') return '旷工'
  if (r === 'NotSigned') return '未打卡'
  if (r === 'Outside') return '外勤'
  return r
}

function pickDay(date) {
  personDate.value = date
  // 跨月时重新拉整个月，保证圆点和明细都对
  if (date.slice(0, 7) !== personMonth.value) {
    personMonth.value = date.slice(0, 7)
    loadMonthForDay()
  }
}

async function loadMonthForDay() {
  const [y, m] = personMonth.value.split('-').map(Number)
  const f = isoOf(new Date(y, m - 1, 1))
  const t2 = isoOf(new Date(y, m, 0))
  personFrom.value = f
  personTo.value = t2
  await loadPersonRange(f, t2)
}

function backToToday() {
  personDate.value = isoOf(todayDate())
  personMonth.value = personDate.value.slice(0, 7)
  loadMonthForDay()
}

async function loadPerson() {
  if (personSpan.value === 'day') {
    // 日视图需要整月数据：画月历圆点 + 算当天明细
    personDate.value = personDate.value || isoOf(todayDate())
    personMonth.value = personDate.value.slice(0, 7)
    dayStamp.value = new Date().toLocaleString('zh-CN', { hour12: false }).replace(/\//g, '-').slice(0, 16)
    await loadMonthForDay()
    return
  }
  const [f, t2] = spanRange(personSpan.value)
  personFrom.value = f
  personTo.value = t2
  await loadPersonRange(f, t2)
}

function exportRecords() {
  const q = new URLSearchParams()
  q.set('rest', recShowRest.value ? 'true' : 'false')
  if (recName.value) q.set('name', recName.value)
  if (recRange.value && recRange.value.length === 2) {
    q.set('from', recRange.value[0])
    q.set('to', recRange.value[1])
  }
  window.open('/api/attendance/records/export?' + q.toString(), '_blank')
}

watch(tab, (v) => {
  if (v === 'records' && !recRows.value.length) loadRecords()
})
const loading = ref(false)
const month = ref(new Date().toISOString().slice(0, 7))
const monthLoading = ref(false)
const syncing = ref(false)
const jobPercent = ref(0)
const monthData = reactive({ workdays: 0, rows: [], syncing: false })
const calDlg = ref(false)

const calSyncing = ref(false)
const calCursor = ref(new Date())
const calDays = ref({})
const holidayList = ref([])
const holidayJump = ref('')
const reminding = ref(false)
const exporting = ref(false)
const exemptDlg = ref(false)
const exemptKw = ref('')
const members = ref([])
const data = reactive({
  date: '', weekday: '', weekend: false, total: 0, checked: 0,
  late: 0, absent: 0, leave: 0, rows: [], synced_at: ''
})

const STATUS = {
  normal: ['正常', 'success'],
  late: ['迟到', 'warning'],
  absent: ['未打卡', 'danger'],
  leave: ['请假', 'info'],
  rest: ['休息', 'info']
}

function statusText(s) { return (STATUS[s] || ['—', 'info'])[0] }
function statusType(s) { return (STATUS[s] || ['—', 'info'])[1] }
function shortTime(t) { return t ? String(t).slice(5, 16) : '—' }

/** 静默刷新：只读本地库，不动钉钉，不弹提示 */
async function silentRefresh() {
  if (document.visibilityState !== 'visible') return
  if (loading.value) return
  try {
    const r = await api.attendanceToday()
    Object.assign(data, {
      date: r.date, weekday: r.weekday, weekend: r.weekend,
      total: r.total, checked: r.checked, late: r.late, absent: r.absent,
      leave: r.leave, rows: r.rows || [], synced_at: r.synced_at
    })
  } catch (e) {
    /* 静默失败，别打扰用户 */
  }
}

async function load(force = false) {
  loading.value = true
  try {
    const r = force ? await api.attendanceRefresh() : await api.attendanceToday()
    Object.assign(data, {
      date: r.date, weekday: r.weekday, weekend: r.weekend,
      total: r.total, checked: r.checked, late: r.late, absent: r.absent,
      leave: r.leave, rows: r.rows || [], synced_at: r.synced_at
    })
    if (force) ElMessage.success('已刷新')
  } catch (e) {
    ElMessage.error(e.message || '读取考勤失败')
  } finally {
    loading.value = false
  }
}

function loadMonth() {
  if (!month.value) return
  monthLoading.value = true
  api.attendanceMonth(month.value).then(r => {
    monthData.workdays = r.workdays || 0
    monthData.rows = r.rows || []
    monthData.syncing = !!r.syncing
    syncing.value = !!r.syncing
    if (r.syncing) pollProgress()
  }).catch(e => {
    ElMessage.error(e.message || '读取月度数据失败')
  }).finally(() => {
    monthLoading.value = false
  })
}

function syncMonth() {
  syncing.value = true
  api.attendanceSyncMonth({ month: month.value }).then(() => {
    ElMessage.info('已经开始同步，完成后会自动刷新')
    pollProgress()
  }).catch(e => {
    ElMessage.error(e.message || '同步失败')
    syncing.value = false
  })
}

let pollTimer = null
function pollProgress() {
  clearInterval(pollTimer)
  pollTimer = setInterval(async () => {
    try {
      const p = await api.attendanceProgress(month.value)
      jobPercent.value = p.percent || 0
      if (!p.running) {
        clearInterval(pollTimer)
        syncing.value = false
        jobPercent.value = 100
        loadMonth()
      }
    } catch (e) {
      clearInterval(pollTimer)
      syncing.value = false
    }
  }, 1500)
}

const filteredMembers = computed(() => {
  const k = exemptKw.value.trim()
  const list = members.value
  return k ? list.filter(m => String(m.name || '').includes(k)) : list
})
const exemptCount = computed(() => members.value.filter(m => m.exempt).length)

async function openExempt() {
  exemptDlg.value = true
  await loadExempt()
}

async function loadExempt() {
  try {
    const r = await api.attendanceExempt()
    members.value = r.members || []
  } catch (e) {
    ElMessage.error(e.message || '读取失败')
  }
}

async function toggleExempt(m) {
  const next = !m.exempt
  try {
    await api.attendanceExemptSet({ userid: m.userid, name: m.name, exempt: next })
    m.exempt = next
    load(false)          // 今日看板立刻反映
    loadMonth()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  }
}

/** 农历/节气：优先显示节气，没有就显示农历日 */
function lunarOf(day) {
  try {
    const [y, m, d] = day.split('-').map(Number)
    const lunar = Solar.fromYmd(y, m, d).getLunar()
    const jieqi = lunar.getJieQi()
    if (jieqi) return jieqi
    return lunar.getDayInChinese()
  } catch (e) {
    return ''
  }
}

async function openCalendar() {
  calDlg.value = true
  await loadCalendarMonth(calCursor.value)
  preloadYear()
}

/** 依次把 12 个月拉回来（串行，避免一次打 12 个请求） */
let preloading = false
async function preloadYear() {
  if (preloading) return
  preloading = true
  try {
    const y = calCursor.value.getFullYear()
    for (let m = 1; m <= 12; m++) {
      const ym = y + '-' + String(m).padStart(2, '0')
      const r = await api.attendanceCalendar(ym)
      const next = { ...calDays.value }
      ;(r.days || []).forEach(x => { next[x.date] = x })
      calDays.value = next
    }
    buildHolidayList()
  } catch (e) {
    // 预加载失败不影响当前月
  } finally {
    preloading = false
  }
}

/** 只取当前显示的这个月，缓存到 calDays（date → day 对象） */
async function loadCalendarMonth(d) {
  const ym = d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0')
  try {
    const r = await api.attendanceCalendar(ym)
    const next = { ...calDays.value }
    ;(r.days || []).forEach(x => { next[x.date] = x })
    calDays.value = next
    buildHolidayList()
  } catch (e) {
    ElMessage.error(e.message || '读取日历失败')
  }
}

/** 从已加载的月份里摘出节假日，做成左上角下拉 */
function buildHolidayList() {
  const y = calCursor.value.getFullYear()
  holidayList.value = Object.values(calDays.value)
    .filter(d => d.kind === 'holiday' && d.date.startsWith(String(y)))
    .sort((a, b) => a.date.localeCompare(b.date))
    .map(d => ({ date: d.date, name: d.name || '假期' }))
}

function jumpToHoliday(date) {
  if (!date) return
  calCursor.value = new Date(date + 'T00:00:00')
  holidayJump.value = ''
}

/** 只有真正标过的日子才返回（接口给每天都返回一条，未标记的 kind 为空） */
function markOf(day) {
  const m = calDays.value[day]
  return m && m.kind ? m : null
}

function isToday(day) {
  const d = new Date()
  const s = d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0')
    + '-' + String(d.getDate()).padStart(2, '0')
  return day === s
}

function cellClass(data) {
  const m = markOf(data.day)
  const d = new Date(data.day + 'T00:00:00')
  const weekend = d.getDay() === 0 || d.getDay() === 6
  return {
    off: m ? m.kind === 'holiday' : weekend,
    marked: !!m,
    auto: !!(m && m.source === 'auto'),
    manual: !!(m && m.source === 'manual')
  }
}

async function toggleDay(data) {
  const day = data.day
  const m = markOf(day)
  const d = new Date(day + 'T00:00:00')
  const weekend = d.getDay() === 0 || d.getDay() === 6
  const kind = m ? '' : (weekend ? 'workday' : 'holiday')
  try {
    await api.attendanceCalendarSet({ date: day, kind, name: '' })
    await loadCalendarMonth(calCursor.value)
    loadMonth()
  } catch (e) {
    ElMessage.error(e.message || '设置失败')
  }
}

async function syncHolidays() {
  calSyncing.value = true
  try {
    const r = await api.attendanceCalendarSync({ year: calCursor.value.getFullYear() })
    ElMessage.success('已同步 ' + r.count + ' 天（' + r.year + ' 年）')
    await loadCalendarMonth(calCursor.value)
    loadMonth()
  } catch (e) {
    ElMessage.error(e.message || '同步失败')
  } finally {
    calSyncing.value = false
  }
}

async function sendRemind() {
  reminding.value = true
  try {
    const r = await api.attendanceRemind()
    ElMessage.success('已提醒 ' + r.absent + ' 位未打卡的同事')
  } catch (e) {
    ElMessage.error(e.message || '提醒失败')
  } finally {
    reminding.value = false
  }
}

/** 月历翻页时，把左上的月份选择器也跟着动 */
watch(calCursor, async (v) => {
  const s = v.getFullYear() + '-' + String(v.getMonth() + 1).padStart(2, '0')
  if (s !== month.value) month.value = s
  await loadCalendarMonth(v)
})

const monthWorkdayCount = computed(() => {
  const y = calCursor.value.getFullYear()
  const m = calCursor.value.getMonth() + 1
  const prefix = y + '-' + String(m).padStart(2, '0')
  return Object.values(calDays.value)
    .filter(d => d.date.startsWith(prefix) && d.is_workday).length
})

async function exportMonth() {
  // 用 fetch 拿成 blob 再触发下载：不受弹窗拦截影响
  try {
    exporting.value = true
    const res = await fetch(api.attendanceReportUrl(month.value), { credentials: 'include' })
    if (!res.ok) {
      throw new Error('导出失败（' + res.status + '）')
    }
    const blob = await res.blob()
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `考勤报表_${month.value}.xlsx`
    document.body.appendChild(a)
    a.click()
    a.remove()
    setTimeout(() => URL.revokeObjectURL(url), 3000)
    ElMessage.success('考勤报表已开始下载')
  } catch (e) {
    ElMessage.error(e.message || '导出失败')
  } finally {
    exporting.value = false
  }
}

let autoTimer = null

function startAutoRefresh() {
  autoTimer = setInterval(silentRefresh, 60000)
  document.addEventListener('visibilitychange', onVisible)
}

function onVisible() {
  if (document.visibilityState === 'visible') silentRefresh()
}

onMounted(() => {
  load(false)
  loadMonth()
  startAutoRefresh()          // 每分钟静默刷新一次（只读本地库，不碰钉钉）
})

onBeforeUnmount(() => {
  if (autoTimer) clearInterval(autoTimer)
  document.removeEventListener('visibilitychange', onVisible)
})
</script>

<style scoped>
.rec-bar {
  display: flex; align-items: center; gap: 10px; flex-wrap: wrap;
  padding: 12px 16px 10px;
}
/* 三个表格统一：撑满剩余高度，左右各留 16px 边距 */
.att-table {
  flex: 1;
  min-height: 0;
  margin: 0 16px 14px;
}
.att-table :deep(.el-table__inner-wrapper) { height: 100%; }

/* 日期区间别被拉伸 */
.rec-bar :deep(.el-date-editor) {
  width: 230px !important;
  flex: none;
}
.rec-bar :deep(.el-range-input) { font-size: 12.5px; }
.per-wrap { padding: 0 20px 20px; }
.per-bar { display: flex; align-items: center; gap: 12px; margin-bottom: 14px; }
.per-range { font-size: 12.5px; color: var(--brand-text-3); }
.per-chips { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 14px; }
/* 日视图：月历 */
.cal-head {
  display: flex; align-items: center; justify-content: space-between;
  padding: 4px 2px 12px; font-size: 13px;
}
.cal-back { color: var(--brand-text-3); font-size: 12.5px; cursor: pointer; }
.cal-back:hover { color: var(--brand-primary); }
.cal-grid { display: grid; grid-template-columns: repeat(7, 1fr); gap: 2px 0; margin-bottom: 16px; }
.cal-wd { text-align: center; font-size: 12px; color: var(--brand-text-3); padding-bottom: 8px; }
.cal-cell {
  position: relative; height: 42px; display: flex; flex-direction: column;
  align-items: center; justify-content: center; border-radius: 42px;
  cursor: pointer; font-size: 13.5px;
}
.cal-cell.blank { cursor: default; }
.cal-cell.today { background: var(--brand-primary); color: #fff; }
.cal-cell.sel:not(.today) { background: var(--brand-soft, rgba(0,0,0,.06)); font-weight: 600; }
.cal-day { line-height: 1; }
.cal-dot {
  width: 3px; height: 3px; border-radius: 50%; background: var(--brand-primary);
  margin-top: 4px;
}
.cal-cell.today .cal-dot { background: #fff; }
/* 当日汇总 */
.day-sum { border-top: 1px solid var(--el-border-color-lighter); padding: 12px 0; }
.ds-line { display: flex; gap: 10px; font-size: 12.5px; padding: 3px 0; }
.ds-k { color: var(--brand-text-3); width: 62px; flex: none; }
.ds-v { color: var(--brand-text); }
/* 打卡流水 */
.punch-list { padding: 4px 0 8px; }
.punch-row { display: flex; gap: 10px; padding: 10px 0; }
.punch-dot {
  width: 7px; height: 7px; border-radius: 50%; background: var(--el-border-color);
  margin-top: 7px; flex: none;
}
.punch-main { flex: 1; }
.punch-title { display: flex; align-items: center; gap: 6px; font-size: 13.5px; color: var(--brand-text); }
.punch-note { font-size: 12px; color: var(--brand-text-3); margin-top: 4px; }
.punch-addr { font-size: 12px; color: var(--brand-text-3); margin-top: 3px; }
.punch-empty { padding: 24px 0; text-align: center; color: var(--brand-text-3); font-size: 13px; }
.day-foot { padding-top: 12px; font-size: 11.5px; color: var(--brand-text-3); }
.per-chips .el-button { margin: 0; }
.chip-sub { font-size: 11px; opacity: .7; margin-left: 3px; }
.per-grid {
  display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px;
  margin-bottom: 16px;
}
.per-cell {
  background: var(--hover-bg); border-radius: 8px;
  padding: 12px 8px; text-align: center;
}
.per-cell b { display: block; font-size: 20px; color: var(--brand-text); font-variant-numeric: tabular-nums; }
.per-cell span { font-size: 12px; color: var(--brand-text-3); }
.per-cell.warn b { color: #E6A23C; }
.per-cell.bad b { color: #C62828; }
.per-list { border-top: 1px solid var(--el-border-color-lighter); }
.per-row {
  display: flex; align-items: center; gap: 10px;
  padding: 9px 2px; border-bottom: 1px solid var(--el-border-color-lighter);
  font-size: 12.5px;
}
.per-date { width: 120px; color: var(--brand-text); }
.per-time { flex: 1; color: var(--brand-text-3); font-variant-numeric: tabular-nums; }
.per-hours { width: 70px; text-align: right; color: var(--brand-text-3); }
.rec-sum { margin-left: auto; font-size: 12.5px; color: var(--brand-text-3); }
.rec-sum b { color: var(--brand-text); font-variant-numeric: tabular-nums; }
.rec-sum b.ok { color: #2E7D32; }
.rec-sum b.warn { color: #E6A23C; }
.rec-sum b.bad { color: #C62828; }
.month-bar {
  display: flex; align-items: center; gap: 10px;
  padding: 14px 16px 10px;
}
.bad { color: #C62828; font-weight: 600; }
.cal-bar { display: flex; align-items: center; gap: 10px; margin-bottom: 10px; }

/* 日历格子 */
.cal-cell { width: 100%; height: 100%; padding: 5px 5px 3px; box-sizing: border-box; cursor: pointer; }
.cal-cell-top { display: flex; align-items: center; gap: 3px; }
.cal-cell-day { font-size: 16px; font-weight: 600; }
.cal-cell.off .cal-cell-day { color: #C62828; }
.cal-cell-today {
  font-size: 10px; color: #fff; background: var(--brand-primary);
  border-radius: 3px; padding: 0 3px; line-height: 14px;
}
.cal-cell-lunar {
  font-size: 10.5px; color: #9AA6B6; margin-top: 3px; line-height: 1.2;
}
.exempt-list { max-height: 340px; overflow-y: auto; }
.exempt-item { padding: 5px 2px; border-bottom: 1px solid #F2F4F7; }
.exempt-item:last-child { border-bottom: none; }
.cal-cell-name {
  font-size: 10.5px; color: #B8860B; margin-top: 3px;
  line-height: 1.2; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.cal-cell.marked { background: #FFF9E8; }
.cal-cell.manual { box-shadow: inset 0 0 0 1.5px #C8A45C; border-radius: 3px; }
.cal-cell.auto { box-shadow: inset 0 0 0 1.5px #C8A45C dashed; border-radius: 3px; }
:deep(.el-calendar-table .el-calendar-day) { padding: 0; height: 66px; }
:deep(.el-calendar-table td.is-selected) { background: #EEF4FF; }
:deep(.el-calendar__header) { padding: 6px 8px; }
:deep(.el-calendar__body) { padding: 4px 8px 8px; }
:deep(.el-calendar-table thead th) { font-size: 12.5px; color: #6B7280; font-weight: 500; }

.kpi-row { padding: 14px 16px 4px; }
.kpi {
  border: 1px solid var(--el-border-color-lighter);
  border-left: 3px solid var(--brand-primary);
  border-radius: 6px; padding: 10px 14px; background: var(--panel-bg, #fff);
}
.kpi.ok { border-left-color: #2E7D32; }
.kpi.warn { border-left-color: #E6A23C; }
.kpi.danger { border-left-color: #C62828; }
.kpi-label { font-size: 12px; color: #6B7280; }
.kpi-num { font-size: 24px; font-weight: 700; color: var(--brand-text); line-height: 1.3; }
.kpi.ok .kpi-num { color: #2E7D32; }
.kpi.warn .kpi-num { color: #E6A23C; }
.kpi.danger .kpi-num { color: #C62828; }
.rest-tag {
  margin-left: 6px; font-size: 11px; color: #6B7280;
  background: #F1F3F5; border-radius: 3px; padding: 1px 5px;
}
</style>
