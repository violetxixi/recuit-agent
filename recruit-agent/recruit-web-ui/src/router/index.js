import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '../store/auth'

const routes = [
  {
    path: '/login',
    component: () => import('../views/Login.vue'),
    meta: { public: true }
  },
  {
    path: '/',
    component: () => import('../layout/MainLayout.vue'),
    redirect: '/mail/accounts',
    children: [
      { path: 'mail/accounts', component: () => import('../views/MailAccounts.vue'), meta: { title: '邮箱账户' } },
      { path: 'mails', component: () => import('../views/Emails.vue'), meta: { title: '邮件监理' } },
      { path: 'matches', component: () => import('../views/Matches.vue'), meta: { title: '岗位与匹配' } },
      { path: 'invitations', component: () => import('../views/Invitations.vue'), meta: { title: '面试邀约' } }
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
