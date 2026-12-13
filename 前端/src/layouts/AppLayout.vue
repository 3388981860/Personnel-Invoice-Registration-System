<template>
  <div class="app-shell">
    <!-- 左侧导航 -->
    <aside class="sidebar">
      <div class="sb-logo"><span class="logo"><svg viewBox="0 0 24 24" width="18" height="18" fill="currentColor" aria-hidden="true"><path d="M12 2.6 21.4 7.4H2.6L12 2.6Z"/><rect x="4.6" y="9.1" width="2.5" height="8.2" rx=".5"/><rect x="10.75" y="9.1" width="2.5" height="8.2" rx=".5"/><rect x="16.9" y="9.1" width="2.5" height="8.2" rx=".5"/><rect x="2.9" y="18.4" width="18.2" height="2.5" rx=".7"/><rect x="9.9" y="20.9" width="4.2" height="1.4" rx=".4"/></svg></span><b>人数行政平台</b></div>

      <nav class="sb-nav" :class="{ editing: menuEdit }">
        <div v-if="menuEdit" class="sb-edit-hint">
          <span>按住任意菜单拖动排序</span>
          <span class="sb-reset" @click.stop="resetOrder">恢复默认</span>
        </div>
        <template v-for="group in visibleGroups" :key="group.name">
          <div class="sb-group">{{ group.name }}</div>
          <div
            v-for="(item, idx) in group.items"
            :key="item.name"
            class="sb-item"
            :class="{
              on: route.name === item.name,
              dragging: drag && drag.name === item.name,
              'drag-over': dragOver.group === group.name && dragOver.idx === idx,
              editing: menuEdit
            }"
            :draggable="menuEdit"
            @dragstart="onDragStart($event, group, item)"
            @dragover.prevent="onDragOver($event, group, idx)"
            @dragleave="onDragLeave(group, idx)"
            @drop.prevent="onDrop(group, idx)"
            @dragend="onDragEnd"
            @click="menuEdit ? null : go(item)"
          >
            <span v-if="menuEdit" class="sb-grip-lead">⠿</span>
            <el-icon><component :is="item.icon" /></el-icon>
            <span>{{ item.title }}</span>
            <span
              v-if="!menuEdit"
              class="sb-grip"
              title="按住这里拖动排序"
              draggable="true"
              @dragstart.stop="onDragStart($event, group, item)"
              @dragend.stop="onDragEnd"
              @click.stop
            >⠿</span>
            <span v-if="item.name === 'pending' && state.pendingReviews" class="badge">
              {{ state.pendingReviews > 99 ? '99+' : state.pendingReviews }}
            </span>
          </div>
</template>

        <template v-if="state.canOpenLocal && isAdmin">
          <div class="sb-group">系统</div>
          <div class="sb-item" @click="openFolder('archive')">
            <el-icon><FolderOpened /></el-icon><span>发票存档</span>
          </div>
          <div class="sb-item" @click="openFolder('data')">
            <el-icon><Coin /></el-icon><span>数据目录</span>
          </div>
        </template>
      </nav>

      <div class="sb-foot">
        <span class="sb-spacer" />
        <button class="skin-entry" :class="{ on: menuEdit }" title="整理菜单顺序"
                @click="menuEdit = !menuEdit">
          <el-icon><Rank /></el-icon>
          <span>{{ menuEdit ? '完成' : '整理菜单' }}</span>
        </button>
        <button class="skin-entry" title="切换主题" @click="themeDlg = true">
          <el-icon><Brush /></el-icon>
          <span>主题</span>
        </button>
      </div>
    </aside>

    <!-- 右侧主区 -->
    <div class="main-area">
      <header class="topbar">
        <div class="crumb">{{ crumb }}</div>

        <!-- 全局信息：最新公告 + 时间 -->
        <div class="top-global">
          <div v-if="latestNotice" class="g-notice" @click="goNotice">
            <el-icon><Bell /></el-icon>
            <span class="g-label">公告</span>
            <span class="g-text ellipsis">{{ latestNotice.title }}</span>
          </div>
          <div class="g-clock">
            <span class="g-time">{{ clockText }}</span>
          </div>
        </div>

        <div class="top-actions">
          <el-badge :value="state.unread" :hidden="!state.unread" :max="99">
            <el-button :icon="Bell" circle @click="openNotify" />
          </el-badge>

          <el-dropdown trigger="click" @command="onUserCommand">
            <span class="user-chip">
              <el-avatar :size="24" class="avatar-brand" style="font-size:12px">{{ avatarText }}</el-avatar>
              <span class="ellipsis" style="max-width:90px">{{ state.me?.display_name || state.me?.username }}</span>
              <el-icon><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>{{ state.me?.username }} · {{ isAdmin ? '管理员' : '普通用户' }}</el-dropdown-item>
                <el-dropdown-item command="theme" divided :icon="Brush">更换主题</el-dropdown-item>
        <el-dropdown-item command="account" :icon="Setting">账号设置</el-dropdown-item>
                <el-dropdown-item command="logout" :icon="SwitchButton">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <main class="content">
        <router-view />
      </main>
    </div>

    <AccountDialog v-model="accountVisible" @saved="onAccountSaved" />
    <NotifyDrawer v-model="notifyVisible" @read="onNotifyRead" />
  </div>
  <ThemeGallery v-model="themeDlg" />
</template>

<script setup>
import { computed, ref, onMounted, onBeforeUnmount, onUnmounted , reactive , watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  EditPen, Tickets, Clock, Files, DataAnalysis, User, Document,
  FolderOpened, Coin, Bell, ArrowDown, Setting, SwitchButton, Box, Stamp, Brush
, List , Rank } from '@element-plus/icons-vue'

import { api } from '../api'
import { state, isAdmin, can, refreshBadges, applyStats } from '../store'
import { skin } from '../theme'
import ThemeGallery from '../components/ThemeGallery.vue'
import AccountDialog from '../components/AccountDialog.vue'
import NotifyDrawer from '../components/NotifyDrawer.vue'

const route = useRoute()
const router = useRouter()
const accountVisible = ref(false)
const notifyVisible = ref(false)

const allGroups = [
  {
    name: '业务',
    items: [
      { name: 'entry', title: '新建报销单', icon: EditPen },
      { name: 'todos', title: '待办', icon: List, perm: 'todo' },
      { name: 'ledger', title: '发票登记', icon: Tickets },
      { name: 'pending', title: '待审核', icon: Clock, perm: 'review' },
      { name: 'seal', title: '用印申请', icon: Stamp },
      { name: 'contracts', title: '合同台账', icon: Files, perm: 'contracts' },
  { name: 'invoice-requests', title: '开票申请', icon: Document, perm: 'contracts' },
  { name: 'notice', title: '公告', icon: Bell },
  { name: 'tools', title: '工具箱', icon: Box }
    ]
  },
  {
    name: '管理',
    items: [
      { name: 'attendance', title: '考勤看板', icon: Clock, perm: 'attendance' },
      { name: 'assets', title: '固定资产', icon: Box, perm: 'assets' },
      { name: 'stats', title: '数据总览', icon: DataAnalysis, perm: 'stats' },
      { name: 'users', title: '用户管理', icon: User, perm: 'users' },
      { name: 'dict', title: '数据字典', icon: Document, perm: 'dict' },
      { name: 'logs', title: '操作日志', icon: Document, perm: 'logs' }
    ]
  }
]

/* ---------------- 菜单拖拽排序（按账号存在本地） ---------------- */
const ORDER_KEY = () => `sb-order-${state.me?.id || 'anon'}`

const savedOrder = ref({})
try {
  savedOrder.value = JSON.parse(localStorage.getItem(ORDER_KEY()) || '{}')
} catch (e) {
  savedOrder.value = {}
}

// 登录态变化后重新读取该账号保存的顺序
watch(() => state.me?.id, () => {
  try {
    savedOrder.value = JSON.parse(localStorage.getItem(ORDER_KEY()) || '{}')
  } catch (e) {
    savedOrder.value = {}
  }
})

/** 整理菜单：进去后整行可拖、点行不跳转 */
const menuEdit = ref(false)

function resetOrder() {
  savedOrder.value = {}
  try {
    localStorage.removeItem(ORDER_KEY())
  } catch (e) {
    /* 忽略 */
  }
  ElMessage.success('已恢复默认顺序')
}

const drag = ref(null)                       // 正在拖的项
const dragOver = reactive({ group: '', idx: -1 })

function onDragStart(e, group, item) {
  drag.value = { name: item.name, group: group.name }
  try {
    e.dataTransfer.effectAllowed = 'move'
    e.dataTransfer.setData('text/plain', item.name)
  } catch (err) {
    /* 忽略 */
  }
}

function onDragOver(e, group, idx) {
  if (!drag.value || drag.value.group !== group.name) return
  dragOver.group = group.name
  dragOver.idx = idx
}

function onDragLeave(group, idx) {
  if (dragOver.group === group && dragOver.idx === idx) {
    dragOver.idx = -1
  }
}

function onDrop(group, idx) {
  const from = drag.value
  dragOver.idx = -1
  dragOver.group = ''
  if (!from || from.group !== group.name) {
    drag.value = null
    return
  }
  // 当前组实际的顺序
  const names = group.items.map(i => i.name)
  const oldIdx = names.indexOf(from.name)
  if (oldIdx < 0 || oldIdx === idx) {
    drag.value = null
    return
  }
  names.splice(oldIdx, 1)
  names.splice(idx, 0, from.name)

  savedOrder.value = { ...savedOrder.value, [group.name]: names }
  try {
    localStorage.setItem(ORDER_KEY(), JSON.stringify(savedOrder.value))
  } catch (e) {
    /* 存不了就算了，本次会话仍然生效 */
  }
  drag.value = null
}

function onDragEnd() {
  drag.value = null
  dragOver.idx = -1
  dragOver.group = ''
}

/** 只留下有权限的菜单项；整组都空就不显示这一组；按保存的顺序排 */
const visibleGroups = computed(() =>
  allGroups
    .map(g => {
      const items = g.items.filter(it => !it.perm || can(it.perm))
      const order = savedOrder.value[g.name]
      if (Array.isArray(order) && order.length) {
        items.sort((a, b) => {
          const ia = order.indexOf(a.name)
          const ib = order.indexOf(b.name)
          return (ia < 0 ? 999 : ia) - (ib < 0 ? 999 : ib)
        })
      }
      return { ...g, items }
    })
    .filter(g => g.items.length > 0)
)

const s = computed(() => state.stats || {})
/** 顶栏最新公告 */
const latestNotice = ref(null)

/** 顶栏时钟 */
const clockText = ref('')
let badgeTimer = null
const themeDlg = ref(false)
let clockTimer = null

function tickClock() {
  const d = new Date()
  const p = n => String(n).padStart(2, '0')
  const wd = '日一二三四五六'[d.getDay()]
  clockText.value = `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} 周${wd} ${p(d.getHours())}:${p(d.getMinutes())}`
}

async function loadLatestNotice() {
  try {
    const r = await api.announcements()
    const list = r.announcements || []
    latestNotice.value = list.length ? list[0] : null
  } catch (e) {
    latestNotice.value = null
  }
}

function goNotice() {
  router.push({ name: 'notice' })
}

const crumb = computed(() => {
  const m = route.meta || {}
  return m.title ? `${m.group} · ${m.title}` : ''
})
const avatarText = computed(() => {
  const n = state.me?.display_name || state.me?.username || '?'
  return n.slice(0, 1)
})

function money(v) {
  const n = Number(v || 0)
  return '¥' + n.toFixed(2).replace(/\B(?=(\d{3})+(?!\d))/g, ',')
}

function go(item) {
  if (route.name === item.name) return
  router.push({ name: item.name })
}

async function openFolder(kind) {
  try {
    await api.ping()
    await fetch('/api/openfolder', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ target: kind })
    })
  } catch (e) {
    ElMessage.error('打不开文件夹')
  }
}

function openNotify() {
  notifyVisible.value = true
}

onBeforeUnmount(() => {
  if (clockTimer) clearInterval(clockTimer)
})

function onNotifyRead(unread) {
  state.unread = unread
}

async function onUserCommand(cmd) {
  if (cmd === 'theme') {
    themeDlg.value = true
    return
  }
  if (cmd === 'account') {
    accountVisible.value = true
  } else if (cmd === 'logout') {
    try {
      await ElMessageBox.confirm('确定退出登录吗？', '退出', { type: 'warning' })
    } catch (e) { return }
    await api.logout().catch(() => {})
    state.me = null
    state.ready = false
    router.push({ name: 'login' })
  }
}

function onAccountSaved() {
  ElMessage.success('已保存')
}

onMounted(async () => {
  tickClock()
  clockTimer = setInterval(tickClock, 30000)
  loadLatestNotice()
  try {
    const r = await api.list({ limit: 1 })
    applyStats(r.stats)
  } catch (e) { /* 忽略 */ }
  refreshBadges()
  // 别人审掉的单，自己这边也能及时掉数字（切回页面时立刻刷一次）
  badgeTimer = setInterval(() => {
    if (document.visibilityState === 'visible') refreshBadges()
  }, 60000)
  document.addEventListener('visibilitychange', onVisible)
})

function onVisible() {
  if (document.visibilityState === 'visible') refreshBadges()
}

onUnmounted(() => {
  if (badgeTimer) clearInterval(badgeTimer)
  document.removeEventListener('visibilitychange', onVisible)
  if (clockTimer) clearInterval(clockTimer)
})
</script>

<style scoped>
.user-chip {
  display: flex; align-items: center; gap: 7px;
  height: 32px; padding: 0 10px 0 4px;
  border: 1px solid #E5E7EB; border-radius: 4px;
  cursor: pointer; font-size: 13px;
}
.user-chip:hover { border-color: var(--el-color-primary); }
</style>
