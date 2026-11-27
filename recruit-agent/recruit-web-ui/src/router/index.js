import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '../store/auth'

const routes = [
  {
    path: '/login',
    component: () => import('../views/Login.vue'),
    meta: { public: true }
  },
  {
    path: '/confirm/:token',
    component: () => import('../views/ConfirmInvitation.vue'),
    meta: { public: true, title: '面试邀约确认' }
  },
  {
    path: '/',
    component: () => import('../layout/MainLayout.vue'),
    redirect: '/dashboard',
    children: [
      { path: 'dashboard', component: () => import('../views/Dashboard.vue'), meta: { title: '招聘工作台' } },
      { path: 'mail/accounts', component: () => import('../views/MailAccounts.vue'), meta: { title: '邮箱账户' } },
      { path: 'mails', component: () => import('../views/Emails.vue'), meta: { title: '邮件监理' } },
      { path: 'resumes', component: () => import('../views/Resumes.vue'), meta: { title: '简历管理' } },
      { path: 'jobs', component: () => import('../views/Jobs.vue'), meta: { title: 'JD 与门槛' } },
      { path: 'matches', component: () => import('../views/Matches.vue'), meta: { title: '岗位与匹配' } },
      { path: 'invitations', component: () => import('../views/Invitations.vue'), meta: { title: '面试邀约' } },
      { path: 'templates', component: () => import('../views/Templates.vue'), meta: { title: '邀约模板' } },
      { path: 'blacklist', component: () => import('../views/Blacklist.vue'), meta: { title: '黑名单' } },
      { path: 'tasks', component: () => import('../views/Tasks.vue'), meta: { title: '任务中心' } },
      { path: 'audit', component: () => import('../views/Audit.vue'), meta: { title: '审计日志' } },
      { path: 'configs', component: () => import('../views/Configs.vue'), meta: { title: '系统配置' } },
      { path: 'approvals', component: () => import('../views/Approvals.vue'), meta: { title: '审批中心' } },
      { path: 'agent/chat', component: () => import('../views/AgentChat.vue'), meta: { title: 'Agent 对话' } },
      { path: 'agent/tools', component: () => import('../views/AgentTools.vue'), meta: { title: 'Agent 治理' } }
    ]
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach((to) => {
  if (to.meta.public) {
    return true
  }
  const auth = useAuthStore()
  if (!auth.isLogin) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router
