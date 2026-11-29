<script setup lang="ts">
/**
 * 主布局 —— 设置型侧边栏 + 内容区。
 *
 * 设计取向（参考主流 AI Agent 产品）：
 * 1. 对话是主入口：侧边栏顶部固定「智能对话」，聊天页全宽铺满，不再叠加第二层顶栏；
 * 2. 侧边栏只保留「智能对话」与底部「设置中心」：功能页面（模型/邮箱/工具/分类/记忆/评测/
 *    招聘业务等）不再平铺在侧边栏，统一从设置中心抽屉进入；
 * 3. 侧边栏支持收起/展开：收起后仅保留图标（悬浮有文字提示），状态持久化到 localStorage；
 * 4. 响应式：视口小于 1200px 自动收起，回到宽屏时恢复用户手动选择。
 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { logout } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'

interface MenuItem {
  path: string
  label: string
  icon: string
  desc: string
}

interface MenuGroup {
  title: string
  items: MenuItem[]
}

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

/** 侧边栏收起状态：窄屏自动收起，宽屏恢复用户上次的手动选择 */
const COLLAPSE_KEY = 'layout.sidebar.collapsed'
const prefersCollapsed = ref(localStorage.getItem(COLLAPSE_KEY) === '1')
const collapsed = ref(prefersCollapsed.value)
const viewportWidth = ref(window.innerWidth)

/** 设置面板（抽屉）开关 */
const settingsVisible = ref(false)
/** 抽屉宽度：窄屏全屏，宽屏固定 460px */
const drawerSize = computed(() => (viewportWidth.value < 720 ? '100%' : '460px'))

/** 当前是否对话页：对话页隐藏外层顶栏，让聊天区域全宽铺满 */
const isChat = computed(() => route.path.startsWith('/llm/chat'))

/**
 * 侧边栏菜单：聚焦「设置」语义。
 * - 系统设置：模型、邮箱、工具、分类等基础配置；
 * - 数据与评测：记忆与效果评估；
 * - 业务配置：招聘流程相关页面（低频，放最后）。
 */
const menuGroups = computed<MenuGroup[]>(() => [
  {
    title: '系统设置',
    items: [
      { path: '/llm/models', label: '模型管理', icon: 'Cpu', desc: '录入、激活共享或私有 LLM 模型' },
      { path: '/emails',     label: '邮箱绑定', icon: 'Message', desc: '绑定邮箱并配置 IMAP 连接' },
      { path: '/tools',      label: '工具分类', icon: 'Grid', desc: '查看工具目录并控制启用状态' },
      { path: '/personal-tools', label: '个人工具', icon: 'Tools', desc: '接入 HTTP / MCP / 自定义函数工具' },
      ...(auth.isRoot
        ? [{ path: '/categories', label: '分类管理', icon: 'Menu', desc: '维护模型分类（仅 ROOT）' }]
        : []),
    ],
  },
  {
    title: '数据与评测',
    items: [
      { path: '/memories', label: '记忆管理', icon: 'Collection', desc: '查看、导出或清空 Agent 记忆' },
      { path: '/eval',     label: '评测看板', icon: 'DataAnalysis', desc: '工具准确率、长任务 P95、黄金用例' },
    ],
  },
  {
    title: '业务配置',
    items: [
      { path: '/jobs',          label: '岗位管理', icon: 'Tickets', desc: '维护岗位 JD 与任职要求' },
      { path: '/resumes',       label: '简历管理', icon: 'Document', desc: '上传、解析与修正简历' },
      { path: '/matching',      label: '简历匹配', icon: 'Connection', desc: '配置权重并查看匹配结果' },
      { path: '/interviews',    label: '面试邀约', icon: 'Calendar', desc: '查看邀约状态与面试安排' },
      { path: '/mail-sync',     label: '邮件同步', icon: 'Download', desc: '同步邮箱邮件到本地用于分类' },
      { path: '/mail-classify', label: '邮件分类', icon: 'Checked', desc: '查看分类结果与人工审核' },
    ],
  },
])

/** 顶栏面包屑：当前页面所属分组与名称 */
const currentGroup = computed(() => {
  for (const group of menuGroups.value) {
    if (group.items.some((item) => item.path === route.path)) {
      return group.title
    }
  }
  return '工作台'
})

const currentLabel = computed(() => {
  for (const group of menuGroups.value) {
    const hit = group.items.find((item) => item.path === route.path)
    if (hit) return hit.label
  }
  return isChat.value ? '智能对话' : '工作台'
})

/** 用户头像文字：取用户名首字符 */
const userInitial = computed(() => (auth.user?.username || 'U').slice(0, 1).toUpperCase())

/** 收起/展开：宽屏下记住用户选择，窄屏不覆盖偏好 */
function toggleCollapse() {
  collapsed.value = !collapsed.value
  if (viewportWidth.value >= 1200) {
    prefersCollapsed.value = collapsed.value
    localStorage.setItem(COLLAPSE_KEY, collapsed.value ? '1' : '0')
  }
}

/** 视口变化：窄屏自动收起，宽屏恢复手动偏好 */
function handleResize() {
  viewportWidth.value = window.innerWidth
  collapsed.value = viewportWidth.value < 1200 ? true : prefersCollapsed.value
}

function goChat() {
  if (route.path !== '/llm/chat') {
    router.push('/llm/chat')
  }
}

/** 设置面板中的跳转：先关抽屉再导航 */
function openSetting(path: string) {
  settingsVisible.value = false
  if (route.path !== path) {
    router.push(path)
  }
}

async function handleLogout() {
  try {
    await ElMessageBox.confirm('确认退出登录？', '提示', { type: 'warning' })
    // 后端作废 refreshToken（防止重放）
    if (auth.refreshToken) {
      try { await logout(auth.refreshToken) } catch { /* 即使后端失败，前端也应清掉 */ }
    }
    auth.clear()
    router.replace('/login')
  } catch { /* 用户取消 */ }
}

onMounted(() => {
  // 首次进入按视口决定是否收起（窄屏优先保证内容区宽度）
  collapsed.value = window.innerWidth < 1200 ? true : prefersCollapsed.value
  window.addEventListener('resize', handleResize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
})
</script>

<template>
  <el-container class="layout">
    <!-- ==================== 左侧设置型侧边栏 ==================== -->
    <el-aside :width="collapsed ? '66px' : '248px'" :class="['aside', { 'is-collapsed': collapsed }]">
      <div class="brand">
        <div class="brand-mark">R</div>
        <div v-if="!collapsed" class="brand-text">
          <span class="brand-name">Recruit Agent</span>
          <span class="brand-sub">企业招聘智能体</span>
        </div>
      </div>

      <!-- 收起/展开触发按钮：固定在侧边栏右侧边缘，任何状态下都可见 -->
      <el-tooltip :content="collapsed ? '展开侧边栏' : '收起侧边栏'" placement="right" :show-after="200">
        <button class="collapse-fab" type="button" aria-label="切换侧边栏" @click="toggleCollapse">
          <el-icon><Expand v-if="collapsed" /><Fold v-else /></el-icon>
        </button>
      </el-tooltip>

      <div class="aside-scroll">
        <!-- 主入口：对话（视觉上与设置项区分开） -->
        <el-tooltip content="智能对话" placement="right" :disabled="!collapsed" :show-after="200">
          <button class="chat-entry" :class="{ active: isChat }" type="button" @click="goChat">
            <el-icon><ChatDotRound /></el-icon>
            <span v-if="!collapsed">智能对话</span>
          </button>
        </el-tooltip>

        <!--
          侧边栏不再直接平铺功能菜单：按需求只保留底部「设置中心」入口，
          各功能页面统一从设置中心抽屉进入（菜单数据仍由 menuGroups 提供给抽屉与面包屑）。
        -->
      </div>

      <!-- 底部：设置面板入口 + 用户信息 -->
      <div class="aside-footer">
        <el-tooltip content="设置中心" placement="right" :disabled="!collapsed" :show-after="200">
          <button class="footer-entry" type="button" @click="settingsVisible = true">
            <el-icon><Setting /></el-icon>
            <span v-if="!collapsed">设置中心</span>
          </button>
        </el-tooltip>

        <div class="user-box">
          <div class="avatar">{{ userInitial }}</div>
          <div v-if="!collapsed" class="user-meta">
            <span class="user-name">{{ auth.user?.username }}</span>
            <el-tag :type="auth.isRoot ? 'danger' : 'info'" size="small" effect="plain">
              {{ auth.isRoot ? 'ROOT' : 'USER' }}
            </el-tag>
          </div>
          <el-tooltip content="退出登录" placement="top" :show-after="200">
            <button class="logout-btn" type="button" aria-label="退出登录" @click="handleLogout">
              <el-icon><SwitchButton /></el-icon>
            </button>
          </el-tooltip>
        </div>
      </div>
    </el-aside>

    <!-- ==================== 右侧内容区 ==================== -->
    <el-container class="workbench">
      <!-- 非对话页显示轻量顶栏；对话页由 Chat.vue 自带工具栏承担 -->
      <el-header v-if="!isChat" class="topbar">
        <div class="crumb">
          <span class="crumb-group">{{ currentGroup }}</span>
          <el-icon class="crumb-sep"><ArrowRight /></el-icon>
          <span class="crumb-title">{{ currentLabel }}</span>
        </div>
        <el-button link type="primary" class="back-chat" @click="goChat">
          <el-icon><ChatDotRound /></el-icon>
          <span>返回对话</span>
        </el-button>
      </el-header>

      <el-main :class="['main', isChat ? 'main-chat' : '']">
        <router-view v-slot="{ Component }">
          <transition name="fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </el-main>
    </el-container>

    <!-- ==================== 设置面板（抽屉） ==================== -->
    <el-drawer v-model="settingsVisible" title="设置中心" :size="drawerSize">
      <p class="drawer-tip">对话是主入口；这里集中管理系统配置、数据与业务参数。</p>
      <section v-for="group in menuGroups" :key="group.title" class="drawer-group">
        <h4 class="drawer-group-title">{{ group.title }}</h4>
        <button
          v-for="item in group.items"
          :key="item.path"
          class="drawer-item"
          type="button"
          @click="openSetting(item.path)"
        >
          <span class="drawer-icon"><el-icon><component :is="item.icon" /></el-icon></span>
          <span class="drawer-text">
            <span class="drawer-label">{{ item.label }}</span>
            <span class="drawer-desc">{{ item.desc }}</span>
          </span>
          <el-icon class="drawer-arrow"><ArrowRight /></el-icon>
        </button>
      </section>
    </el-drawer>
  </el-container>
</template>

<style scoped>
/* ==================== 整体骨架 ==================== */
.layout {
  height: 100vh;
  overflow: hidden;
  background: #f6f7f9;
}

.workbench {
  min-width: 0;
  height: 100vh;
  display: flex;
  flex-direction: column;
}

/* ==================== 侧边栏 ==================== */
.aside {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100vh;
  background: #ffffff;
  border-right: 1px solid #ebedf0;
  transition: width 0.22s ease;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 56px;
  padding: 0 14px;
  flex-shrink: 0;
}

.is-collapsed .brand {
  justify-content: center;
  padding: 0;
}

.brand-mark {
  width: 32px;
  height: 32px;
  flex-shrink: 0;
  border-radius: 9px;
  background: linear-gradient(135deg, #4f46e5, #2563eb);
  color: #ffffff;
  font-size: 16px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 4px 10px rgba(37, 99, 235, 0.25);
}

.brand-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.2;
}

.brand-name {
  font-size: 14px;
  font-weight: 600;
  color: #1f2329;
  white-space: nowrap;
}

.brand-sub {
  font-size: 11px;
  color: #9ca3af;
  white-space: nowrap;
}

/* 收起/展开按钮：贴在侧边栏右边缘，白底描边，任何宽度下都清晰可见 */
.collapse-fab {
  position: absolute;
  top: 16px;
  right: -12px;
  z-index: 20;
  width: 24px;
  height: 24px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  border: 1px solid #e5e7eb;
  background: #ffffff;
  color: #6b7280;
  cursor: pointer;
  box-shadow: 0 2px 6px rgba(15, 23, 42, 0.08);
  transition: color 0.15s, border-color 0.15s, box-shadow 0.15s;
}

.collapse-fab:hover {
  color: #2563eb;
  border-color: #bfdbfe;
  box-shadow: 0 2px 8px rgba(37, 99, 235, 0.18);
}

.collapse-fab .el-icon {
  font-size: 12px;
}

.aside-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
  padding: 4px 0 8px;
}

.aside-scroll::-webkit-scrollbar {
  width: 6px;
}

.aside-scroll::-webkit-scrollbar-thumb {
  background: #e5e7eb;
  border-radius: 3px;
}

.aside-scroll::-webkit-scrollbar-thumb:hover {
  background: #d1d5db;
}

/* 主入口：智能对话 */
.chat-entry {
  display: flex;
  align-items: center;
  gap: 10px;
  width: calc(100% - 24px);
  height: 40px;
  margin: 4px 12px 8px;
  padding: 0 12px;
  border: none;
  border-radius: 10px;
  background: #f3f5f9;
  color: #1f2329;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition: background 0.15s, color 0.15s;
}

.chat-entry:hover {
  background: #e9eefb;
  color: #2563eb;
}

.chat-entry.active {
  background: #e8f0fe;
  color: #2563eb;
  font-weight: 600;
}

.chat-entry .el-icon {
  font-size: 18px;
  flex-shrink: 0;
}

.is-collapsed .chat-entry {
  width: 44px;
  margin: 4px auto 8px;
  padding: 0;
  justify-content: center;
}

/* 菜单：去除 Element 默认深色/边框，改为浅色圆角列表 */
.aside :deep(.el-menu) {
  border-right: none;
  background: transparent;
  padding: 0 12px;
}

.aside.is-collapsed :deep(.el-menu) {
  padding: 0;
}

.aside :deep(.el-menu-item-group__title) {
  padding: 14px 10px 6px;
  font-size: 12px;
  line-height: 1;
  color: #9ca3af;
  letter-spacing: 0.03em;
}

/* 收起后隐藏分组标题，只留图标 */
.aside.is-collapsed :deep(.el-menu-item-group__title) {
  display: none;
}

.aside :deep(.el-menu-item) {
  height: 40px;
  line-height: 40px;
  margin: 2px 0;
  border-radius: 10px;
  color: #4b5563;
  font-size: 14px;
  transition: background 0.15s, color 0.15s;
}

.aside :deep(.el-menu-item:hover) {
  background: #f3f4f6;
  color: #111827;
}

.aside :deep(.el-menu-item.is-active) {
  background: #eef4ff;
  color: #2563eb;
  font-weight: 600;
}

.aside :deep(.el-menu-item .el-icon) {
  font-size: 18px;
}

/* ==================== 侧边栏底部 ==================== */
.aside-footer {
  flex-shrink: 0;
  padding: 8px 12px 12px;
  border-top: 1px solid #f0f1f3;
}

.footer-entry {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  height: 38px;
  padding: 0 12px;
  border: none;
  border-radius: 10px;
  background: transparent;
  color: #4b5563;
  font-size: 14px;
  cursor: pointer;
  transition: background 0.15s, color 0.15s;
}

.footer-entry:hover {
  background: #f3f4f6;
  color: #111827;
}

.footer-entry .el-icon {
  font-size: 18px;
  flex-shrink: 0;
}

.is-collapsed .aside-footer {
  padding: 8px 6px 10px;
}

.is-collapsed .footer-entry {
  width: 44px;
  margin: 0 auto;
  padding: 0;
  justify-content: center;
}

.user-box {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
  padding: 8px;
  border-radius: 10px;
  background: #f7f8fa;
}

.is-collapsed .user-box {
  flex-direction: column;
  gap: 6px;
  padding: 6px 0;
  background: transparent;
}

.avatar {
  width: 32px;
  height: 32px;
  flex-shrink: 0;
  border-radius: 50%;
  background: #e8f0fe;
  color: #2563eb;
  font-size: 13px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
}

.user-meta {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.user-name {
  font-size: 13px;
  color: #1f2329;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-meta :deep(.el-tag) {
  align-self: flex-start;
  height: 18px;
  padding: 0 6px;
  font-size: 11px;
}

.logout-btn {
  flex-shrink: 0;
  width: 28px;
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: #9ca3af;
  cursor: pointer;
  transition: background 0.15s, color 0.15s;
}

.logout-btn:hover {
  background: #fee2e2;
  color: #dc2626;
}

/* ==================== 顶栏（仅非对话页） ==================== */
.topbar {
  height: 56px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px;
  background: #ffffff;
  border-bottom: 1px solid #ebedf0;
}

.crumb {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
}

.crumb-group {
  color: #9ca3af;
}

.crumb-sep {
  font-size: 12px;
  color: #c0c4cc;
}

.crumb-title {
  color: #1f2329;
  font-weight: 600;
}

.back-chat {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
}

/* ==================== 内容区 ==================== */
.main {
  padding: 20px;
  background: #f6f7f9;
  overflow: auto;
}

/* 对话页铺满：去掉外层内边距与顶栏，由 Chat.vue 自身工具栏承担导航 */
.main-chat {
  padding: 12px;
  overflow: hidden;
}

/* Chat.vue 内部写死了 calc(100vh - 100px)（适配旧的外层顶栏）；
   对话页改为全宽铺满后必须覆盖，否则会出现底部被裁剪/留白 */
.main-chat :deep(.chat-wrap) {
  height: 100% !important;
}

/* 对话页工具栏在中等宽度下允许换行，避免「当前模型」被压成竖排文字 */
.main-chat :deep(.chat-header) {
  flex-wrap: wrap;
  row-gap: 8px;
}

.main-chat :deep(.chat-header .title) {
  white-space: nowrap;
}

.main-chat :deep(.chat-header .model-info) {
  flex-wrap: wrap;
  row-gap: 6px;
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.15s;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

/* ==================== 设置面板（抽屉） ==================== */
.drawer-tip {
  margin: 0 0 16px;
  padding: 10px 12px;
  border-radius: 10px;
  background: #f7f8fa;
  color: #6b7280;
  font-size: 13px;
  line-height: 1.6;
}

.drawer-group {
  margin-bottom: 20px;
}

.drawer-group-title {
  margin: 0 0 8px;
  padding-left: 4px;
  font-size: 12px;
  font-weight: 600;
  color: #9ca3af;
  letter-spacing: 0.04em;
}

.drawer-item {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  padding: 10px 12px;
  margin-bottom: 4px;
  border: 1px solid transparent;
  border-radius: 12px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background 0.15s, border-color 0.15s;
}

.drawer-item:hover {
  background: #f7f8fa;
  border-color: #ebedf0;
}

.drawer-icon {
  width: 34px;
  height: 34px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 10px;
  background: #eef4ff;
  color: #2563eb;
}

.drawer-icon .el-icon {
  font-size: 18px;
}

.drawer-text {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.drawer-label {
  font-size: 14px;
  color: #1f2329;
  font-weight: 500;
}

.drawer-desc {
  font-size: 12px;
  color: #9ca3af;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.drawer-arrow {
  flex-shrink: 0;
  font-size: 13px;
  color: #c0c4cc;
}

/* ==================== 响应式 ==================== */
@media (max-width: 1100px) {
  /* 中等宽度收窄历史会话面板，把空间让给对话正文 */
  .main-chat :deep(.session-side) {
    width: 190px;
  }
}

@media (max-width: 820px) {
  /* 小屏优先保证对话正文可读性：隐藏历史会话面板，仍可通过工具栏新建对话 */
  .main-chat :deep(.session-side) {
    display: none;
  }
}

@media (max-width: 768px) {
  .topbar {
    padding: 0 12px;
  }

  .main {
    padding: 12px;
  }

  .main-chat {
    padding: 8px;
  }

  .brand-sub {
    display: none;
  }
}
</style>
