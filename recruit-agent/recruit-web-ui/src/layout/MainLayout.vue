<template>
  <el-container class="layout">
    <el-aside width="220px" class="aside">
      <div class="logo">招聘邮箱监理</div>
      <el-menu :default-active="$route.path" router class="menu">
        <el-menu-item index="/dashboard">招聘工作台</el-menu-item>
        <el-menu-item index="/mail/accounts">邮箱账户</el-menu-item>
        <el-menu-item index="/mails">邮件监理</el-menu-item>
        <el-menu-item index="/resumes">简历管理</el-menu-item>
        <el-menu-item index="/jobs">JD 与门槛</el-menu-item>
        <el-menu-item index="/matches">岗位与匹配</el-menu-item>
        <el-menu-item index="/invitations">面试邀约</el-menu-item>
        <el-menu-item index="/templates">邀约模板</el-menu-item>
        <el-menu-item index="/blacklist">黑名单</el-menu-item>
        <el-menu-item index="/tasks">任务中心</el-menu-item>
        <el-menu-item index="/audit">审计日志</el-menu-item>
        <el-menu-item index="/configs">系统配置</el-menu-item>
        <el-menu-item index="/approvals">审批中心</el-menu-item>
        <el-menu-item index="/agent/chat">Agent 对话</el-menu-item>
        <el-menu-item index="/agent/tools">Agent 治理</el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <span class="title">{{ $route.meta.title }}</span>
        <div class="user">
          <span class="muted">{{ auth.user?.nickname || auth.user?.username }}</span>
          <el-button link type="primary" @click="logout">退出</el-button>
        </div>
      </el-header>
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
    <ChatDrawer />
  </el-container>
</template>

<script setup>
import { useRouter } from 'vue-router'
import { useAuthStore } from '../store/auth'
import ChatDrawer from '../components/ChatDrawer.vue'

const router = useRouter()
const auth = useAuthStore()

function logout() {
  auth.logout()
  router.push('/login')
}
</script>

<style scoped>
.layout {
  height: 100%;
}
.aside {
  background: #001529;
  color: #fff;
  overflow-y: auto;
}
.logo {
  height: 60px;
  line-height: 60px;
  text-align: center;
  font-size: 16px;
  font-weight: 600;
  color: #fff;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}
.menu {
  border-right: none;
  background: transparent;
}
.menu :deep(.el-menu-item) {
  color: #c0c4cc;
}
.menu :deep(.el-menu-item.is-active) {
  color: #fff;
  background: #1890ff;
}
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: #fff;
  border-bottom: 1px solid #ebeef5;
}
.title {
  font-size: 16px;
  font-weight: 600;
}
.user {
  display: flex;
  align-items: center;
  gap: 8px;
}
.main {
  padding: 16px;
}
</style>
