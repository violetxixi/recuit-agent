<script setup lang="ts">
/**
 * 主布局 —— 侧边栏 + 顶栏 + <router-view>。
 * 登出流程：调后端 /auth/logout（让 refreshToken 作废）→ 清 localStorage → 跳 /login。
 */
import { computed, reactive, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { logout } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
const collapsed = ref(false)

const menus = computed(() => [
  { path: '/llm/chat',   label: '智能对话', icon: 'ChatDotRound' },
  { path: '/jobs',       label: '岗位管理', icon: 'Tickets' },
  { path: '/resumes',    label: '简历管理', icon: 'Document' },
  { path: '/matching',   label: '简历匹配', icon: 'Connection' },
  { path: '/interviews', label: '面试邀约', icon: 'Calendar' },
  { path: '/llm/models', label: '模型管理', icon: 'Cpu' },
  { path: '/emails',     label: '邮箱绑定', icon: 'Message' },
  { path: '/mail-sync',  label: '邮件同步', icon: 'Download' },
  { path: '/mail-classify', label: '邮件分类', icon: 'Checked' },
  { path: '/tools',      label: '工具分类', icon: 'Grid' },
  // 仅 ROOT 可见的菜单项
  ...(auth.isRoot ? [{ path: '/categories', label: '分类管理', icon: 'Menu' }] : []),
])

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
</script>

<template>
  <el-container class="layout">
    <el-aside :width="collapsed ? '64px' : '220px'" class="aside">
      <div class="logo">{{ collapsed ? 'R' : 'Recruit Agent' }}</div>
      <el-menu :default-active="route.path" :collapse="collapsed" background-color="#001529"
               text-color="#fff" active-text-color="#409EFF" router>
        <el-menu-item v-for="m in menus" :key="m.path" :index="m.path">
          <el-icon><component :is="m.icon" /></el-icon>
          <template #title>{{ m.label }}</template>
        </el-menu-item>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="header">
        <el-icon class="collapse-btn" @click="collapsed = !collapsed">
          <Fold v-if="!collapsed" />
          <Expand v-else />
        </el-icon>
        <div class="header-right">
          <el-tag v-if="auth.isRoot" type="danger" size="small">ROOT</el-tag>
          <el-tag v-else type="info" size="small">USER</el-tag>
          <span class="user-name">{{ auth.user?.username }}</span>
          <el-button link type="primary" @click="handleLogout">退出</el-button>
        </div>
      </el-header>
      <el-main class="main">
        <router-view v-slot="{ Component }">
          <transition name="fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.layout { height: 100vh; }
.aside { background: #001529; transition: width 0.2s; overflow: hidden; }
.logo {
  height: 60px;
  line-height: 60px;
  text-align: center;
  color: #fff;
  font-size: 18px;
  font-weight: bold;
  border-bottom: 1px solid rgba(255,255,255,0.1);
}
.aside :deep(.el-menu) { border-right: none; }
.header {
  display: flex; align-items: center; justify-content: space-between;
  background: #fff; border-bottom: 1px solid #e6e6e6;
}
.collapse-btn { font-size: 20px; cursor: pointer; }
.header-right { display: flex; align-items: center; gap: 12px; }
.user-name { color: #606266; }
.main { background: #f5f7fa; padding: 20px; }
.fade-enter-active, .fade-leave-active { transition: opacity 0.15s; }
.fade-enter-from, .fade-leave-to { opacity: 0; }
</style>
