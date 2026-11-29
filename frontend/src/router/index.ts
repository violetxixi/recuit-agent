/**
 * Vue Router 配置 —— 核心：前置路由守卫检查登录态。
 * 未登录访问业务路由 → 跳 /login?redirect=原路径（登录成功后跳回）。
 * <p>
 * hideLayout meta：登录/注册页不带 Layout 壳（无侧边栏/顶栏），独立全屏。
 */
import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login',    name: 'Login',    component: () => import('@/views/Login.vue'),
      meta: { hideLayout: true } },
    { path: '/register', name: 'Register', component: () => import('@/views/Register.vue'),
      meta: { hideLayout: true } },
    // 候选人 AI 面试房间：凭邮件/链接中的 token 免登录访问，不套 Layout、不走登录守卫
    { path: '/interview/room', name: 'InterviewRoom', component: () => import('@/views/InterviewRoom.vue'),
      meta: { hideLayout: true, public: true } },

    {
      path: '/',
      component: () => import('@/views/Layout.vue'),
      // P0：Agent 是主入口，登录后直接进入智能对话；管理页退到二级导航
      redirect: '/llm/chat',
      children: [
        { path: 'llm/models', name: 'LlmModels', component: () => import('@/views/LlmModels.vue') },
        { path: 'jobs',       name: 'Jobs',      component: () => import('@/views/Jobs.vue') },
        { path: 'resumes',    name: 'Resumes',   component: () => import('@/views/Resumes.vue') },
        { path: 'matching',   name: 'Matching',  component: () => import('@/views/Matching.vue') },
        { path: 'interviews', name: 'Interviews', component: () => import('@/views/Interviews.vue') },
        { path: 'emails',     name: 'EmailBinding', component: () => import('@/views/EmailBinding.vue') },
        { path: 'mail-sync',  name: 'MailSync',  component: () => import('@/views/MailSync.vue') },
        { path: 'mail-classify', name: 'MailClassify', component: () => import('@/views/MailClassify.vue') },
        { path: 'tools',      name: 'AgentTools', component: () => import('@/views/AgentTools.vue') },
        { path: 'categories', name: 'Categories', component: () => import('@/views/Categories.vue') },
        { path: 'llm/chat',   name: 'Chat',      component: () => import('@/views/Chat.vue') },
        { path: 'memories',   name: 'Memories',  component: () => import('@/views/Memories.vue') },
        { path: 'personal-tools', name: 'PersonalTools', component: () => import('@/views/PersonalTools.vue') },
        { path: 'eval',       name: 'EvalDashboard', component: () => import('@/views/EvalDashboard.vue') },
      ],
    },
    { path: '/:pathMatch(.*)*', redirect: '/' }, // 兜底
  ],
})

// 路由守卫：未登录跳 login（但 /register 与候选人面试房间允许匿名访问）
router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (to.meta.public) return true
  if (to.path === '/login' || to.path === '/register') return true
  if (!auth.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  // 有 token 但本地没有可信用户信息（旧版本登录的残留会话）：
  // 用 /auth/me 补齐身份，否则 ROOT 会被前端当成 USER（权限按钮全部禁用）
  await auth.hydrate()
  if (!auth.user) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router
