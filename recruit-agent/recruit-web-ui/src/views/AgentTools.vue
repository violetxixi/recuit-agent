<template>
  <div class="page">
    <el-tabs v-model="tab">
      <el-tab-pane label="内置工具" name="builtin">
        <div class="toolbar">
          <el-button @click="loadTools">刷新</el-button>
          <span class="muted">工具发布后才可被 Agent 调用；L2/L3 需审批。</span>
        </div>
        <el-table v-loading="loadingTools" :data="tools" stripe>
          <el-table-column prop="toolCode" label="工具编码" min-width="200" />
          <el-table-column prop="toolName" label="名称" width="160" />
          <el-table-column prop="module" label="模块" width="100" />
          <el-table-column prop="riskLevel" label="风险" width="80" />
          <el-table-column prop="approvalPolicy" label="审批" width="90" />
          <el-table-column prop="version" label="版本" width="70" />
          <el-table-column prop="status" label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="row.status === 'PUBLISHED' ? 'success' : 'info'">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="140" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.status !== 'PUBLISHED'" link type="primary" @click="publish(row)">发布</el-button>
              <el-button v-else link type="danger" @click="offline(row)">下线</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="MCP 服务" name="mcp">
        <div class="toolbar">
          <el-button type="primary" @click="openServer()">新增 MCP Server</el-button>
          <el-button @click="loadServers">刷新</el-button>
          <span class="muted">P1 支持 Streamable HTTP / SSE；授权后工具以 mcp.SERVER.TOOL 进入治理管线。</span>
        </div>
        <el-table v-loading="loadingServers" :data="servers" stripe @row-click="loadServerAssets">
          <el-table-column prop="serverCode" label="编码" width="140" />
          <el-table-column prop="serverName" label="名称" min-width="150" />
          <el-table-column prop="endpoint" label="Endpoint" min-width="240" show-overflow-tooltip />
          <el-table-column prop="healthStatus" label="健康" width="90">
            <template #default="{ row }">
              <el-tag :type="row.healthStatus === 'UP' ? 'success' : row.healthStatus === 'DOWN' ? 'danger' : 'info'">
                {{ row.healthStatus }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="toolCount" label="资产数" width="80" />
          <el-table-column label="操作" width="260" fixed="right">
            <template #default="{ row }">
              <el-button link @click.stop="health(row)">健康检查</el-button>
              <el-button link type="primary" @click.stop="discover(row)">发现资产</el-button>
              <el-button link @click.stop="openServer(row)">编辑</el-button>
              <el-button link type="danger" @click.stop="removeServer(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="sub-title" v-if="activeServer">
          <span>
            「{{ activeServer.serverName }}」资产列表
            <el-tag v-if="activeServer.protocolVersion" size="small" effect="plain">
              {{ activeServer.protocolVersion }}
            </el-tag>
          </span>
          <el-radio-group v-model="assetType" size="small" @change="loadServerAssets(activeServer)">
            <el-radio-button label="TOOL">工具</el-radio-button>
            <el-radio-button label="RESOURCE">资源</el-radio-button>
            <el-radio-button label="PROMPT">提示词</el-radio-button>
          </el-radio-group>
        </div>
        <el-table v-if="activeServer" v-loading="loadingMcpAssets" :data="mcpAssets" stripe>
          <el-table-column prop="name" label="名称" min-width="140" />
          <el-table-column prop="namespacedCode" label="编码" min-width="230" show-overflow-tooltip />
          <el-table-column prop="resourceUri" label="URI" min-width="160" show-overflow-tooltip />
          <el-table-column prop="description" label="描述" min-width="200" show-overflow-tooltip />
          <el-table-column prop="riskLevel" label="风险" width="80" />
          <el-table-column prop="status" label="状态" width="110" />
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.authorized !== '1'" link type="primary" @click="authorize(row)">授权</el-button>
              <el-button v-else link type="danger" @click="offlineTool(row)">停用</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="serverDialog" :title="form.id ? '编辑 MCP Server' : '新增 MCP Server'" width="560px">
      <el-form :model="form" label-width="110px">
        <el-form-item label="编码" required>
          <el-input v-model="form.serverCode" :disabled="!!form.id" placeholder="如 hr-tools" />
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="form.serverName" />
        </el-form-item>
        <el-form-item label="传输">
          <el-select v-model="form.transport">
            <el-option label="Streamable HTTP" value="HTTP" />
            <el-option label="SSE" value="SSE" />
          </el-select>
        </el-form-item>
        <el-form-item label="Endpoint" required>
          <el-input v-model="form.endpoint" placeholder="https://mcp.example.com/mcp" />
        </el-form-item>
        <el-form-item label="鉴权">
          <el-select v-model="form.authType">
            <el-option label="无" value="NONE" />
            <el-option label="Bearer" value="BEARER" />
          </el-select>
        </el-form-item>
        <el-form-item label="凭据">
          <el-input v-model="form.credential" show-password placeholder="留空表示不修改" />
        </el-form-item>
        <el-form-item label="超时(ms)">
          <el-input-number v-model="form.timeoutMs" :min="1000" :step="1000" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="form.status">
            <el-option label="启用" value="ENABLED" />
            <el-option label="停用" value="DISABLED" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="serverDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveServer">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="authDialog" title="授权 MCP 工具" width="440px">
      <el-form label-width="100px">
        <el-form-item label="工具">
          <span>{{ authForm.namespacedCode }}</span>
        </el-form-item>
        <el-form-item label="风险等级">
          <el-select v-model="authForm.riskLevel">
            <el-option label="L0 只读" value="L0" />
            <el-option label="L1 低风险写" value="L1" />
            <el-option label="L2 高风险写" value="L2" />
            <el-option label="L3 不可逆" value="L3" />
          </el-select>
        </el-form-item>
        <el-form-item label="所需权限">
          <el-input v-model="authForm.requiredPermission" />
        </el-form-item>
        <el-form-item label="审批策略">
          <el-select v-model="authForm.approvalPolicy">
            <el-option label="免审批" value="NONE" />
            <el-option label="单人审批" value="SINGLE" />
            <el-option label="双人复核" value="DUAL" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="authDialog = false">取消</el-button>
        <el-button type="primary" :loading="authorizing" @click="confirmAuthorize">确认授权</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { agentApi, mcpApi } from '../api'

const tab = ref('builtin')
const loadingTools = ref(false)
const loadingServers = ref(false)
const loadingMcpAssets = ref(false)
const saving = ref(false)
const authorizing = ref(false)
const tools = ref([])
const servers = ref([])
const mcpAssets = ref([])
const assetType = ref('TOOL')
const activeServer = ref(null)
const serverDialog = ref(false)
const authDialog = ref(false)

const form = reactive({
  id: null, serverCode: '', serverName: '', transport: 'HTTP', endpoint: '',
  authType: 'NONE', credential: '', timeoutMs: 30000, status: 'ENABLED'
})
const authForm = reactive({
  id: null, namespacedCode: '', riskLevel: 'L1',
  requiredPermission: 'recruit:agent:invoke', approvalPolicy: 'SINGLE'
})

async function loadTools() {
  loadingTools.value = true
  try {
    tools.value = await agentApi.tools()
  } finally {
    loadingTools.value = false
  }
}

async function loadServers() {
  loadingServers.value = true
  try {
    servers.value = await mcpApi.servers()
    if (activeServer.value) {
      const current = servers.value.find((item) => item.id === activeServer.value.id)
      activeServer.value = current || null
      if (current) {
        await loadServerAssets(current)
      }
    }
  } finally {
    loadingServers.value = false
  }
}

async function loadServerAssets(row) {
  activeServer.value = row
  loadingMcpAssets.value = true
  try {
    mcpAssets.value = await mcpApi.assets(row.id, assetType.value)
  } finally {
    loadingMcpAssets.value = false
  }
}

async function publish(row) {
  await agentApi.publish(row.id)
  ElMessage.success('已发布')
  await loadTools()
}

async function offline(row) {
  await ElMessageBox.confirm(`确认下线工具 ${row.toolName}？`, '提示', { type: 'warning' })
  await agentApi.offline(row.id)
  ElMessage.success('已下线')
  await loadTools()
}

function openServer(row) {
  Object.assign(form, {
    id: row?.id || null,
    serverCode: row?.serverCode || '',
    serverName: row?.serverName || '',
    transport: row?.transport || 'HTTP',
    endpoint: row?.endpoint || '',
    authType: row?.authType || 'NONE',
    credential: '',
    timeoutMs: row?.timeoutMs || 30000,
    status: row?.status || 'ENABLED'
  })
  serverDialog.value = true
}

async function saveServer() {
  if (!form.serverCode || !form.serverName || !form.endpoint) {
    ElMessage.warning('编码、名称、Endpoint 为必填')
    return
  }
  saving.value = true
  try {
    await mcpApi.saveServer({ ...form })
    ElMessage.success('已保存')
    serverDialog.value = false
    await loadServers()
  } finally {
    saving.value = false
  }
}

async function removeServer(row) {
  await ElMessageBox.confirm(`确认删除 MCP Server ${row.serverName}？`, '提示', { type: 'warning' })
  await mcpApi.removeServer(row.id)
  ElMessage.success('已删除')
  if (activeServer.value?.id === row.id) {
    activeServer.value = null
    mcpAssets.value = []
  }
  await loadServers()
}

async function health(row) {
  const result = await mcpApi.health(row.id)
  ElMessage[result.healthStatus === 'UP' ? 'success' : 'warning'](`健康状态：${result.healthStatus}`)
  await loadServers()
}

async function discover(row) {
  const result = await mcpApi.discover(row.id)
  ElMessage.success(`发现完成：工具 ${result.tools}，资源 ${result.resources}，提示词 ${result.prompts}`)
  await loadServers()
  await loadServerAssets(row)
}

async function authorize(row) {
  if (row.assetType !== 'TOOL') {
    await mcpApi.authorizeAsset(row.id, {})
    ElMessage.success('已授权')
    await loadServerAssets(activeServer.value)
    return
  }
  Object.assign(authForm, {
    id: row.id,
    namespacedCode: row.namespacedCode,
    riskLevel: row.riskLevel || 'L1',
    requiredPermission: 'recruit:agent:invoke',
    approvalPolicy: row.riskLevel === 'L0' ? 'NONE' : 'SINGLE'
  })
  authDialog.value = true
}

async function confirmAuthorize() {
  authorizing.value = true
  try {
    await mcpApi.authorizeAsset(authForm.id, {
      riskLevel: authForm.riskLevel,
      requiredPermission: authForm.requiredPermission,
      approvalPolicy: authForm.approvalPolicy
    })
    ElMessage.success('已授权并发布')
    authDialog.value = false
    if (activeServer.value) {
      await loadServerAssets(activeServer.value)
    }
    await loadTools()
  } finally {
    authorizing.value = false
  }
}

async function offlineTool(row) {
  await mcpApi.offlineAsset(row.id)
  ElMessage.success('已停用')
  if (activeServer.value) {
    await loadServerAssets(activeServer.value)
  }
  await loadTools()
}

onMounted(() => {
  loadTools()
  loadServers()
})
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.sub-title {
  margin: 18px 0 8px;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 8px;
}
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
