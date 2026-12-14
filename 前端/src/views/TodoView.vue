<template>
  <div class="fill-page">
    <div class="panel">
      <div class="panel-hd">
        <span>待办</span>
        <span class="sub">
          可开始 {{ stats.ready }} · 等待中 {{ stats.waiting }} · 已完成 {{ stats.done }}
          <b v-if="stats.overdue" style="color:#C62828">· 逾期 {{ stats.overdue }}</b>
        </span>
        <div style="margin-left:auto;display:flex;gap:8px">
          <el-input v-model="q" size="small" placeholder="搜标题 / 备注" clearable
                    style="width:200px" @keyup.enter="load" @clear="load" />
          <el-button size="small" @click="load">刷新</el-button>
          <el-button size="small" @click="openWeekly">周报</el-button>
          <el-button type="primary" size="small" @click="openNew">+ 新建待办</el-button>
        </div>
      </div>

      <div class="todo-body">
        <!-- 左：视图 + 文件夹 -->
        <div class="todo-side">
          <div
            v-for="v in VIEWS" :key="v.key"
            class="side-item" :class="{ on: view === v.key }"
            @click="view = v.key; load()"
          >
            <el-icon><component :is="v.icon" /></el-icon>
            <span>{{ v.name }}</span>
            <b v-if="v.key === 'next' && stats.ready">{{ stats.ready }}</b>
            <b v-else-if="v.key === 'waiting' && stats.waiting" class="warn">{{ stats.waiting }}</b>
          </div>

          <div class="side-sep">文件夹</div>
          <div class="side-item" :class="{ on: !folderId }" @click="folderId = ''; load()">
            <el-icon><Folder /></el-icon><span>全部</span>
          </div>
          <div
            v-for="f in folders" :key="f.id"
            class="side-item" :class="{ on: String(folderId) === String(f.id) }"
            @click="folderId = f.id; load()"
          >
            <el-icon><FolderOpened /></el-icon>
            <span>{{ f.name }}</span>
            <el-icon class="side-del" @click.stop="removeFolder(f)"><Delete /></el-icon>
          </div>
          <div class="side-item add" @click="newFolder">
            <el-icon><Plus /></el-icon><span>新建文件夹</span>
          </div>
        </div>

        <!-- 右：列表 -->
        <div class="todo-main">
          <div class="quick">
            <el-input
              v-model="quickTitle"
              placeholder="加一件事，回车就存（默认今天可得，之后可改）"
              @keyup.enter="quickAdd"
              clearable
            >
              <template #prefix><el-icon><EditPen /></el-icon></template>
              <template #append>
                <el-button :loading="saving" @click="quickAdd">添加</el-button>
              </template>
            </el-input>
          </div>

          <div v-if="!tasks.length" class="empty">
            <div class="empty-icon">✓</div>
            <div class="empty-main">{{ emptyText }}</div>
            <div class="empty-sub">在上面那个框里写一句，回车就加进来了</div>
          </div>

          <div v-else class="task-list">
            <div
              v-for="t in tasks" :key="t.id"
              class="task" :class="'st-' + t.status"
              @click="openEdit(t)"
            >
              <div class="tick" @click.stop="toggle(t)">
                <el-icon v-if="t.status === 'done'"><Check /></el-icon>
                <el-icon v-else-if="t.status === 'dropped'"><Close /></el-icon>
              </div>

              <div class="t-main">
                <div class="t-title">{{ t.title }}</div>
                <div class="t-meta">
                  <el-tag v-if="t.status === 'ready'" size="small" type="success" effect="plain">可开始</el-tag>
                  <el-tooltip
                    v-else-if="t.status === 'waiting'"
                    :content="'等：' + (t.dep_titles || []).join('、')"
                    placement="top"
                  >
                    <el-tag size="small" type="info" effect="plain">
                      等待 {{ (t.deps || []).length }} 项{{ (t.dep_titles || []).length ? '：' + (t.dep_titles || []).slice(0, 2).join('、') : '' }}
                    </el-tag>
                  </el-tooltip>
                  <el-tag v-else-if="t.status === 'scheduled'" size="small" effect="plain">
                    {{ t.start_date }} 开始
                  </el-tag>
                  <el-tag v-else-if="t.status === 'dropped'" size="small" type="info">已放弃</el-tag>

                  <span v-if="t.due_date" class="t-due" :class="{ late: t.overdue }">
                    截止 {{ t.due_date }}{{ t.overdue ? ' · 已逾期' : '' }}
                  </span>
                  <span v-if="t.repeat_kind && t.repeat_kind !== 'none'" class="t-repeat">
                    <el-icon><Refresh /></el-icon>{{ repeatText(t) }}
                  </span>
                  <span v-if="t.folder_id" class="t-folder">
                    {{ folderName(t.folder_id) }}
                  </span>
                  <span v-if="t.attach_count" class="t-attach">
                    <el-icon><Paperclip /></el-icon>{{ t.attach_count }}
                  </span>
                  <span v-if="t.note" class="t-note">{{ t.note }}</span>
                </div>
              </div>

              <div class="t-ops" @click.stop>
                <el-button v-if="t.status === 'done'" link size="small" @click="toggle(t, 'redo')">恢复</el-button>
                <el-button link size="small" @click="openEdit(t)">编辑</el-button>
                <el-button link type="danger" size="small" @click="remove(t)">删除</el-button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- 周报汇总 -->
    <el-dialog v-model="weeklyDlg" title="周报汇总" width="720px">
      <div class="week-bar">
        <el-date-picker v-model="weekRange" type="daterange" value-format="YYYY-MM-DD"
                        start-placeholder="开始" end-placeholder="结束" style="width:260px" />
        <el-button @click="loadWeekly">生成</el-button>
        <span class="week-hint">默认本周一到今天；只统计「已完成」的</span>
      </div>
      <el-input v-model="weeklyText" type="textarea" :rows="18" class="week-text" />
      <template #footer>
        <el-button @click="copyWeekly">复制全文</el-button>
        <el-button @click="downloadWeekly">下载 Word</el-button>
        <el-button type="primary" @click="weeklyDlg = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 新建 / 编辑 -->
    <el-drawer
      v-model="dlg"
      :show-close="false"
      direction="rtl"
      size="540px"
      class="todo-drawer"
    >
      <div class="td">
        <!-- 顶部：标题 + 状态 -->
        <div class="td-head">
          <div class="td-title-wrap">
            <el-input
              v-model="form.title"
              type="textarea"
              :autosize="{ minRows: 1, maxRows: 4 }"
              placeholder="要做的事…"
              class="td-title"
            />
            <div class="td-status">
              <span v-if="formStatus" class="pill" :class="formStatus">
                {{ statusName(formStatus) }}
              </span>
              <span v-if="form.deps.length" class="pill waiting">等待 {{ form.deps.length }} 项</span>
            </div>
          </div>
          <el-button link class="td-close" @click="dlg = false">
            <el-icon><Close /></el-icon>
          </el-button>
        </div>

        <!-- 属性行 -->
        <div class="td-props">
          <div class="td-prop" @click="focusFolder">
            <el-icon class="td-prop-ico"><Folder /></el-icon>
            <span class="td-prop-label">文件夹</span>
            <el-select v-model="form.folder_id" clearable placeholder="根目录" class="td-prop-val">
              <el-option v-for="f in folders" :key="f.id" :label="f.name" :value="f.id" />
            </el-select>
          </div>

          <div class="td-prop">
            <el-icon class="td-prop-ico"><Calendar /></el-icon>
            <span class="td-prop-label">开始</span>
            <el-date-picker v-model="form.start_date" type="date" value-format="YYYY-MM-DD"
                            placeholder="未设置" class="td-prop-val" :clearable="true" />
          </div>

          <div class="td-prop">
            <el-icon class="td-prop-ico"><Clock /></el-icon>
            <span class="td-prop-label">截止</span>
            <el-date-picker v-model="form.due_date" type="date" value-format="YYYY-MM-DD"
                            placeholder="未设置" class="td-prop-val" :clearable="true" />
          </div>

          <div class="td-prop">
            <el-icon class="td-prop-ico"><Refresh /></el-icon>
            <span class="td-prop-label">重复</span>
            <el-select v-model="form.repeat_kind" class="td-prop-val">
              <el-option value="none" label="不重复" />
              <el-option value="daily" label="每天" />
              <el-option value="workday" label="每个工作日" />
              <el-option value="weekly" label="每周" />
              <el-option value="monthly" label="每月" />
            </el-select>
          </div>

          <div v-if="form.repeat_kind !== 'none'" class="td-prop td-prop-sub">
            <span class="td-prop-ico" />
            <div class="td-inline">
              <template v-if="form.repeat_kind === 'daily' || form.repeat_kind === 'weekly' || form.repeat_kind === 'monthly'">
                <span class="hint">每隔</span>
                <el-input-number v-model="form.repeat_every" :min="1" :max="90"
                                 controls-position="right" style="width:88px" />
                <span class="hint">{{ form.repeat_kind === 'daily' ? '天' : form.repeat_kind === 'weekly' ? '周' : '月' }}</span>
              </template>
              <template v-if="form.repeat_kind === 'weekly'">
                <el-select v-model="form.repeat_weekdays" multiple collapse-tags
                           placeholder="周几" style="width:158px">
                  <el-option v-for="d in WEEKDAYS" :key="d.v" :label="d.n" :value="d.v" />
                </el-select>
              </template>
              <template v-if="form.repeat_kind === 'monthly'">
                <span class="hint">每月</span>
                <el-input-number v-model="form.repeat_month_day" :min="1" :max="31"
                                 controls-position="right" style="width:88px" />
                <span class="hint">号</span>
              </template>
              <span class="hint">到</span>
              <el-date-picker v-model="form.repeat_until" type="date" value-format="YYYY-MM-DD"
                              placeholder="一直" style="width:130px" />
            </div>
          </div>
        </div>

        <!-- 描述 -->
        <div class="td-sec">
          <h3>描述</h3>
          <el-input
            v-model="form.note"
            type="textarea"
            :autosize="{ minRows: 3, maxRows: 12 }"
            placeholder="细节、链接、要带的东西…"
            class="td-md"
          />
        </div>

        <!-- 附件 -->
        <div class="td-sec">
          <h3>附件</h3>
          <div v-if="!form.id" class="td-muted">先保存，再回来加附件</div>
          <template v-else>
            <div v-for="f in attachments" :key="f.id" class="td-file">
              <el-icon><Document /></el-icon>
              <a :href="'/api/todo/file?id=' + f.id" target="_blank" class="td-file-name">
                {{ f.name }}
              </a>
              <span class="td-file-size">{{ kb(f.size) }}</span>
              <button class="td-file-x" @click="removeAttach(f)">
                <el-icon><Close /></el-icon>
              </button>
            </div>
            <el-upload :show-file-list="false" :http-request="doUpload" :disabled="uploading" multiple>
              <div class="td-add">
                <el-icon><Plus /></el-icon>
                <span>{{ uploading ? '上传中…' : '添加附件' }}</span>
              </div>
            </el-upload>
          </template>
        </div>

        <!-- 前置 -->
        <div class="td-sec">
          <h3>前置</h3>
          <p class="td-sec-sub">以下事项完成后，才能开始此项</p>
          <div v-for="(id, i) in form.deps" :key="id" class="td-dep">
            <span class="dot" />
            <span class="td-dep-title">{{ depTitle(id) }}</span>
            <button class="td-file-x" @click="removeDep(i)">
              <el-icon><Close /></el-icon>
            </button>
          </div>
          <el-select
            v-model="form.deps"
            multiple filterable clearable allow-create default-first-option
            class="td-dep-pick"
            placeholder="添加前置（打新标题回车就地新建）"
            @change="onDepsChange"
          >
            <template #prefix><el-icon><Plus /></el-icon></template>
            <el-option
              v-for="c in candidates" :key="c.id"
              :label="c.title + (c.finished ? '（已完成）' : '')"
              :value="c.id"
            />
          </el-select>
        </div>
      </div>

      <template #footer>
        <div class="td-foot">
          <el-button v-if="form.id" text @click="dropAndClose">放弃</el-button>
          <span class="td-save-state" :class="saveState">
            {{ saveState === 'saving' ? '保存中…' : saveState === 'saved' ? '已自动保存' : '' }}
          </span>
          <div style="flex:1" />
          <el-button text @click="closeDrawer">关闭</el-button>
          <el-button type="primary" :loading="saving" @click="save">保存</el-button>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Check, Close, Delete, EditPen, Folder, FolderOpened, Plus,
  List, Clock, Calendar, Finished, Refresh, Paperclip, Document
} from '@element-plus/icons-vue'
import { api } from '../api'

const VIEWS = [
  { key: 'next', name: '接下来', icon: List },
  { key: 'waiting', name: '等待中', icon: Clock },
  { key: 'all', name: '全部', icon: Calendar },
  { key: 'done', name: '已完成', icon: Finished }
]

const view = ref('next')
const folderId = ref('')
const q = ref('')
const tasks = ref([])
const folders = ref([])
const stats = reactive({ ready: 0, waiting: 0, done: 0, overdue: 0, total: 0 })
const loading = ref(false)
const saving = ref(false)
const quickTitle = ref('')
const dlg = ref(false)
const candidates = ref([])
const attachments = ref([])
const formStatus = ref('')
const saveState = ref('')            // '' | 'saving' | 'saved'
let autoTimer = null
let dirty = false
let hydrating = false               // 回填表单时不要触发自动保存
const weeklyDlg = ref(false)
const weeklyText = ref('')
const weekRange = ref([])
const uploading = ref(false)

const form = reactive({
  id: null, title: '', note: '', start_date: '', due_date: '', folder_id: null, deps: [],
  repeat_kind: 'none', repeat_every: 1, repeat_weekdays: [], repeat_month_day: 1,
  repeat_until: ''
})

const WEEKDAYS = [
  { v: '1', n: '周一' }, { v: '2', n: '周二' }, { v: '3', n: '周三' },
  { v: '4', n: '周四' }, { v: '5', n: '周五' }, { v: '6', n: '周六' },
  { v: '7', n: '周日' }
]

function repeatText(t) {
  const k = t.repeat_kind
  const every = t.repeat_every || 1
  if (k === 'daily') return every > 1 ? `每 ${every} 天` : '每天'
  if (k === 'workday') return '每个工作日'
  if (k === 'weekly') {
    const days = String(t.repeat_weekdays || '').split(',').filter(Boolean)
      .map(v => (WEEKDAYS.find(d => d.v === v) || {}).n).filter(Boolean)
    return (every > 1 ? `每 ${every} 周 ` : '每周 ') + (days.length ? days.join('、') : '')
  }
  if (k === 'monthly') return `每月 ${t.repeat_month_day || 1} 号`
  return ''
}

const emptyText = computed(() => ({
  next: '现在没有能做的事',
  waiting: '没有卡在别人手上的事',
  all: '还没建过待办',
  done: '还没完成过什么'
}[view.value] || '没有待办'))

function folderName(id) {
  const f = folders.value.find(x => String(x.id) === String(id))
  return f ? f.name : ''
}

async function load() {
  loading.value = true
  try {
    const r = await api.todos({ view: view.value, folder_id: folderId.value, q: q.value })
    tasks.value = r.tasks || []
    folders.value = r.folders || []
    Object.assign(stats, r.stats || {})
  } catch (e) {
    ElMessage.error(e.message || '读取失败')
  } finally {
    loading.value = false
  }
}

function openNew() {
  Object.assign(form, {
    id: null, title: q.value || '', note: '', start_date: '', due_date: '',
    folder_id: folderId.value || null, deps: [],
    repeat_kind: 'none', repeat_every: 1, repeat_weekdays: [], repeat_month_day: 1,
    repeat_until: ''
  })
  formStatus.value = ''
  loadCandidates(null)
  attachments.value = []
  dlg.value = true
}

async function openEdit(t) {
  Object.assign(form, {
    id: t.id, title: t.title, note: t.note || '',
    start_date: t.start_date || '', due_date: t.due_date || '',
    folder_id: t.folder_id || null, deps: [...(t.deps || [])],
    repeat_kind: t.repeat_kind || 'none',
    repeat_every: t.repeat_every || 1,
    repeat_weekdays: String(t.repeat_weekdays || '').split(',').filter(Boolean),
    repeat_month_day: t.repeat_month_day || 1,
    repeat_until: t.repeat_until || ''
  })
  hydrating = true
  formStatus.value = t.status || ''
  dirty = false
  saveState.value = ''
  setTimeout(() => { hydrating = false }, 50)
  await loadCandidates(t.id)
  await loadAttachments(t.id)
  dlg.value = true
}

/** 选择器里如果出现字符串（手打的新标题），先建一条待办，再换成它的 id */
async function onDepsChange(val) {
  const texts = (val || []).filter(v => typeof v === 'string')
  if (!texts.length) return
  const ids = (val || []).filter(v => typeof v !== 'string')
  for (const title of texts) {
    try {
      const r = await api.todoSave({ title })
      ids.push(r.id)
      candidates.value.unshift({ id: r.id, title, who: '', finished: false })
    } catch (e) {
      ElMessage.error('新建前置失败：' + (e.message || ''))
    }
  }
  form.deps = ids
  await load()
}

async function loadCandidates(selfId) {
  try {
    const r = await api.todoCandidates(selfId)
    candidates.value = r.tasks || []
  } catch (e) {
    candidates.value = []
  }
}

function statusName(s) {
  return {
    ready: '可开始', waiting: '等待中', scheduled: '未开始',
    done: '已完成', dropped: '已放弃'
  }[s] || ''
}

/** 前置事项的标题（用候选表兜底，找不到就显示 #id） */
function depTitle(id) {
  const c = candidates.value.find(x => String(x.id) === String(id))
  if (c) return c.title
  const dep = tasks.value.find(x => String(x.id) === String(id))
  return dep ? dep.title : '#' + id
}

function removeDep(i) {
  const next = [...form.deps]
  next.splice(i, 1)
  form.deps = next
}

function focusFolder() {
  /* 点整行时把焦点交给下拉，交给 Element 自己处理即可 */
}

/** 改动后等 700ms 再存，避免边打边写库 */
function scheduleAutoSave() {
  if (!form.id || hydrating) return
  dirty = true
  saveState.value = 'saving'
  clearTimeout(autoTimer)
  autoTimer = setTimeout(autoSave, 700)
}

async function autoSave() {
  if (!form.id || !dirty) return
  try {
    await api.todoSave({ ...form, repeat_weekdays: (form.repeat_weekdays || []).join(',') })
    await api.todoDeps({ id: form.id, deps: form.deps || [] })
    dirty = false
    saveState.value = 'saved'
    await load()
    setTimeout(() => {
      if (saveState.value === 'saved') saveState.value = ''
    }, 2000)
  } catch (e) {
    saveState.value = ''
    ElMessage.error('自动保存失败：' + (e.message || ''))
  }
}

/** 关闭前把没存的改动立刻落库 */
async function flushSave() {
  clearTimeout(autoTimer)
  if (!dirty) return
  await autoSave()
}

async function closeDrawer() {
  await flushSave()
  dlg.value = false
}

async function dropAndClose() {
  clearTimeout(autoTimer)
  dirty = false
  toggle(form, 'drop')
  dlg.value = false
}

async function loadAttachments(taskId) {
  try {
    const r = await api.todoAttachments(taskId)
    attachments.value = r.files || []
  } catch (e) {
    attachments.value = []
  }
}

async function doUpload(opt) {
  uploading.value = true
  try {
    const fd = new FormData()
    fd.append('task_id', form.id)
    fd.append('file', opt.file)
    const res = await fetch('/api/todo/attach', { method: 'POST', body: fd, credentials: 'include' })
    const j = await res.json()
    if (!res.ok || j.ok === false) throw new Error(j.error || '上传失败')
    ElMessage.success('已上传')
    await loadAttachments(form.id)
    await load()
  } catch (e) {
    ElMessage.error(e.message || '上传失败')
  } finally {
    uploading.value = false
  }
}

async function removeAttach(f) {
  try {
    await ElMessageBox.confirm(`删除附件「${f.name}」？`, '删除', { type: 'warning' })
  } catch (e) {
    return
  }
  try {
    await api.todoAttachDelete({ id: f.id })
    await loadAttachments(form.id)
    await load()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

function kb(n) {
  if (!n) return ''
  return n > 1024 * 1024 ? (n / 1024 / 1024).toFixed(1) + ' MB' : Math.round(n / 1024) + ' KB'
}

async function openWeekly() {
  weeklyDlg.value = true
  await loadWeekly()
}

async function loadWeekly() {
  try {
    const q = {}
    if (weekRange.value && weekRange.value.length === 2) {
      q.start = weekRange.value[0]
      q.end = weekRange.value[1]
    }
    const r = await api.todoWeekly(q)
    weeklyText.value = r.text || ''
    if (!weekRange.value || !weekRange.value.length) {
      weekRange.value = [r.start, r.end]
    }
  } catch (e) {
    ElMessage.error(e.message || '生成失败')
  }
}

async function copyWeekly() {
  try {
    await navigator.clipboard.writeText(weeklyText.value)
    ElMessage.success('已复制，可以直接粘到周报里')
  } catch (e) {
    ElMessage.warning('复制失败，手动选中文本复制吧')
  }
}

function downloadWeekly() {
  // 走后端生成 Word，浏览器直接按文件下载
  const q = new URLSearchParams()
  if (weekRange.value && weekRange.value.length === 2) {
    q.set('start', weekRange.value[0])
    q.set('end', weekRange.value[1])
  }
  window.open('/api/todo/weekly/docx?' + q.toString(), '_blank')
}

async function quickAdd() {
  const title = quickTitle.value.trim()
  if (!title) return
  saving.value = true
  try {
    await api.todoSave({ title, folder_id: folderId.value || null, deps: [] })
    quickTitle.value = ''
    await load()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function save() {
  if (!form.title.trim()) return ElMessage.warning('写个标题吧')
  saving.value = true
  try {
    const payload = {
      ...form,
      repeat_weekdays: (form.repeat_weekdays || []).join(',')
    }
    const r = await api.todoSave(payload)
    const id = form.id || r.id
    if (id) await api.todoDeps({ id, deps: form.deps || [] })
    clearTimeout(autoTimer)
    dirty = false
    saveState.value = ''
    ElMessage.success('已保存')
    dlg.value = false
    await load()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function toggle(t, action) {
  const act = action || (t.status === 'done' ? 'redo' : 'done')
  try {
    const r = await api.todoToggle({ id: t.id, action: act })
    if (act === 'done' && r.next) {
      ElMessage.success(`完成，下次是 ${r.next.date}`)
    } else if (act === 'done' && r.unlocked && r.unlocked.length) {
      ElMessage.success(`完成！解锁了 ${r.unlocked.length} 项：${r.unlocked.map(x => x.title).slice(0, 3).join('、')}`)
    }
    await load()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

async function remove(t) {
  try {
    await ElMessageBox.confirm(`删除「${t.title}」？`, '删除', { type: 'warning' })
  } catch (e) {
    return
  }
  try {
    await api.todoDelete({ id: t.id })
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

async function newFolder() {
  try {
    const { value } = await ElMessageBox.prompt('文件夹名字', '新建文件夹', {
      inputPattern: /\S+/, inputErrorMessage: '不能为空'
    })
    await api.todoFolderSave({ name: value.trim() })
    await load()
  } catch (e) {
    /* 取消 */
  }
}

async function removeFolder(f) {
  try {
    await ElMessageBox.confirm(`删除文件夹「${f.name}」？里面的待办会回到「全部」。`, '删除', { type: 'warning' })
  } catch (e) {
    return
  }
  try {
    await api.todoFolderDelete({ id: f.id })
    if (String(folderId.value) === String(f.id)) folderId.value = ''
    await load()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

watch(form, () => scheduleAutoSave(), { deep: true })

onMounted(load)
</script>

<style scoped>
.todo-body { display: flex; min-height: calc(100vh - 190px); }
.todo-side {
  width: 190px; flex: none; padding: 10px 8px;
  border-right: 1px solid var(--el-border-color-lighter);
}
.side-item {
  display: flex; align-items: center; gap: 8px;
  padding: 8px 10px; border-radius: 6px; cursor: pointer;
  font-size: 13px; color: var(--brand-text);
  margin-bottom: 2px;
}
.side-item:hover { background: var(--hover-bg); }
.side-item.on { background: var(--selbar-bg); color: var(--brand-primary); font-weight: 600; }
.side-item b {
  margin-left: auto; font-size: 11.5px; font-weight: 600;
  background: var(--brand-primary); color: #fff;
  border-radius: 9px; padding: 0 6px; line-height: 17px;
}
.side-item b.warn { background: #E6A23C; }
.side-item .side-del { margin-left: auto; opacity: 0; color: #C62828; }
.side-item:hover .side-del { opacity: .8; }
.side-item.add { color: var(--brand-text-3); }
.side-sep {
  font-size: 11.5px; color: #9AA6B6; padding: 12px 10px 4px;
}

.todo-main { flex: 1; min-width: 0; padding: 12px 16px 20px; }
.quick { margin-bottom: 12px; }

.task {
  display: flex; align-items: flex-start; gap: 10px;
  padding: 11px 12px; border-radius: 8px;
  border: 1px solid var(--el-border-color-lighter);
  margin-bottom: 8px; cursor: pointer; background: var(--panel-bg, #fff);
  transition: all .15s;
}
.task:hover { border-color: var(--brand-accent); box-shadow: 0 2px 8px rgba(0,0,0,.05); }
.task.st-waiting { opacity: .72; }
.task.st-done { opacity: .6; }
.task.st-done .t-title { text-decoration: line-through; }

.tick {
  width: 20px; height: 20px; flex: none; margin-top: 1px;
  border: 1.6px solid #C3CBD6; border-radius: 50%;
  display: flex; align-items: center; justify-content: center;
  font-size: 12px; color: #fff;
}
.task.st-ready .tick { border-color: var(--brand-primary); }
.task.st-done .tick { background: #2E7D32; border-color: #2E7D32; }
.task.st-dropped .tick { background: #9AA6B6; border-color: #9AA6B6; }

.t-main { flex: 1; min-width: 0; }
.t-title { font-size: 13.5px; color: var(--brand-text); line-height: 1.5; }
.t-meta {
  display: flex; align-items: center; gap: 8px; flex-wrap: wrap;
  margin-top: 4px; font-size: 12px; color: var(--brand-text-3);
}
.t-due.late { color: #C62828; font-weight: 600; }
.t-folder { background: var(--hover-bg); border-radius: 3px; padding: 0 5px; }
.t-note { max-width: 320px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.t-ops { flex: none; opacity: 0; transition: opacity .15s; }
.task:hover .t-ops { opacity: 1; }

.empty { text-align: center; padding: 70px 0; color: var(--brand-text-3); }
.empty-icon { font-size: 40px; color: #C7E3C7; }
.empty-main { font-size: 14px; margin-top: 6px; color: var(--brand-text); }
.empty-sub { font-size: 12px; color: #9AA6B6; margin-top: 4px; }

.repeat-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.repeat-row .hint { font-size: 12px; color: var(--brand-text-3); }
.t-repeat {
  display: inline-flex; align-items: center; gap: 3px;
  color: var(--brand-primary);
}
.week-bar { display: flex; align-items: center; gap: 10px; margin-bottom: 10px; }
.week-hint { font-size: 12px; color: var(--brand-text-3); }
.week-text :deep(textarea) {
  font-family: "Microsoft YaHei", monospace;
  font-size: 13px; line-height: 1.8;
}
.dep-tip { font-size: 11.5px; color: var(--brand-text-3); margin-top: 4px; line-height: 1.6; }
/* 抽屉式编辑（仿 NextTodo 详情面板） */
.todo-drawer :deep(.el-drawer__header) { display: none; }
.todo-drawer :deep(.el-drawer__body) { padding: 0; }
.todo-drawer :deep(.el-drawer__footer) {
  border-top: 1px solid var(--el-border-color-lighter);
  padding: 10px 16px;
}
.td { padding: 18px 26px 24px; }

/* 标题 */
.td-head { display: flex; align-items: flex-start; gap: 10px; padding-bottom: 12px; }
.td-title-wrap { flex: 1; min-width: 0; }
.td-title :deep(textarea) {
  font-size: 22px; font-weight: 600; line-height: 1.35;
  border: 0 !important; box-shadow: none !important; padding: 0;
  background: transparent; color: var(--brand-text);
  resize: none;
}
.td-close { color: var(--brand-text-3); font-size: 18px; padding: 4px; }
.td-status { display: flex; gap: 8px; margin-top: 8px; flex-wrap: wrap; }
.pill {
  min-height: 22px; border-radius: 11px; padding: 0 9px;
  display: inline-flex; align-items: center; font-size: 12px; font-weight: 600;
}
.pill.ready { background: rgba(46,125,50,.12); color: #2E7D32; }
.pill.waiting { background: var(--hover-bg); color: var(--brand-text-3); }
.pill.scheduled { background: rgba(27,79,140,.12); color: var(--brand-primary); }
.pill.done, .pill.dropped { background: var(--hover-bg); color: var(--brand-text-3); }

/* 属性行 */
.td-props { border-top: .5px solid var(--el-border-color-lighter); }
.td-prop {
  display: flex; align-items: center; gap: 12px;
  min-height: 50px;
  margin: 0 -10px; padding: 0 12px;
  border-radius: 6px;
  border-bottom: .5px solid var(--el-border-color-lighter);
  transition: background .15s;
  cursor: pointer;
}
.td-prop:hover { background: var(--hover-bg); }
.td-prop-ico { font-size: 17px; color: var(--brand-text-3); width: 20px; flex: none; }
.td-prop-label { font-size: 14.5px; color: var(--brand-text); flex: none; width: 56px; }
.td-prop-val { flex: 1; min-width: 0; margin-left: 12px; width: auto; max-width: none; }

/* 用 .td-props 当锚点：Element 的日期组件根节点拿不到本组件的 scoped 标记 */
.td-props :deep(.el-input__wrapper),
.td-props :deep(.el-select__wrapper) {
  box-shadow: none !important;
  background: transparent !important;
  padding: 0 8px;
  min-height: 34px;
  border-radius: 6px;
  width: 100%;
}
.td-props :deep(.el-select),
.td-props :deep(.el-date-editor) { width: 100%; margin: 0; }
.td-props :deep(.el-select__wrapper) { padding-right: 4px; }
.td-props :deep(.el-input__inner),
.td-props :deep(.el-input__prefix),
.td-props :deep(.el-input__suffix) { color: var(--brand-text-3); }
.td-props :deep(.el-input__inner) {
  text-align: right; font-size: 13.5px;
}
.td-props :deep(.el-select__placeholder),
.td-props :deep(.el-select__selected-item) {
  text-align: right; font-size: 13.5px; color: var(--brand-text-3);
  justify-content: flex-end;
}
.td-props :deep(.el-select__placeholder.is-transparent) { color: var(--brand-text-3); }

/* 行首已有图标，日期组件自带的前缀图标就别显示了 */
.td-props :deep(.el-input__prefix) { display: none; }
.td-props :deep(.el-input__inner) { padding-right: 2px; }

/* 整行已经变色，控件本身保持透明 */
.td-prop:hover :deep(.el-input__wrapper),
.td-prop:hover :deep(.el-select__wrapper) {
  background: transparent !important;
  box-shadow: none !important;
}
.td-prop-sub { align-items: flex-start; padding-top: 10px; padding-bottom: 10px; }
.td-prop-sub { border-bottom: .5px solid var(--el-border-color-lighter); }
.td-inline { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-left: auto; }
.td-inline .hint { font-size: 12.5px; color: var(--brand-text-3); }

/* 分区 */
.td-sec { margin-top: 22px; }
.td-sec h3 {
  margin: 0 0 6px; font-size: 13px; font-weight: 600;
  color: var(--brand-text-3);
}
.td-sec-sub { margin: 0 0 10px; font-size: 12px; color: var(--brand-text-3); }
.td-muted { font-size: 12.5px; color: var(--brand-text-3); padding: 6px 0; }

/* 描述 */
.td-md :deep(textarea) {
  font-size: 14.5px; line-height: 1.7;
  border: 0 !important; box-shadow: none !important; padding: 0;
  background: transparent; color: var(--brand-text); resize: none;
}

/* 附件 */
.td-file {
  display: flex; align-items: center; gap: 8px;
  min-height: 42px; padding: 0 2px;
  border-bottom: .5px solid var(--el-border-color-lighter);
  font-size: 13.5px;
}
.td-file-name {
  color: var(--brand-text); text-decoration: none;
  max-width: 300px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.td-file-name:hover { color: var(--brand-primary); text-decoration: underline; }
.td-file-size { margin-left: auto; font-size: 12px; color: var(--brand-text-3); }
.td-file-x {
  border: 0; background: transparent; cursor: pointer;
  color: var(--brand-text-3); padding: 2px 4px; display: flex;
}
.td-file-x:hover { color: #C62828; }

.td-add {
  display: flex; align-items: center; gap: 8px;
  min-height: 42px; padding: 0 2px; cursor: pointer;
  color: var(--brand-primary); font-size: 13.5px; font-weight: 500;
}
.td-add:hover { background: var(--hover-bg); border-radius: 6px; }

/* 前置 */
.td-dep {
  display: flex; align-items: center; gap: 10px;
  min-height: 44px; padding: 0 2px;
  border-bottom: .5px solid var(--el-border-color-lighter);
  font-size: 13.5px;
}
.td-dep .dot {
  width: 10px; height: 10px; border-radius: 5px;
  border: 2px solid var(--brand-primary); flex: none; margin: 0 5px;
}
.td-dep-title { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.td-dep-pick { width: 100%; margin-top: 4px; }
.td-dep-pick :deep(.el-select__wrapper) {
  box-shadow: none !important; background: transparent !important;
  color: var(--brand-primary); padding-left: 2px;
}
.td-dep-pick :deep(.el-select__placeholder) { color: var(--brand-primary); font-size: 13.5px; }

.td-foot { display: flex; align-items: center; gap: 8px; }
.td-save-state {
  font-size: 12px; color: var(--brand-text-3);
  transition: opacity .2s;
}
.td-save-state.saving { color: var(--brand-primary); }
.td-save-state.saved { color: #2E7D32; }
.attach-empty { font-size: 12px; color: var(--brand-text-3); margin-bottom: 8px; }
.attach-item {
  display: flex; align-items: center; gap: 8px;
  padding: 6px 8px; border-radius: 6px;
  border: 1px solid var(--el-border-color-lighter);
  margin-bottom: 6px; font-size: 12.5px;
}
.attach-name { color: var(--brand-primary); text-decoration: none; max-width: 240px;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.attach-name:hover { text-decoration: underline; }
.attach-size, .attach-who { color: var(--brand-text-3); font-size: 11.5px; }
.attach-who { margin-left: auto; }
.attach-tip { font-size: 11.5px; color: var(--brand-text-3); margin-top: 4px; }
.t-attach { display: inline-flex; align-items: center; gap: 2px; }
.form-row { display: flex; gap: 12px; }
.form-row > * { flex: 1; }
</style>
