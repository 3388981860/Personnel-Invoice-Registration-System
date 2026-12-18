<template>
  <div class="fill-page">
    <div class="panel">
      <div class="panel-hd">
        <span>{{ isPendingView ? '待审核' : '发票登记' }}</span>
        <span class="sub">{{ auditSummary }}</span>

        <!-- 发票统计（原来在顶栏，系统不止发票了，挪到这里） -->
        <div class="ledger-stats">
          <div class="ls-item">
            <b>{{ stats?.unpaid_batches || 0 }}</b><span class="u">单</span><span class="l">待报销</span>
          </div>
          <div class="ls-item">
            <b>{{ stats?.unpaid?.count || 0 }}</b><span class="u">张</span>
            <span class="l">{{ money(stats?.unpaid?.amount) }} 未报销</span>
          </div>
          <div class="ls-item"><b>{{ stats?.month?.count || 0 }}</b><span class="u">张</span><span class="l">本月</span></div>
          <div class="ls-item"><b>{{ stats?.year?.count || 0 }}</b><span class="u">张</span><span class="l">本年</span></div>
          <div class="ls-item"><b>{{ stats?.total?.count || 0 }}</b><span class="u">张</span><span class="l">累计</span></div>
        </div>
      </div>

      <!-- 筛选 -->
      <div style="display:flex;flex-wrap:wrap;gap:10px;align-items:center;padding:14px 16px;border-bottom:1px solid #E5E7EB">
        <el-input
          v-model="filters.q" placeholder="搜索 发票号码 / 单号 / 销售方 / 报销人 / 收款人"
          clearable style="width:240px" @keyup.enter="reload" @clear="reload"
        />
        <el-select v-model="filters.person" placeholder="全部报销人" clearable style="width:118px" @change="reload">
          <el-option v-for="p in persons" :key="p" :label="p" :value="p" />
        </el-select>
        <el-select v-model="filters.month" placeholder="全部月份" clearable style="width:118px" @change="reload">
          <el-option v-for="m in months" :key="m" :label="m" :value="m" />
        </el-select>
        <el-select v-model="filters.status" placeholder="全部状态" clearable style="width:120px" @change="reload">
          <el-option label="未报销" value="0" />
          <el-option label="已报销" value="1" />
        </el-select>
        <el-select v-model="filters.audit" placeholder="全部查验" clearable style="width:118px" @change="reload">
          <el-option label="未查验" value="0" />
          <el-option label="查验通过" value="1" />
          <el-option label="查验不通过" value="2" />
          <el-option label="无需查验" value="3" />
        </el-select>
        <el-select v-model="filters.batch" placeholder="全部报销单" clearable style="width:140px" @change="reload">
          <el-option label="未归单" value="none" />
          <el-option v-for="b in batchOptions" :key="b.id" :label="b.batch_no" :value="String(b.id)" />
        </el-select>
        <el-select v-if="can('review')" v-model="filters.review" placeholder="全部审核" clearable style="width:120px" @change="reload">
          <el-option label="待审核" value="submitted" />
          <el-option label="已退回" value="returned" />
          <el-option label="已通过" value="approved" />
        </el-select>
        <el-button type="primary" @click="reload">查询</el-button>
        <el-button v-if="can('audit')" type="primary" :loading="auditChecking" @click="auditClick">
          查验
        </el-button>
        <el-button type="primary" plain @click="exportExcel">导出</el-button>
        <el-button :type="groupMode ? 'primary' : 'default'" plain @click="toggleGroup">
          {{ groupMode ? '按报销单归集' : '平铺显示' }}
        </el-button>
        <span class="text-muted" style="margin-left:auto;font-size:12.5px">
          共 {{ rows.length }} 条　合计 {{ money(stats?.total?.amount) }}
          其中未报销 {{ money(stats?.unpaid?.amount) }}
        </span>
      </div>

      <!-- 批量操作 -->
      <div v-if="selection.length" class="selbar">
        <span>
          已选 <b>{{ selection.length }}</b> 张
          <span v-if="selectedOnOtherPages > 0" class="other-page">
            （其中 {{ selectedOnOtherPages }} 张在其它页）
          </span>
        </span>
        <template v-if="isReview && reviewBatches.length">
          <el-button type="success" size="small" @click="approveSelected">
            批量通过（{{ reviewBatches.length }} 单）
          </el-button>
          <el-button type="warning" size="small" @click="returnSelected">
            批量退回
          </el-button>
        </template>
        <el-button v-if="can('audit')" size="small" @click="startAudit">查验选中</el-button>
        <el-button size="small" @click="attachDialog = true">加入报销单</el-button>
        <el-button size="small" @click="detachSelected">从单里拆出</el-button>
        <el-button
          type="danger"
          plain
          size="small"
          :disabled="!deletableSelected.length"
          @click="removeSelected"
        >
          删除选中{{ deletableSelected.length ? '（' + deletableSelected.length + '）' : '' }}
        </el-button>
        <el-button size="small" link @click="clearSelection">取消选择</el-button>
      </div>

      <!-- 表格 -->
      <el-table
        v-loading="loading"
        :data="displayRows"
        :row-key="rowKey"
        border
        stripe
        size="small"
        style="width:100%"
        :row-class-name="rowClass"
        :row-style="rowStyle"
        @selection-change="onSelect"
        @select="onRowSelect"
        @row-click="onTableRowClick"
        max-height="calc(100vh - 258px)"
                :fit="false" ref="colTableRef" @header-dragend="onColDrag">
        <el-table-column type="selection" width="52" align="center" reserve-selection />
        <el-table-column label="报销单号" :width="w('报销单号', 176)">
          <template #default="{ row }">
            <template v-if="row.__group">
              <span class="grp-arrow" :class="{ open: expanded[row.__key] }">
                <svg viewBox="0 0 12 12" width="10" height="10" aria-hidden="true">
                  <path d="M4 2.5 L8 6 L4 9.5" fill="none" stroke="currentColor"
                        stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
                </svg>
              </span>
              <span class="grp-no mono" title="点一行看里面的发票">{{ row.batch_no }}</span>
              <el-tag v-if="row.batch_review === 'submitted'" size="small" type="warning" style="margin-left:4px">待审</el-tag>
              <el-tag v-else-if="row.batch_review === 'returned'" size="small" type="danger" style="margin-left:4px">退回</el-tag>
            </template>
            <el-link v-else-if="row.batch_id" type="primary" @click.stop="openBatch(row.batch_id)">
              <span class="mono" style="font-size:12.5px">{{ row.batch_no }}</span>
            </el-link>
            <span v-else class="text-muted">—</span>
            <el-tag v-if="row.batch_review === 'submitted'" size="small" type="warning" style="margin-left:4px">待审</el-tag>
            <el-tag v-if="row.batch_review === 'returned'" size="small" type="danger" style="margin-left:4px">退回</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="invoice_no" label="发票号码" :width="w('发票号码', 174)">
          <template #default="{ row }">
            <span v-if="row.__group" class="grp-count">{{ row.__count }} 张发票</span>
            <span v-else class="mono">{{ row.invoice_no }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="invoice_date" label="开票日期" :width="w('开票日期', 104)">
          <template #default="{ row }">
            <span v-if="row.__group">{{ row.__dates }}</span>
            <span v-else>{{ row.invoice_date }}</span>
          </template>
        </el-table-column>
        <el-table-column label="金额（含税）" :width="w('金额（含税）', 116)" align="right">
          <template #default="{ row }">
            <span class="money" :class="{ 'grp-total': row.__group }">
              {{ row.__group ? money(row.__total) : money(row.amount) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="person" label="报销人" :width="w('报销人', 92)" />
        <el-table-column label="收款人" :width="w('收款人', 128)">
          <template #default="{ row }">
            <el-tooltip
              v-if="row.payee_names"
              :content="payeeTip(row)"
              placement="top"
              :show-after="200"
            >
              <span class="payee-cell">{{ payeeLabel(row) }}</span>
            </el-tooltip>
            <el-tooltip v-else-if="row.payee" :content="row.payee" placement="top" :show-after="200">
              <span class="payee-cell" :class="{ other: row.person && row.payee !== row.person }">
                {{ row.payee }}
              </span>
            </el-tooltip>
            <span v-else class="text-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="报销状态" :width="w('报销状态', 110)" align="center">
          <template #default="{ row }">
            <span v-if="row.__group" class="grp-stat">
              {{ row.__reported }}/{{ row.__count }}
            </span>
            <!-- 点开关不要冒泡到行，否则会顺带打开详情 -->
            <span v-else-if="can('review')" class="cell-stop" @click.stop @mousedown.stop>
              <el-switch
                :model-value="Number(row.status) === 1"
                @update:model-value="(v) => setStatus(row, v)"
              />
            </span>
            <el-tag v-else size="small" :type="Number(row.status) === 1 ? 'success' : 'danger'">
              {{ Number(row.status) === 1 ? '已报销' : '未报销' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="查验" :width="w('查验', 104)">
          <template #default="{ row }">
            <span v-if="row.__group" class="grp-stat">
              {{ row.__audited }}/{{ row.__count }}
            </span>
            <el-tag v-else size="small" :type="auditType(row.audit_status)">{{ auditText(row.audit_status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="note" label="备注" :width="cw('备注', 80)" show-overflow-tooltip />
        <el-table-column label="操作" :width="isReview ? 210 : 100" align="center">
          <template #default="{ row }">
            <template v-if="row.__group">
              <el-button link type="primary" size="small" @click.stop="openBatch(row.batch_id)">
                详情
              </el-button>
              <el-button v-if="isReview && row.batch_id && row.batch_review === 'submitted'"
                         link type="success" size="small" @click.stop="approveBatch(row.__first)">
                审核通过
              </el-button>
            </template>
            <template v-if="isReview && row.batch_id && row.batch_review === 'submitted' && firstOfBatch(row)">
              <el-button link type="success" size="small" @click.stop="approveBatch(row)">
                审核通过
              </el-button>
              <el-button link type="warning" size="small" @click.stop="returnBatch(row)">
                退回修改
              </el-button>
            </template>
            <el-button v-if="!row.__group" link type="primary" size="small" @click.stop="openInvoice(row.id)">详情</el-button>
            <el-button v-if="!row.__group && canDeleteRow(row)" link type="danger" size="small" @click.stop="removeRow(row)">删除</el-button>
            <el-tooltip v-else-if="!canEditRow(row)" :content="lockReason(row)" placement="top">
              <el-icon class="lock-ico"><Lock /></el-icon>
            </el-tooltip>
          </template>
        </el-table-column>

        <el-table-column :width="fillerW" label="" class-name="filler-col" header-class-name="filler-col" />
       </el-table>

      <div v-if="!groupMode" class="pager">
        <span class="text-muted" style="font-size:13px">第 {{ page }} / {{ pageCount }} 页</span>
        <div style="flex:1" />
        <el-select v-model="pageSize" style="width:96px" @change="page = 1">
          <el-option :value="20" label="每页 20" />
          <el-option :value="50" label="每页 50" />
          <el-option :value="100" label="每页 100" />
        </el-select>
        <el-pagination
          v-model:current-page="page"
          :page-size="pageSize"
          :total="rows.length"
          layout="prev, pager, next"
          background
        />
      </div>
    </div>

    <DetailDrawer
      v-model="drawerVisible"
      :type="drawerType"
      :id="drawerId"
      @changed="onDrawerChanged"
      @open-batch="openBatch"
    />

    <!-- 加入报销单 -->
    <el-dialog v-model="attachDialog" title="加入已有报销单" width="480px">
      <el-select v-model="attachBatch" placeholder="选择报销单" filterable style="width:100%">
        <el-option v-for="b in batchOptions" :key="b.id" :label="`${b.batch_no}（${b.count || 0} 张）`" :value="b.id" />
      </el-select>
      <template #footer>
        <el-button @click="attachDialog = false">取消</el-button>
        <el-button type="primary" :disabled="!attachBatch" @click="doAttach">加入</el-button>
      </template>
    </el-dialog>

    <!-- 查验进度 -->
    <el-dialog v-model="auditVisible" title="发票查验" width="420px" :close-on-click-modal="false">
      <div style="margin-bottom:10px;font-size:13px">
        进度 {{ audit.done }}/{{ audit.total }}
        <span class="text-muted" style="margin-left:8px">
          成功 {{ audit.ok }}　不通过 {{ audit.fail }}　跳过 {{ audit.skip }}
        </span>
      </div>
      <el-progress :percentage="audit.total ? Math.round(audit.done / audit.total * 100) : 0" />
      <div class="audit-log">
        <div v-for="(l, i) in audit.log.slice(-8)" :key="i">[{{ l.t }}] {{ l.text }}</div>
      </div>
      <template #footer>
        <el-button v-if="audit.running" type="danger" plain @click="stopAudit">停止查验</el-button>
        <el-button @click="auditVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { Lock } from '@element-plus/icons-vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'
import { state, isAdmin, can, applyStats, refreshBadges } from '../store'
import DetailDrawer from '../components/DetailDrawer.vue'
import { useColWidth } from '../utils/colWidth'
/* 列宽：可独立拖动 + 记住 */
const { tableRef: colTableRef, fillerW, w, cw, onColDrag, initColWidth } =
  useColWidth('ledger-colw', {
  '报销单号': 176,
  '发票号码': 174,
  '开票日期': 104,
  '金额（含税）': 116,
  '报销人': 92,
  '收款人': 128,
  '报销状态': 110,
  '查验': 104,
  '备注': 80
}, '备注')


const route = useRoute()
const router = useRouter()

const loading = ref(false)
const rows = ref([])
const persons = ref([])
const months = ref([])
const batchOptions = ref([])
const stats = ref(null)

const filters = reactive({ q: '', person: '', month: '', status: '', audit: '', batch: '', review: '' })
const selection = ref([])
const page = ref(1)
const tableRef = colTableRef
const pageSize = ref(20)

const drawerVisible = ref(false)
const drawerType = ref('invoice')
const drawerId = ref(null)

const attachDialog = ref(false)
const attachBatch = ref(null)

const auditVisible = ref(false)
const auditChecking = ref(false)
const audit = reactive({ running: false, total: 0, done: 0, ok: 0, fail: 0, skip: 0, log: [] })
let auditTimer = null

const isPendingView = computed(() => route.name === 'pending')
// 勾选跨页保留（表格用了 reserve-selection），翻页不清空；
// 但改了筛选条件就得清，否则会操作到已经筛掉、看不见的发票
watch(() => [filters.q, filters.person, filters.month, filters.status,
             filters.audit, filters.batch, filters.review],
      () => clearSelection())

/* ---------------- 按报销单归集 ---------------- */
const groupMode = ref(localStorage.getItem('ledger-grouped') !== '0')
const expanded = reactive({})

function toggleGroup() {
  groupMode.value = !groupMode.value
  localStorage.setItem('ledger-grouped', groupMode.value ? '1' : '0')
}

/** 把发票按报销单分组，组的顺序按最新开票日期 */
const groups = computed(() => {
  const map = new Map()
  for (const r of rows.value) {
    const key = r.batch_id ? 'b:' + r.batch_id : 'x:' + r.id
    if (!map.has(key)) {
      map.set(key, {
        __key: key,
        __group: true,
        batch_id: r.batch_id,
        batch_no: r.batch_no || '未归集',
        batch_review: r.batch_review,
        person: r.person,
        invoices: [],
        __maxDate: ''
      })
    }
    const g = map.get(key)
    g.invoices.push(r)
    if (r.invoice_date && r.invoice_date > g.__maxDate) g.__maxDate = r.invoice_date
  }
  const list = [...map.values()]
  for (const g of list) {
    g.__count = g.invoices.length
    g.__total = g.invoices.reduce((s, x) => s + Number(x.amount || 0), 0)
    g.__first = g.invoices[0]
    const dates = g.invoices.map(x => x.invoice_date).filter(Boolean).sort()
    g.__dates = dates.length
      ? (dates[0] === dates[dates.length - 1] ? dates[0].slice(5) : dates[0].slice(5) + '~' + dates[dates.length - 1].slice(5))
      : '—'
    g.__reported = g.invoices.filter(x => Number(x.status) === 1).length
    g.__audited = g.invoices.filter(x => x.audit_status && x.audit_status !== 'none'
      && x.audit_status !== 'pending').length
  }
  list.sort((a, b) => (b.__maxDate || '').localeCompare(a.__maxDate || ''))
  return list
})

/** 表格实际显示的行：分组模式 = 组头 + （展开时的）明细 */
const displayRows = computed(() => {
  if (!groupMode.value) return pageRows.value
  const out = []
  for (const g of groups.value) {
    out.push(g)
    if (expanded[g.__key]) {
      g.invoices.forEach((r, i) => out.push({ ...r, __i: i, __grp: g.__key }))
    }
  }
  return out
})

function rowKey(row) {
  return row.__group ? row.__key : 'i' + row.id
}

function rowClass({ row }) {
  if (row.__group) return expanded[row.__key] ? 'grp-row grp-open' : 'grp-row'
  return row.__grp ? 'child-row' : ''
}

/** 子行带上 --i，用于「依次滑入」的延迟 */
function rowStyle({ row }) {
  if (row.__group || !row.__grp) return {}
  return { '--i': String(row.__i || 0) }
}

function toggleGroupRow(row) {
  expanded[row.__key] = !expanded[row.__key]
  // 展开某组时按需滚动到组头，避免明细在屏幕外
  if (expanded[row.__key]) {
    setTimeout(() => {
      const el = document.querySelector(`.grp-row.cur`)
      if (el) el.scrollIntoView({ block: 'nearest' })
    }, 30)
  }
}

function onTableRowClick(row) {
  if (row.__group) {
    toggleGroupRow(row)
  } else {
    onRowClick(row)
  }
}

const pageCount = computed(() => Math.max(1, Math.ceil(rows.value.length / pageSize.value)))
const pageRows = computed(() => {
  const start = (page.value - 1) * pageSize.value
  return rows.value.slice(start, start + pageSize.value)
})
const auditSummary = computed(() => {
  const a = stats.value?.audit || {}
  const parts = []
  if (a[1]) parts.push(`通过 ${a[1]}`)
  if (a[2]) parts.push(`不通过 ${a[2]}`)
  if (a[0]) parts.push(`未查 ${a[0]}`)
  return parts.length ? '查验 ' + parts.join(' · ') : ''
})

function money(v) {
  return '¥' + Number(v || 0).toFixed(2).replace(/\B(?=(\d{3})+(?!\d))/g, ',')
}
/** 收款人显示：一个人就写名字，多人写"张三 等 2 人" */
function payeeLabel(row) {
  const names = String(row.payee_names || '').split('、').filter(Boolean)
  if (!names.length) return row.payee || '—'
  return names.length === 1 ? names[0] : `${names[0]} 等 ${names.length} 人`
}

/** 悬浮提示：把所有人 + 金额列出来 */
function payeeTip(row) {
  const names = String(row.payee_names || '').split('、').filter(Boolean)
  if (names.length <= 1) return names[0] || ''
  return names.join('、')
}

/** 为什么这张票锁着：说清楚，别让人猜 */
function lockReason(row) {
  if (row.batch_review === 'approved') return '单据已通过审核，不能再改'
  if (Number(row.status) === 1) return '这张已经报销，已锁定'
  return '没有修改权限'
}

function auditText(s) {
  return { 0: '未查验', 1: '查验通过', 2: '查验不通过', 3: '无需查验' }[Number(s)] || '未查验'
}
function auditType(s) {
  return { 0: 'info', 1: 'success', 2: 'danger', 3: 'info' }[Number(s)] || 'info'
}
function canEditRow(r) {
  if (isAdmin.value) return r.batch_review !== 'approved'
  if (!r.batch_id) return true
  return r.batch_review === 'returned'
}
function canDeleteRow(r) {
  if (!state.me) return false
  // 管理员：只要单据没锁定就能删（已报销锁定的要在单据里先取消）
  if (isAdmin.value) return !r.batch_locked
  const owner = Number(r.owner_id || r.batch_owner || 0)
  if (owner !== Number(state.me.id)) return false
  if (!r.batch_id) return true
  return r.batch_review !== 'approved'
}

/** 可批量删除的条数（当前选中的里面有多少张有权限） */
const deletableSelected = computed(() => selection.value.filter((r) => canDeleteRow(r)))

/** 批量删除选中的发票 */
async function removeSelected() {
  const rows = deletableSelected.value
  if (!rows.length) {
    ElMessage.warning('选中的发票都没有删除权限')
    return
  }
  const extra = selection.value.length - rows.length
  try {
    await ElMessageBox.confirm(
      `确定删除 ${rows.length} 张发票吗？${extra > 0 ? `（另有 ${extra} 张没有权限，会跳过）` : ''}`,
      '批量删除',
      { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' }
    )
  } catch (e) {
    return
  }
  let ok = 0
  let fail = 0
  for (const r of rows) {
    try {
      await api.remove(r.id)
      ok++
    } catch (e) {
      fail++
    }
  }
  clearSelection()
  await reload()
  if (fail === 0) {
    ElMessage.success(`已删除 ${ok} 张`)
  } else {
    ElMessage.warning(`删除 ${ok} 张，${fail} 张失败（可能已锁定）`)
  }
}

async function reload() {
  loading.value = true
  try {
    const q = { ...filters }
    if (!isAdmin.value) delete q.review
    if (isPendingView.value) q.review = 'submitted'
    const r = await api.list(q)
    rows.value = r.records || []
    persons.value = r.persons || []
    months.value = r.months || []
    batchOptions.value = r.batches || []
    stats.value = r.stats
    applyStats(r.stats)
    page.value = 1
  } catch (e) {
    ElMessage.error(e.message || '读取失败')
  } finally {
    loading.value = false
  }
}

function onSelect(list) {
  // 组行本身不算「选中的发票」，只统计真正的发票行
  const invs = list.filter((r) => !r.__group)
  selection.value = invs
  // 勾完之后，让报销单行的框跟着它的发票走（全选才勾上）
  queueSyncGroups(invs)
}

let syncing = false
let syncTimer = null

/** 等选项落定后再同步组行状态，避免和 Element 内部更新打架 */
function queueSyncGroups(invs) {
  clearTimeout(syncTimer)
  syncTimer = setTimeout(() => syncGroups(invs), 30)
}

/**
 * 报销单行 = 它下面所有发票的「全选」指示：
 * 全部选中 → 勾上；否则取消（部分选中时不勾，Element 没法给行级 indeterminate）。
 */
function syncGroups(invs) {
  if (syncing) return
  const picked = new Set((invs || selection.value).map((r) => r.id))
  syncing = true
  try {
    for (const g of groups.value) {
      if (!g.invoices.length) continue
      const all = g.invoices.every((inv) => picked.has(inv.id))
      tableRef.value?.toggleRowSelection(g, all)
    }
  } finally {
    setTimeout(() => { syncing = false }, 40)
  }
}

/**
 * 点报销单行的勾选框 = 展开这一单并全选里面的发票。
 * 收起时子行不在表格数据里，所以要先把组展开再逐个勾。
 */
async function onRowSelect(list, row) {
  if (!row || !row.__group || syncing) return
  const checked = [].concat(list || []).some((r) => r && r.__key === row.__key)
  syncing = true
  try {
    if (checked) {
      expanded[row.__key] = true
      await nextTick()
      await nextTick()
      const g = groups.value.find((x) => x.__key === row.__key)
      for (const inv of (g ? g.invoices : [])) {
        tableRef.value?.toggleRowSelection(inv, true)
      }
    } else {
      const g = groups.value.find((x) => x.__key === row.__key)
      for (const inv of (g ? g.invoices : [])) {
        tableRef.value?.toggleRowSelection(inv, false)
      }
    }
  } finally {
    setTimeout(() => {
      syncing = false
      syncGroups()
    }, 40)
  }
}

/** 选中的里面有多少张不在当前页（跨页保留） */
const selectedOnOtherPages = computed(() => {
  const ids = new Set(pageRows.value.map(r => r.id))
  return selection.value.filter(r => !ids.has(r.id)).length
})

/**
 * 取消选择。
 * 只把 selection 数组清空是不够的——表格内部的勾选框还亮着，
 * 会变成「全都没勾上但方框还是勾的」。必须调表格自己的 clearSelection。
 */
function clearSelection() {
  tableRef.value?.clearSelection()
  selection.value = []
}

function onRowClick(row, col, ev) {
  // 点开关、勾选框、按钮、链接时不要顺带打开详情
  if (col?.type === 'selection' || col?.label === '操作') return
  if (ev?.target?.closest?.('button, a, input, .el-switch, .el-checkbox')) return
  openInvoice(row.id)
}

function openInvoice(id) {
  drawerType.value = 'invoice'
  drawerId.value = id
  drawerVisible.value = true
}
/** 是不是「待审核」那个页面（同一套组件，靠路由 meta 区分） */
const isReview = computed(() => route.meta?.review === 'submitted')

/** 一张报销单可能带多张发票，按钮只在第一行显示，避免重复点 */
function firstOfBatch(row) {
  const rows = pageRows.value
  const first = rows.find(r => r.batch_id === row.batch_id)
  return !first || first.id === row.id
}

/** 勾选的发票里，属于「待审」的报销单（去重） */
const reviewBatches = computed(() => {
  const map = new Map()
  for (const r of selection.value) {
    if (r.batch_id && r.batch_review === 'submitted') map.set(r.batch_id, r)
  }
  return [...map.values()]
})

async function approveSelected() {
  const list = reviewBatches.value
  if (!list.length) {
    ElMessage.warning('勾选的单里没有待审核的')
    return
  }
  try {
    await ElMessageBox.confirm(
      `通过 ${list.length} 张报销单？通过后就不能再改了。`,
      '批量通过',
      { type: 'success', confirmButtonText: '全部通过', cancelButtonText: '再想想' }
    )
  } catch (e) {
    return
  }
  try {
    const r = await api.batchReviewMany({
      ids: list.map(b => b.batch_id), action: 'approve', note: ''
    })
    const fail = (r.failed || []).length
    ElMessage.success(fail ? `通过 ${r.done} 张，${fail} 张失败` : `已通过 ${r.done} 张`)
    clearSelection()
    await reload()
    refreshBadges()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

async function returnSelected() {
  const list = reviewBatches.value
  if (!list.length) {
    ElMessage.warning('勾选的单里没有待审核的')
    return
  }
  let note = ''
  try {
    const r = await ElMessageBox.prompt(
      `退回这 ${list.length} 张单，写一句原因（提交人都能看到）`,
      '批量退回',
      { type: 'warning', inputPlaceholder: '比如：缺少发票原件', confirmButtonText: '全部退回' }
    )
    note = r.value || ''
  } catch (e) {
    return
  }
  try {
    const r = await api.batchReviewMany({
      ids: list.map(b => b.batch_id), action: 'return', note
    })
    const fail = (r.failed || []).length
    ElMessage.success(fail ? `退回 ${r.done} 张，${fail} 张失败` : `已退回 ${r.done} 张`)
    clearSelection()
    await reload()
    refreshBadges()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

async function approveBatch(row) {
  try {
    await ElMessageBox.confirm(
      `通过 ${row.batch_no}（${row.person || ''}）？通过后这张单就定稿了。`,
      '审核通过',
      { type: 'success', confirmButtonText: '通过', cancelButtonText: '再想想' }
    )
  } catch (e) {
    return
  }
  try {
    await api.batchReview({ id: row.batch_id, action: 'approve', note: '', issues: [] })
    ElMessage.success('已通过')
    await reload()
    refreshBadges()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

async function returnBatch(row) {
  let note = ''
  try {
    const r = await ElMessageBox.prompt(
      `退回 ${row.batch_no}，写一句原因（提交人能看到）`,
      '退回修改',
      { type: 'warning', inputPlaceholder: '比如：金额和发票对不上', confirmButtonText: '确认退回' }
    )
    note = r.value || ''
  } catch (e) {
    return
  }
  try {
    await api.batchReview({ id: row.batch_id, action: 'return', note, issues: [] })
    ElMessage.success('已退回')
    await reload()
    refreshBadges()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

function onDrawerChanged() {
  reload()
  refreshBadges()
}

function openBatch(id) {
  drawerType.value = 'batch'
  drawerId.value = id
  drawerVisible.value = true
}

async function setStatus(row, v) {
  try {
    await api.setStatus(row.id, v ? 1 : 0)
    row.status = v ? 1 : 0
    ElMessage.success('已更新')
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

async function removeRow(row) {
  try {
    await ElMessageBox.confirm('删除后发票会移入「已删除」，确定吗？', '删除发票', { type: 'warning' })
  } catch (e) { return }
  try {
    await api.remove(row.id)
    ElMessage.success('已删除')
    reload()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

async function doAttach() {
  try {
    await api.attach(selection.value.map(r => r.id), attachBatch.value)
    ElMessage.success('已归单')
    attachDialog.value = false
    reload()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

async function detachSelected() {
  try {
    await api.detach(selection.value.map(r => r.id))
    ElMessage.success('已拆出')
    reload()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

function exportExcel() {
  window.open(api.exportUrl({ ...filters }), '_blank')
}

  async function startAudit(ids) {
    const list = ids && ids.length ? ids : selection.value.map(r => r.id)
    if (!list.length) {
      ElMessage.info('请先勾选要查验的发票')
      return
    }
    try {
      await api.auditStart(list)
      auditVisible.value = true
      pollAudit()
    } catch (e) {
      ElMessage.error(e.message || '启动查验失败')
    }
  }

  /**
   * 工具栏上的「查验」：
   * 勾了就查勾中的；没勾就问一句要不要查全部「未查验 / 上次没通过」的。
   * 旧版就是这个行为，按钮一直摆在外面。
   */
  async function auditClick() {
    if (selection.value.length) {
      return startAudit()
    }
    auditChecking.value = true
    try {
      const r = await api.list({})
      const ids = (r.records || [])
        .filter(x => [0, 2].includes(Number(x.audit_status || 0)))
        .map(x => x.id)
      if (!ids.length) {
        ElMessage.success('没有需要查验的发票，都是查过的')
        return
      }
      await ElMessageBox.confirm(
        `没有勾选发票。要查验全部「未查验 / 上次没通过」的 ${ids.length} 张吗？`,
        '查验哪些发票',
        { confirmButtonText: '全部查验', cancelButtonText: '取消', type: 'info' }
      )
      await startAudit(ids)
    } catch (e) {
      if (e !== 'cancel' && e !== 'close') {
        ElMessage.error(e.message || '启动查验失败')
      }
    } finally {
      auditChecking.value = false
    }
  }

async function pollAudit() {
  clearTimeout(auditTimer)
  try {
    const r = await api.auditStatus()
    // 后端把进度放在 state 里（旧接口叫 status），两个都兼容
    Object.assign(audit, r.state || r.status || r)
    if (audit.running) {
      auditTimer = setTimeout(pollAudit, 1200)
    } else {
      reload()
    }
  } catch (e) {
    audit.running = false
  }
}

async function stopAudit() {
  await api.auditStop().catch(() => {})
  pollAudit()
}

watch(() => route.name, () => {
  filters.review = ''
  reload()
})

onMounted(() => {
  initColWidth()
})

onMounted(reload)
</script>

<style scoped>
.ledger-stats {
  display: flex; align-items: center; gap: 22px;
  margin-left: auto; padding-right: 4px;
}
.ls-item { display: flex; align-items: baseline; gap: 3px; font-size: 12.5px; color: #6B7280; }
.ls-item b { font-size: 17px; font-weight: 700; color: var(--brand-text); }
.ls-item .u { font-size: 11px; color: #9AA6B6; }
.ls-item .l { color: #6B7280; }
.lock-ico {
  color: #8A94A6; font-size: 16px; cursor: help;
  vertical-align: middle; margin-top: 2px;
}
.lock-ico:hover { color: var(--el-color-primary); }
.payee-cell {
  display: inline-block; max-width: 100%;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
  vertical-align: bottom;
}
.payee-cell.other { color: #E6A23C; }

.other-page { color: var(--brand-text-3); font-size: 12px; }
.selbar {
  display: flex; align-items: center; gap: 10px;
  padding: 8px 16px;
  background: var(--selbar-bg); border-bottom: 1px solid var(--selbar-line);
  font-size: 13px;
}
.selbar b { color: var(--el-color-primary); }
.audit-log {
  margin-top: 10px; padding: 8px 10px; max-height: 120px; overflow: auto;
  background: #F9FAFB; border: 1px solid #E5E7EB; border-radius: 4px;
  font-size: 12px; color: #6B7280; line-height: 1.7;
}
:deep(.el-table__row) { cursor: pointer; }
/* 归集行 */
:deep(.grp-row) {
  font-weight: 600;
}
/* 展开时才显示左侧色条：只有组行一根，不会被行分隔线切断 */
:deep(.grp-open > td:first-child) {
  box-shadow: inset 3px 0 0 var(--brand-primary);
}
:deep(.grp-row:hover > td) { background: var(--hover-bg, #EEF4FF) !important; }
.grp-arrow {
  display: inline-flex; align-items: center; justify-content: center;
  width: 16px; height: 16px; margin-right: 2px;
  color: var(--brand-primary);
  transition: transform .18s cubic-bezier(.3,.8,.3,1);
  border-radius: 3px;
}
.grp-arrow.open { transform: rotate(90deg); }
.grp-row:hover .grp-arrow { background: rgba(27, 79, 140, .10); }

/* 展开的子行：依次滑入 + 左侧枝干线 */
:deep(.child-row td .cell) {
  animation: rowIn .22s cubic-bezier(.3,.8,.3,1) both;
  animation-delay: calc(var(--i, 0) * 24ms);
}
@keyframes rowIn {
  from { opacity: 0; transform: translateY(-8px); }
  to { opacity: 1; transform: none; }
}
.grp-no { color: var(--brand-primary); }
.grp-count { font-size: 12.5px; color: var(--brand-text-3); font-weight: 400; }
.grp-total { font-weight: 700; color: var(--brand-primary); }
.cell-stop { display: inline-flex; }
.grp-stat { font-size: 12.5px; color: var(--brand-text-3); font-weight: 500; }
</style>
