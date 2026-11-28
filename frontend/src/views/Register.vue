<script setup lang="ts">
/**
 * 注册页 —— 严格对齐后端 RegisterRequest（只有 username/password）。
 * 注册成功：后端直接返回 LoginData（token 对 + user）→ 存 Pinia → 跳 redirect 或 /。
 * 注册失败（如"用户名已存在"）：request.ts 拦截器已 ElMessage.error 弹后端 message，这里不重复。
 */
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { register, login } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'

const formRef = ref()
const form = reactive({ username: '', password: '', confirm: '' })
const loading = ref(false)
const router = useRouter()
const route  = useRoute()
const auth   = useAuthStore()

const rules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 32, message: '用户名长度 3-32', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 64, message: '密码长度 6-64', trigger: 'blur' },
  ],
  confirm: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    {
      validator: (_: any, value: string, cb: any) => {
        if (value !== form.password) cb(new Error('两次密码不一致')); else cb()
      },
      trigger: 'blur',
    },
  ],
}

async function handleRegister() {
  await formRef.value?.validate()
  loading.value = true
  try {
    // 后端注册接口只返回用户基础信息（userId/username/role），不签发 token
    await register({ username: form.username, password: form.password })
    // 注册成功后立刻用同样的账号密码登录，拿到双 token + user 完成自动登录
    const loginRes = await login({ username: form.username, password: form.password })
    const d = loginRes.data!
    auth.setTokens(d.accessToken, d.refreshToken)
    auth.setUser(d.user)
    ElMessage.success('注册成功，已自动登录')
    const redirect = (route.query.redirect as string) || '/'
    router.replace(redirect)
  } catch { /* request.ts 已弹错 */ }
  finally { loading.value = false }
}
</script>

<template>
  <div class="auth-wrap">
    <div class="auth-card">
      <h2 class="title">注册新账号</h2>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px"
               @submit.prevent="handleRegister">
        <el-form-item label="用户名" prop="username">
          <el-input v-model="form.username" placeholder="3-32 个字符" autocomplete="username" />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input v-model="form.password" type="password" show-password placeholder="至少 6 位"
                    autocomplete="new-password" />
        </el-form-item>
        <el-form-item label="确认" prop="confirm">
          <el-input v-model="form.confirm" type="password" show-password placeholder="再次输入密码"
                    autocomplete="new-password" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" class="submit-btn" @click="handleRegister">注 册</el-button>
        </el-form-item>
      </el-form>
      <div class="footer-tip">
        已有账号？<router-link to="/login">去登录</router-link>
      </div>
    </div>
  </div>
</template>

<style scoped>
.auth-wrap {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #409EFF 0%, #66b1ff 100%);
}
.auth-card {
  width: 420px;
  padding: 40px;
  background: #fff;
  border-radius: 12px;
  box-shadow: 0 8px 32px rgba(0,0,0,0.1);
}
.title { margin: 0 0 30px; font-size: 20px; text-align: center; color: #303133; }
.submit-btn { width: 100%; }
.footer-tip { text-align: center; color: #909399; font-size: 13px; }
.footer-tip a { color: #409EFF; text-decoration: none; }
</style>
