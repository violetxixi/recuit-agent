<script setup lang="ts">
/**
 * 登录页 —— 只调 api/auth.login + stores/auth.setTokens/setUser。
 * 登录成功后：存 token → 跳 redirect（如有）或 /。
 */
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { login } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'

const formRef = ref()
const form = reactive({ username: 'root', password: 'admin123' })
const loading = ref(false)
const router = useRouter()
const route  = useRoute()
const auth   = useAuthStore()

async function handleLogin() {
  await formRef.value?.validate()
  loading.value = true
  try {
    const res = await login({ ...form })
    const d = res.data!
    auth.setTokens(d.accessToken, d.refreshToken)
    auth.setUser(d.user)
    ElMessage.success('登录成功')
    const redirect = (route.query.redirect as string) || '/'
    router.replace(redirect)
  } catch {
    // request.ts 拦截器已经 ElMessage.error 过了，这里不重复弹
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-wrap">
    <div class="login-card">
      <h2 class="title">招聘邮箱智能筛选 - 管理后台</h2>
      <el-form ref="formRef" :model="form" label-width="80px" :rules="{
        username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
        password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
      }" @submit.prevent="handleLogin">
        <el-form-item label="用户名" prop="username">
          <el-input v-model="form.username" placeholder="root" autocomplete="username" />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input v-model="form.password" type="password" show-password placeholder="admin123"
                    autocomplete="current-password" @keyup.enter="handleLogin" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" class="login-btn" @click="handleLogin">登 录</el-button>
        </el-form-item>
      </el-form>
      <div class="tip">默认管理员：root / admin123（内置种子）</div>
      <div class="tip-reg">
        没有账号？<router-link to="/register">去注册</router-link>
      </div>
    </div>
  </div>
</template>

<style scoped>
.login-wrap {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #409EFF 0%, #66b1ff 100%);
}
.login-card {
  width: 420px;
  padding: 40px;
  background: #fff;
  border-radius: 12px;
  box-shadow: 0 8px 32px rgba(0,0,0,0.1);
}
.title { margin: 0 0 30px; font-size: 20px; text-align: center; color: #303133; }
.login-btn { width: 100%; }
.tip { margin-top: 12px; text-align: center; color: #909399; font-size: 12px; }
.tip-reg { margin-top: 8px; text-align: center; color: #909399; font-size: 13px; }
.tip-reg a { color: #409EFF; text-decoration: none; }
</style>
