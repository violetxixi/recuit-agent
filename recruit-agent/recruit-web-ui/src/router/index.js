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
    redirect: '/mail/accounts',
    children: [
      { path: 'mail/accounts', component: () => import('../views/MailAccounts.vue'), meta: { title: '邮箱账户' } },
      { path: 'mails', component: () => import('../views/Emails.vue'), meta: { title: '邮件监理' } },
      { path: 'matches', component: () => import('../views/Matches.vue'), meta: { title: '岗位与匹配' } },
      { path: 'invitations', component: () => import('../views/Invitations.vue'), meta: { title: '面试邀约' } },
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
