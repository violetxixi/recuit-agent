<script setup lang="ts">
/**
 * 邮箱绑定页（多邮箱）—— 只调 api/email.ts 方法。
 * <p>
 * 能力：
 * 1. 列表：展示当前账号全部邮箱（最多 5 个），默认邮箱有标记；
 * 2. 添加：输入邮箱 → 发验证码 → 绑定（首个邮箱自动成为默认）；
 * 3. 设为默认 / 解绑：都必须输入发往该邮箱的验证码（用途隔离，互不通用）；
 * 4. IMAP 配置：只作用于默认邮箱（Agent 邮件工具读取的就是默认邮箱）。
 * <p>
 * 开发模式：后端未配置 SMTP 时不会真发邮件，接口返回 devCode，这里弹窗直接展示。
 */
import { computed, nextTick, onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import {
  bindEmail, listMailboxes, saveImapConfig, sendCode, setDefaultMailbox, testImap, unbindEmail,
} from '@/api/email'
import type { ImapConfigReq, MailPurpose, MailboxInfo } from '@/api/email'

/** 与后端 EmailBindService.MAX_MAILBOX_PER_USER 保持一致 */
const MAX_MAILBOX = 5

const loading = ref(false)
const mailboxes = ref<MailboxInfo[]>([])
/** 默认邮箱：Agent 工具与 IMAP 配置的作用对象；无默认时回退第一条 */
const defaultMailbox = computed(
  () => mailboxes.value.find((m) => m.isDefault === 1) || mailboxes.value[0] || null,
)

// ==================== 添加邮箱对话框 ====================
const bindDialog = reactive({ visible: false, loading: false })
const bindFormRef = ref<FormInstance>()
const bindForm = reactive({ email: '', code: '' })
const sending = ref(false)
const countdown = ref(0)
let bindTimer: ReturnType<typeof setInterval> | undefined

const bindRules: FormRules = {
  email: [
    { required: true, message: '请输入邮箱地址', trigger: 'blur' },
    { type: 'email', message: '邮箱格式不正确', trigger: ['blur', 'change'] },
  ],
  code: [
    { required: true, message: '请输入验证码', trigger: 'blur' },
    { pattern: /^\d{6}$/, message: '验证码为 6 位数字', trigger: 'blur' },
  ],
}

// ==================== 设为默认 / 解绑 验证码对话框 ====================
const verifyDialog = reactive({
  visible: false,
  loading: false,
  purpose: 'UNBIND' as MailPurpose,
  email: '',
  title: '',
})
const verifyFormRef = ref<FormInstance>()
const verifyForm = reactive({ code: '' })
const verifySending = ref(false)
const verifyCountdown = ref(0)
let verifyTimer: ReturnType<typeof setInterval> | undefined

const verifyRules: FormRules = {
  code: [
    { required: true, message: '请输入验证码', trigger: 'blur' },
    { pattern: /^\d{6}$/, message: '验证码为 6 位数字', trigger: 'blur' },
  ],
}

// ==================== IMAP 配置 ====================
const imapFormRef = ref<FormInstance>()
const imapForm = reactive({
  imapHost: '',
  imapPort: 993,
  imapSsl: true,
  imapUsername: '',
  imapPassword: '',
})
const imapSaving = ref(false)
const imapTesting = ref(false)

const imapRules: FormRules = {
  imapHost: [{ required: true, message: '请输入 IMAP 服务器地址', trigger: 'blur' }],
  imapPort: [{ required: true, message: '请输入 IMAP 端口', trigger: 'blur' }],
}

// ==================== 数据加载 ====================
async function load() {
  loading.value = true
  try {
    const res = await listMailboxes()
    mailboxes.value = res.data || []
    fillImapForm()
  } finally {
    loading.value = false
  }
}

/** 用默认邮箱的已保存配置回填 IMAP 表单（密码始终留空，表示不修改） */
function fillImapForm() {
  const box = defaultMailbox.value
  if (!box) {
    Object.assign(imapForm, {
      imapHost: '', imapPort: 993, imapSsl: true, imapUsername: '', imapPassword: '',
    })
    return
  }
  Object.assign(imapForm, {
    imapHost: box.imapHost || '',
    imapPort: box.imapPort || 993,
    imapSsl: box.imapSsl == null ? true : box.imapSsl === 1,
    imapUsername: box.imapUsername || '',
    imapPassword: '',
  })
}

function startCountdown(target: typeof countdown) {
  target.value = 60
  const timer = setInterval(() => {
    target.value -= 1
    if (target.value <= 0) clearInterval(timer)
  }, 1000)
  return timer
}

/** 开发模式直接展示验证码，否则提示已发送 */
async function handleSendResult(purpose: MailPurpose, email: string) {
  const res = await sendCode(email, purpose)
  const data = res.data
  if (data.devCode) {
    ElMessage.warning(`未配置邮件服务器（开发模式），本次验证码：${data.devCode}`)
  } else {
    ElMessage.success(data.message || '验证码已发送，请查收邮箱')
  }
}

// ==================== 添加邮箱 ====================
function openBindDialog() {
  bindForm.email = ''
  bindForm.code = ''
  bindDialog.visible = true
  nextTick(() => bindFormRef.value?.clearValidate())
}

async function handleSendBindCode() {
  if (countdown.value > 0 || sending.value) return
  try {
    await bindFormRef.value?.validateField('email')
  } catch {
    return
  }
  sending.value = true
  try {
    await handleSendResult('BIND', bindForm.email.trim())
    if (bindTimer) clearInterval(bindTimer)
    bindTimer = startCountdown(countdown)
  } catch {
    /* request.ts 已统一提示 */
  } finally {
    sending.value = false
  }
}

async function handleBind() {
  try {
    await bindFormRef.value?.validate()
  } catch {
    return
  }
  bindDialog.loading = true
  try {
    await bindEmail(bindForm.email.trim(), bindForm.code.trim())
    bindDialog.visible = false
    ElMessage.success('邮箱绑定成功')
    await load()
  } catch {
    /* request.ts 已提示 */
  } finally {
    bindDialog.loading = false
  }
}

// ==================== 设为默认 / 解绑 ====================
function openVerifyDialog(email: string, purpose: MailPurpose) {
  verifyDialog.email = email
  verifyDialog.purpose = purpose
  verifyDialog.title = purpose === 'DEFAULT' ? '设为默认邮箱' : '解绑邮箱'
  verifyForm.code = ''
  verifyDialog.visible = true
  nextTick(() => verifyFormRef.value?.clearValidate())
}

async function handleSendVerifyCode() {
  if (verifyCountdown.value > 0 || verifySending.value) return
  verifySending.value = true
  try {
    await handleSendResult(verifyDialog.purpose, verifyDialog.email)
    if (verifyTimer) clearInterval(verifyTimer)
    verifyTimer = startCountdown(verifyCountdown)
  } catch {
    /* request.ts 已统一提示 */
  } finally {
    verifySending.value = false
  }
}

async function handleVerifyConfirm() {
  try {
    await verifyFormRef.value?.validate()
  } catch {
    return
  }
  verifyDialog.loading = true
  try {
    if (verifyDialog.purpose === 'DEFAULT') {
      await setDefaultMailbox(verifyDialog.email, verifyForm.code.trim())
      ElMessage.success('已设为默认邮箱')
    } else {
      await unbindEmail(verifyDialog.email, verifyForm.code.trim())
      ElMessage.success('已解绑邮箱')
    }
    verifyDialog.visible = false
    await load()
  } catch {
    /* request.ts 已提示 */
  } finally {
    verifyDialog.loading = false
  }
}

// ==================== IMAP 配置 ====================
function buildImapPayload(): ImapConfigReq {
  return {
    imapHost: imapForm.imapHost.trim(),
    imapPort: imapForm.imapPort,
    imapSsl: imapForm.imapSsl,
    imapUsername: imapForm.imapUsername.trim() || undefined,
    imapPassword: imapForm.imapPassword || undefined,
  }
}

async function handleSaveImap() {
  try {
    await imapFormRef.value?.validate()
  } catch {
    return
  }
  imapSaving.value = true
  try {
    await saveImapConfig(buildImapPayload())
    imapForm.imapPassword = ''
    ElMessage.success('IMAP 配置已保存')
    await load()
  } catch {
    /* request.ts 已提示 */
  } finally {
    imapSaving.value = false
  }
}

async function handleTestImap() {
  try {
    await imapFormRef.value?.validate()
  } catch {
    return
  }
  imapTesting.value = true
  try {
    const res = await testImap(buildImapPayload())
    if (res.data.success) {
      ElMessage.success(res.data.message || 'IMAP 连接成功')
    } else {
      ElMessage.error(res.data.message || 'IMAP 连接失败')
    }
  } catch {
    /* request.ts 已提示 */
  } finally {
    imapTesting.value = false
  }
}

onMounted(load)
onUnmounted(() => {
  if (bindTimer) clearInterval(bindTimer)
  if (verifyTimer) clearInterval(verifyTimer)
})
</script>

<template>
  <div class="page-header">
    <h3>邮箱绑定</h3>
  </div>

  <!-- 已绑定邮箱列表 -->
  <el-card v-loading="loading" shadow="never" class="card">
    <template #header>
      <div class="card-title">
        <span>已绑定邮箱（{{ mailboxes.length }}/{{ MAX_MAILBOX }}）</span>
        <el-button type="primary" size="small"
                   :disabled="mailboxes.length >= MAX_MAILBOX"
                   @click="openBindDialog">添加邮箱</el-button>
      </div>
    </template>

    <el-alert type="info" :closable="false" show-icon class="tip">
      一个账号最多绑定 {{ MAX_MAILBOX }} 个邮箱，任意一个已验证邮箱都可以作为登录账号。
      默认邮箱供 Agent 邮件工具与 IMAP 配置使用；解绑默认邮箱后会自动把最早的剩余邮箱设为默认。
    </el-alert>

    <el-table v-if="mailboxes.length" :data="mailboxes" border>
      <el-table-column prop="email" label="邮箱" min-width="220" />
      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          <el-tag :type="row.verified === 1 ? 'success' : 'warning'" size="small">
            {{ row.verified === 1 ? '已验证' : '未验证' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="默认" width="100">
        <template #default="{ row }">
          <el-tag v-if="row.isDefault === 1" type="primary" size="small">默认</el-tag>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220">
        <template #default="{ row }">
          <el-button link type="primary" size="small"
                     :disabled="row.isDefault === 1"
                     @click="openVerifyDialog(row.email, 'DEFAULT')">设为默认</el-button>
          <el-button link type="danger" size="small"
                     @click="openVerifyDialog(row.email, 'UNBIND')">解绑</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-empty v-else description="尚未绑定邮箱，绑定后 Agent 才能读取该邮箱的邮件">
      <el-button type="primary" @click="openBindDialog">立即绑定</el-button>
    </el-empty>
  </el-card>

  <!-- IMAP 配置（作用于默认邮箱） -->
  <el-card v-if="defaultMailbox" shadow="never" class="card">
    <template #header>
      <div class="card-title">
        <span>IMAP 连接配置</span>
        <span class="sub">当前作用于默认邮箱：{{ defaultMailbox.email }}</span>
      </div>
    </template>

    <el-alert type="info" :closable="false" show-icon class="tip">
      密码请填写邮箱的「IMAP 授权码」（QQ/163 等需先到邮箱设置中开启 IMAP 服务并生成授权码），
      后端使用 AES 加密存储，不会明文保存。
    </el-alert>

    <el-form ref="imapFormRef" :model="imapForm" :rules="imapRules" label-width="120px" class="imap-form">
      <el-form-item label="服务器地址" prop="imapHost">
        <el-input v-model="imapForm.imapHost" placeholder="如 imap.qq.com / imap.163.com / outlook.office365.com" />
      </el-form-item>
      <el-form-item label="端口" prop="imapPort">
        <el-input-number v-model="imapForm.imapPort" :min="1" :max="65535" controls-position="right" />
      </el-form-item>
      <el-form-item label="SSL">
        <el-switch v-model="imapForm.imapSsl" active-text="使用 SSL（imaps）" />
      </el-form-item>
      <el-form-item label="登录账号">
        <el-input v-model="imapForm.imapUsername" placeholder="留空则使用默认邮箱" />
      </el-form-item>
      <el-form-item label="密码/授权码">
        <el-input v-model="imapForm.imapPassword" type="password" show-password
                  :placeholder="defaultMailbox.imapPassword ? '已配置，留空则不修改' : '请输入邮箱授权码'" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :loading="imapSaving" @click="handleSaveImap">保存配置</el-button>
        <el-button :loading="imapTesting" @click="handleTestImap">测试连接</el-button>
      </el-form-item>
    </el-form>
  </el-card>

  <!-- 添加邮箱对话框 -->
  <el-dialog v-model="bindDialog.visible" title="添加邮箱" width="480px">
    <el-form ref="bindFormRef" :model="bindForm" :rules="bindRules" label-width="90px">
      <el-form-item label="邮箱" prop="email">
        <el-input v-model="bindForm.email" placeholder="请输入要绑定的邮箱地址" />
      </el-form-item>
      <el-form-item label="验证码" prop="code">
        <div class="code-row">
          <el-input v-model="bindForm.code" maxlength="6" placeholder="6 位数字验证码" />
          <el-button :disabled="countdown > 0" :loading="sending" @click="handleSendBindCode">
            {{ countdown > 0 ? `${countdown}s 后重发` : '发送验证码' }}
          </el-button>
        </div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="bindDialog.visible = false">取消</el-button>
      <el-button type="primary" :loading="bindDialog.loading" @click="handleBind">确认绑定</el-button>
    </template>
  </el-dialog>

  <!-- 设为默认 / 解绑 验证码对话框 -->
  <el-dialog v-model="verifyDialog.visible" :title="verifyDialog.title" width="460px">
    <el-alert :type="verifyDialog.purpose === 'UNBIND' ? 'warning' : 'info'" :closable="false" show-icon class="tip"
              :title="verifyDialog.purpose === 'UNBIND'
                ? `解绑后该邮箱的 IMAP 配置一并清除。若它是默认邮箱，将自动把最早的剩余邮箱设为默认。`
                : `Agent 邮件工具与 IMAP 配置将改用该邮箱。`" />
    <el-form ref="verifyFormRef" :model="verifyForm" :rules="verifyRules" label-width="90px">
      <el-form-item label="邮箱">
        <el-input :model-value="verifyDialog.email" disabled />
      </el-form-item>
      <el-form-item label="验证码" prop="code">
        <div class="code-row">
          <el-input v-model="verifyForm.code" maxlength="6" placeholder="6 位数字验证码" />
          <el-button :disabled="verifyCountdown > 0" :loading="verifySending" @click="handleSendVerifyCode">
            {{ verifyCountdown > 0 ? `${verifyCountdown}s 后重发` : '发送验证码' }}
          </el-button>
        </div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="verifyDialog.visible = false">取消</el-button>
      <el-button :type="verifyDialog.purpose === 'UNBIND' ? 'danger' : 'primary'"
                 :loading="verifyDialog.loading" @click="handleVerifyConfirm">
        确认{{ verifyDialog.purpose === 'UNBIND' ? '解绑' : '设为默认' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.page-header { margin-bottom: 16px; }
.page-header h3 { margin: 0; color: #303133; }
.card { margin-bottom: 16px; }
.card-title { display: flex; align-items: center; gap: 10px; font-weight: 600; color: #303133; }
.card-title .sub { font-size: 12px; font-weight: normal; color: #909399; }
.tip { margin-bottom: 16px; }
.imap-form { max-width: 640px; }
.code-row { display: flex; gap: 10px; width: 100%; }
.code-row .el-input { flex: 1; }
.muted { color: #c0c4cc; }
</style>
