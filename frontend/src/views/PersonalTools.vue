<script setup lang="ts">
/**
 * 个人工具扩展页 —— 可视化管理 HTTP / MCP / 自定义函数三类个人工具。
 * <p>
 * 三个页签：
 * 1) 工具列表：新增、编辑、测试、启停、删除个人工具；
 * 2) MCP 服务器：维护连接、测试连通性、同步远端工具；
 * 3) 调用日志：按工具与结果筛选，排查调用失败原因。
 * 所有数据严格按当前登录用户隔离，凭据只展示 **** 占位符。
 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createMcpServer,
  createPersonalTool,
  deleteMcpServer,
  deletePersonalTool,
  discoverMcpTools,
  listMcpServers,
  listMcpTools,
  listPersonalToolLogs,
  listPersonalTools,
  setMcpServerEnabled,
  setMcpToolEnabled,
  setPersonalToolEnabled,
  testMcpServer,
  testPersonalTool,
  updateMcpServer,
  updatePersonalTool,
} from '@/api/personalTool'
import type {
  McpServerItem,
  McpServerPayload,
  McpToolItem,
  PersonalToolCallLogItem,
  PersonalToolItem,
  PersonalToolPayload,
  ToolType,
} from '@/api/personalTool'

interface KeyValueRow {
  key: string
  value: string
}

const activeTab = ref<'tools' | 'servers' | 'logs'>('tools')

// ==================== 工具列表 ====================

const tools = ref<PersonalToolItem[]>([])
const toolsLoading = ref(false)
const servers = ref<McpServerItem[]>([])
const mcpToolOptions = ref<McpToolItem[]>([])

function defaultConfig(type: ToolType): Record<string, any> {
  if (type === 'HTTP') {
    return {
      method: 'GET',
      url: '',
      headers: {},
      query: {},
      bodyTemplate: '',
      authType: 'NONE',
      authHeader: 'X-API-Key',
      tokenUrl: '',
      clientId: '',
      responsePath: '',
      responseMode: 'JSON',
    }
  }
  if (type === 'MCP') {
    return { serverId: null, remoteTool: '' }
  }
  return { template: '', resultMode: 'TEXT' }
}

function emptyToolPayload(): PersonalToolPayload {
  return {
    toolCode: '',
    toolName: '',
    toolType: 'HTTP',
    description: '',
    params: [],
    config: defaultConfig('HTTP'),
    secret: '',
    enabled: true,
    needConfirm: false,
    timeoutMs: 15000,
  }
}

const toolDrawer = reactive({
  visible: false,
  saving: false,
  editingId: 0,
  data: emptyToolPayload(),
  headerRows: [] as KeyValueRow[],
  queryRows: [] as KeyValueRow[],
})

const testDialog = reactive({
  visible: false,
  loading: false,
  tool: null as PersonalToolItem | null,
  argsText: '{}',
  result: '',
  success: true,
})

async function loadTools() {
  toolsLoading.value = true
  try {
    const res = await listPersonalTools()
    tools.value = res.data || []
  } catch {
    // request.ts 已统一提示
  } finally {
    toolsLoading.value = false
  }
}

async function loadServers() {
  try {
    const res = await listMcpServers()
    servers.value = res.data || []
  } catch {
    // request.ts 已统一提示
  }
}

async function loadMcpToolOptions(serverId: number) {
  if (!serverId) {
    mcpToolOptions.value = []
    return
  }
  try {
    const res = await listMcpTools(serverId)
    mcpToolOptions.value = res.data || []
  } catch {
    mcpToolOptions.value = []
  }
}

function toRows(source: any): KeyValueRow[] {
  if (!source || typeof source !== 'object') {
    return []
  }
  return Object.entries(source).map(([key, value]) => ({ key, value: String(value ?? '') }))
}

function toObject(rows: KeyValueRow[]): Record<string, string> {
  const result: Record<string, string> = {}
  for (const row of rows) {
    const key = (row.key || '').trim()
    if (key) {
      result[key] = row.value
    }
  }
  return result
}

function addHeaderRow() {
  toolDrawer.headerRows.push({ key: '', value: '' })
}

function addQueryRow() {
  toolDrawer.queryRows.push({ key: '', value: '' })
}

function removeRow(rows: KeyValueRow[], index: number) {
  rows.splice(index, 1)
}

function addParam() {
  toolDrawer.data.params.push({ name: '', type: 'string', required: false, description: '' })
}

function removeParam(index: number) {
  toolDrawer.data.params.splice(index, 1)
}

function onToolTypeChange(type: ToolType) {
  if (!toolDrawer.editingId) {
    toolDrawer.data.config = defaultConfig(type)
    toolDrawer.headerRows = []
    toolDrawer.queryRows = []
  }
}

async function onMcpServerChange(serverId: number | null) {
  toolDrawer.data.config.remoteTool = ''
  mcpToolOptions.value = []
  if (serverId) {
    await loadMcpToolOptions(Number(serverId))
  }
}

function openCreateTool() {
  toolDrawer.editingId = 0
  toolDrawer.data = emptyToolPayload()
  toolDrawer.headerRows = []
  toolDrawer.queryRows = []
  toolDrawer.visible = true
  if (servers.value.length === 0) {
    loadServers()
  }
}

function openEditTool(row: PersonalToolItem) {
  toolDrawer.editingId = row.id
  toolDrawer.data = {
    toolCode: row.toolCode,
    toolName: row.toolName,
    toolType: row.toolType,
    description: row.description || '',
    params: (row.params || []).map((item) => ({ ...item })),
    config: JSON.parse(JSON.stringify(row.config || defaultConfig(row.toolType))),
    secret: '',
    enabled: row.enabled,
    needConfirm: row.needConfirm,
    timeoutMs: row.timeoutMs || 15000,
  }
  toolDrawer.headerRows = toRows(toolDrawer.data.config?.headers)
  toolDrawer.queryRows = toRows(toolDrawer.data.config?.query)
  if (row.toolType === 'MCP' && row.config?.serverId) {
    loadMcpToolOptions(Number(row.config.serverId))
  }
  toolDrawer.visible = true
}

function validateToolForm(): string | null {
  const data = toolDrawer.data
  if (!/^[a-z][a-z0-9_]{1,49}$/.test(data.toolCode)) {
    return '工具编码需小写字母开头，只含小写字母、数字、下划线，长度 2~50'
  }
  if (!data.toolName.trim()) {
    return '请填写工具名称'
  }
  if (data.toolType === 'HTTP' && !data.config?.url?.trim()) {
    return '请填写 HTTP 接口地址'
  }
  if (data.toolType === 'MCP' && !data.config?.serverId) {
    return '请选择 MCP 服务器'
  }
  if (data.toolType === 'MCP' && !data.config?.remoteTool) {
    return '请选择远端工具（没有可选项时请先到「MCP 服务器」页签同步工具）'
  }
  if (data.toolType === 'FUNCTION' && !data.config?.template?.trim()) {
    return '请填写自定义函数执行模板'
  }
  return null
}

function buildPayload(): PersonalToolPayload {
  const data = toolDrawer.data
  const payload: PersonalToolPayload = {
    toolCode: data.toolCode.trim(),
    toolName: data.toolName.trim(),
    toolType: data.toolType,
    description: data.description?.trim() || '',
    params: (data.params || []).filter((item) => item.name && item.name.trim()),
    config: { ...(data.config || {}) },
    secret: data.secret || '',
    enabled: data.enabled,
    needConfirm: data.needConfirm,
    timeoutMs: data.timeoutMs,
  }
  if (data.toolType === 'HTTP') {
    payload.config.headers = toObject(toolDrawer.headerRows)
    payload.config.query = toObject(toolDrawer.queryRows)
  } else if (data.toolType === 'MCP') {
    payload.config = {
      serverId: Number(data.config.serverId),
      remoteTool: data.config.remoteTool,
    }
  } else {
    payload.config = {
      template: data.config.template,
      resultMode: data.config.resultMode || 'TEXT',
    }
  }
  return payload
}

async function saveTool() {
  const error = validateToolForm()
  if (error) {
    ElMessage.warning(error)
    return
  }
  toolDrawer.saving = true
  try {
    const payload = buildPayload()
    if (toolDrawer.editingId) {
      await updatePersonalTool(toolDrawer.editingId, payload)
      ElMessage.success('工具已更新')
    } else {
      await createPersonalTool(payload)
      ElMessage.success('工具已创建')
    }
    toolDrawer.visible = false
    loadTools()
  } catch {
    // request.ts 已统一提示
  } finally {
    toolDrawer.saving = false
  }
}

async function toggleTool(row: PersonalToolItem, value: boolean) {
  try {
    await setPersonalToolEnabled(row.id, value)
    row.enabled = value
    ElMessage.success(value ? '已启用' : '已停用')
  } catch {
    // 失败保持原状态
  }
}

async function removeTool(row: PersonalToolItem) {
  try {
    await ElMessageBox.confirm(
      `确认删除个人工具「${row.toolName}」？删除后 Agent 将无法再调用它。`,
      '删除工具',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deletePersonalTool(row.id)
    ElMessage.success('已删除')
    loadTools()
  } catch {
    // request.ts 已统一提示
  }
}

function openTest(row: PersonalToolItem) {
  testDialog.tool = row
  testDialog.result = ''
  testDialog.success = true
  const example: Record<string, unknown> = {}
  for (const param of row.params || []) {
    if (param.defaultValue !== undefined && param.defaultValue !== null) {
      example[param.name] = param.defaultValue
    } else if (param.type === 'integer' || param.type === 'number') {
      example[param.name] = 0
    } else if (param.type === 'boolean') {
      example[param.name] = false
    } else if (param.type === 'object') {
      example[param.name] = {}
    } else if (param.type === 'array') {
      example[param.name] = []
    } else {
      example[param.name] = ''
    }
  }
  testDialog.argsText = JSON.stringify(example, null, 2)
  testDialog.visible = true
}

async function runTest() {
  if (!testDialog.tool) {
    return
  }
  let args: Record<string, unknown>
  try {
    args = JSON.parse(testDialog.argsText || '{}')
  } catch {
    ElMessage.warning('参数不是合法 JSON')
    return
  }
  testDialog.loading = true
  try {
    const res = await testPersonalTool(testDialog.tool.id, args)
    const body: any = res.data
    testDialog.success = body?.success !== false
    testDialog.result = JSON.stringify(body, null, 2)
    if (testDialog.success) {
      ElMessage.success('调用成功')
    }
  } catch {
    testDialog.success = false
    testDialog.result = '调用失败，请查看后端日志或调整配置后重试'
  } finally {
    testDialog.loading = false
  }
}

// ==================== MCP 服务器 ====================

interface ServerForm {
  serverName: string
  endpointUrl: string
  authType: string
  authHeader: string
  secret: string
  enabled: boolean
}

const serverDrawer = reactive({
  visible: false,
  saving: false,
  editingId: 0,
  data: {
    serverName: '',
    endpointUrl: '',
    authType: 'NONE',
    authHeader: 'X-API-Key',
    secret: '',
    enabled: true,
  } as ServerForm,
})

const serverToolsDrawer = reactive({
  visible: false,
  loading: false,
  serverId: 0,
  serverName: '',
  items: [] as McpToolItem[],
})

function openCreateServer() {
  serverDrawer.editingId = 0
  serverDrawer.data = {
    serverName: '',
    endpointUrl: '',
    authType: 'NONE',
    authHeader: 'X-API-Key',
    secret: '',
    enabled: true,
  }
  serverDrawer.visible = true
}

function openEditServer(row: McpServerItem) {
  serverDrawer.editingId = row.id
  serverDrawer.data = {
    serverName: row.serverName,
    endpointUrl: row.endpointUrl,
    authType: row.authType as any,
    authHeader: row.authHeader || 'X-API-Key',
    secret: '',
    enabled: row.enabled,
  }
  serverDrawer.visible = true
}

async function saveServer() {
  const data = serverDrawer.data
  if (!data.serverName.trim()) {
    ElMessage.warning('请填写服务器名称')
    return
  }
  if (!/^https?:\/\//i.test(data.endpointUrl.trim())) {
    ElMessage.warning('端点地址必须以 http:// 或 https:// 开头')
    return
  }
  if (data.authType !== 'NONE' && !data.secret && !serverDrawer.editingId) {
    ElMessage.warning('请填写鉴权凭据')
    return
  }
  serverDrawer.saving = true
  try {
    const payload: McpServerPayload = {
      serverName: data.serverName.trim(),
      endpointUrl: data.endpointUrl.trim(),
      authType: data.authType as McpServerPayload['authType'],
      authHeader: data.authHeader,
      secret: data.secret,
      enabled: data.enabled,
    }
    if (serverDrawer.editingId) {
      await updateMcpServer(serverDrawer.editingId, payload)
      ElMessage.success('MCP 服务器已更新')
    } else {
      await createMcpServer(payload)
      ElMessage.success('MCP 服务器已创建')
    }
    serverDrawer.visible = false
    loadServers()
  } catch {
    // request.ts 已统一提示
  } finally {
    serverDrawer.saving = false
  }
}

async function toggleServer(row: McpServerItem, value: boolean) {
  try {
    await setMcpServerEnabled(row.id, value)
    row.enabled = value
    ElMessage.success(value ? '已启用' : '已停用')
  } catch {
    // 保持原状态
  }
}

async function removeServer(row: McpServerItem) {
  try {
    await ElMessageBox.confirm(
      `确认删除 MCP 服务器「${row.serverName}」？仍被个人工具引用时后端会拒绝删除。`,
      '删除服务器',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteMcpServer(row.id)
    ElMessage.success('已删除')
    loadServers()
  } catch {
    // request.ts 已统一提示
  }
}

async function runServerTest(row: McpServerItem) {
  try {
    const res = await testMcpServer(row.id)
    const info = res.data
    ElMessage.success(`连接成功：${info?.name || '未知服务'} ${info?.version || ''}`)
    loadServers()
  } catch {
    loadServers()
  }
}

async function runDiscover(row: McpServerItem) {
  try {
    const res = await discoverMcpTools(row.id)
    ElMessage.success(`同步完成，共发现 ${res.data?.length || 0} 个工具`)
    loadServers()
    if (serverToolsDrawer.visible && serverToolsDrawer.serverId === row.id) {
      serverToolsDrawer.items = res.data || []
    }
  } catch {
    loadServers()
  }
}

async function openServerTools(row: McpServerItem) {
  serverToolsDrawer.serverId = row.id
  serverToolsDrawer.serverName = row.serverName
  serverToolsDrawer.visible = true
  serverToolsDrawer.loading = true
  try {
    const res = await listMcpTools(row.id)
    serverToolsDrawer.items = res.data || []
  } catch {
    serverToolsDrawer.items = []
  } finally {
    serverToolsDrawer.loading = false
  }
}

async function toggleServerTool(row: McpToolItem, value: boolean) {
  try {
    await setMcpToolEnabled(serverToolsDrawer.serverId, row.id, value)
    row.enabled = value
    ElMessage.success(value ? '工具已启用' : '工具已停用')
  } catch {
    // 保持原状态
  }
}

function statusTag(status: string): 'success' | 'danger' | 'info' {
  if (status === 'CONNECTED') return 'success'
  if (status === 'ERROR') return 'danger'
  return 'info'
}

function statusText(status: string): string {
  if (status === 'CONNECTED') return '已连接'
  if (status === 'ERROR') return '异常'
  return '未连接'
}

// ==================== 调用日志 ====================

const logs = reactive({
  loading: false,
  records: [] as PersonalToolCallLogItem[],
  total: 0,
  page: 1,
  size: 20,
  toolCode: '',
  success: '' as any,
})

async function loadLogs() {
  logs.loading = true
  try {
    const res = await listPersonalToolLogs({
      toolCode: logs.toolCode.trim() || undefined,
      success: !logs.success ? undefined : logs.success === 'true',
      page: logs.page,
      size: logs.size,
    })
    logs.records = res.data?.records || []
    logs.total = res.data?.total || 0
  } catch {
    // request.ts 已统一提示
  } finally {
    logs.loading = false
  }
}

function searchLogs() {
  logs.page = 1
  loadLogs()
}

function resetLogs() {
  logs.toolCode = ''
  logs.success = ''
  logs.page = 1
  loadLogs()
}

function onLogPageChange(page: number) {
  logs.page = page
  loadLogs()
}

onMounted(() => {
  loadTools()
  loadServers()
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2>个人工具扩展</h2>
        <p class="subtitle">接入外部 HTTP 接口、MCP 工具或自定义函数，Agent 可在对话中自动调用（严格按账号隔离）。</p>
      </div>
      <el-button v-if="activeTab === 'tools'" type="primary" @click="openCreateTool">新增工具</el-button>
      <el-button v-else-if="activeTab === 'servers'" type="primary" @click="openCreateServer">新增 MCP 服务器</el-button>
    </div>

    <el-tabs v-model="activeTab">
      <!-- ==================== 工具列表 ==================== -->
      <el-tab-pane label="工具列表" name="tools">
        <el-card shadow="never">
          <el-table :data="tools" v-loading="toolsLoading" empty-text="还没有个人工具，点击右上角新增">
            <el-table-column prop="toolCode" label="工具编码" min-width="150" />
            <el-table-column prop="toolName" label="名称" min-width="150" />
            <el-table-column label="类型" width="100">
              <template #default="{ row }">
                <el-tag :type="row.toolType === 'HTTP' ? 'primary' : row.toolType === 'MCP' ? 'success' : 'warning'">
                  {{ row.toolType }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="启用" width="90">
              <template #default="{ row }">
                <el-switch :model-value="row.enabled" @change="(v: any) => toggleTool(row, Boolean(v))" />
              </template>
            </el-table-column>
            <el-table-column label="需确认" width="90">
              <template #default="{ row }">
                <el-tag v-if="row.needConfirm" type="warning" size="small">写操作</el-tag>
                <span v-else>—</span>
              </template>
            </el-table-column>
            <el-table-column prop="timeoutMs" label="超时(ms)" width="100" />
            <el-table-column prop="callCount" label="调用次数" width="100" />
            <el-table-column label="最近调用" min-width="160">
              <template #default="{ row }">
                <span v-if="row.lastCallTime">
                  {{ row.lastCallTime }}
                  <el-tag :type="row.lastCallSuccess ? 'success' : 'danger'" size="small">
                    {{ row.lastCallSuccess ? '成功' : '失败' }}
                  </el-tag>
                </span>
                <span v-else>—</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="220" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openTest(row)">测试</el-button>
                <el-button link type="primary" @click="openEditTool(row)">编辑</el-button>
                <el-button link type="danger" @click="removeTool(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-tab-pane>

      <!-- ==================== MCP 服务器 ==================== -->
      <el-tab-pane label="MCP 服务器" name="servers">
        <el-card shadow="never">
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="仅支持 MCP 标准 Streamable HTTP（JSON-RPC 2.0）。新增后先「测试连接」，再「同步工具」，最后到工具列表创建 MCP 类型工具。"
            class="hint"
          />
          <el-table :data="servers" empty-text="还没有 MCP 服务器">
            <el-table-column prop="serverName" label="名称" min-width="140" />
            <el-table-column prop="endpointUrl" label="端点" min-width="220" show-overflow-tooltip />
            <el-table-column prop="authType" label="鉴权" width="100" />
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag :type="statusTag(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="启用" width="90">
              <template #default="{ row }">
                <el-switch :model-value="row.enabled" @change="(v: any) => toggleServer(row, Boolean(v))" />
              </template>
            </el-table-column>
            <el-table-column label="远端信息" min-width="180">
              <template #default="{ row }">
                <span v-if="row.remoteServerName">
                  {{ row.remoteServerName }} {{ row.remoteServerVersion }}
                </span>
                <span v-else>—</span>
              </template>
            </el-table-column>
            <el-table-column prop="lastConnectTime" label="最近连接" min-width="160" />
            <el-table-column label="操作" width="300" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="runServerTest(row)">测试连接</el-button>
                <el-button link type="primary" @click="runDiscover(row)">同步工具</el-button>
                <el-button link type="primary" @click="openServerTools(row)">工具</el-button>
                <el-button link type="primary" @click="openEditServer(row)">编辑</el-button>
                <el-button link type="danger" @click="removeServer(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <p v-if="servers.some((item) => item.lastError)" class="error-tip">
            最近错误：{{ servers.find((item) => item.lastError)?.lastError }}
          </p>
        </el-card>
      </el-tab-pane>

      <!-- ==================== 调用日志 ==================== -->
      <el-tab-pane label="调用日志" name="logs">
        <el-card shadow="never">
          <div class="toolbar">
            <el-input v-model="logs.toolCode" placeholder="按工具编码筛选" clearable style="width: 220px" />
            <el-select v-model="logs.success" placeholder="全部结果" clearable style="width: 140px">
              <el-option label="成功" value="true" />
              <el-option label="失败" value="false" />
            </el-select>
            <el-button type="primary" @click="searchLogs">查询</el-button>
            <el-button @click="resetLogs">重置</el-button>
          </div>
          <el-table :data="logs.records" v-loading="logs.loading" empty-text="暂无调用记录">
            <el-table-column prop="toolCode" label="工具编码" min-width="150" />
            <el-table-column prop="toolType" label="类型" width="100" />
            <el-table-column label="结果" width="90">
              <template #default="{ row }">
                <el-tag :type="row.success === 1 ? 'success' : 'danger'" size="small">
                  {{ row.success === 1 ? '成功' : '失败' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="elapsedMs" label="耗时(ms)" width="100" />
            <el-table-column prop="requestSummary" label="请求摘要" min-width="220" show-overflow-tooltip />
            <el-table-column prop="errorMessage" label="失败原因" min-width="220" show-overflow-tooltip />
            <el-table-column prop="createTime" label="调用时间" min-width="170" />
          </el-table>
          <el-pagination
            class="pager"
            layout="total, prev, pager, next"
            :total="logs.total"
            :page-size="logs.size"
            :current-page="logs.page"
            @current-change="onLogPageChange"
          />
        </el-card>
      </el-tab-pane>
    </el-tabs>

    <!-- ==================== 工具编辑抽屉 ==================== -->
    <el-drawer v-model="toolDrawer.visible" :title="toolDrawer.editingId ? '编辑个人工具' : '新增个人工具'" size="640px">
      <el-form label-width="110px">
        <el-form-item label="工具编码" required>
          <el-input v-model="toolDrawer.data.toolCode" placeholder="例如 query_weather（Agent 调用名）" />
        </el-form-item>
        <el-form-item label="工具名称" required>
          <el-input v-model="toolDrawer.data.toolName" placeholder="展示给用户的名称" />
        </el-form-item>
        <el-form-item label="工具类型" required>
          <el-select v-model="toolDrawer.data.toolType" style="width: 100%" @change="onToolTypeChange">
            <el-option label="HTTP 接口" value="HTTP" />
            <el-option label="MCP 工具" value="MCP" />
            <el-option label="自定义函数" value="FUNCTION" />
          </el-select>
        </el-form-item>
        <el-form-item label="描述">
          <el-input
            v-model="toolDrawer.data.description"
            type="textarea"
            :rows="2"
            placeholder="告诉模型这个工具能做什么、什么时候调用"
          />
        </el-form-item>
        <el-form-item label="超时(ms)">
          <el-input-number v-model="toolDrawer.data.timeoutMs" :min="1000" :max="120000" :step="1000" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="toolDrawer.data.enabled" />
        </el-form-item>
        <el-form-item label="写操作确认">
          <el-switch v-model="toolDrawer.data.needConfirm" />
          <span class="inline-tip">开启后 Agent 调用前会生成确认卡片，用户确认后才真正执行</span>
        </el-form-item>

        <!-- ---------- 参数定义 ---------- -->
        <el-divider content-position="left">参数定义</el-divider>
        <el-table :data="toolDrawer.data.params" size="small" empty-text="无参数">
          <el-table-column label="参数名" min-width="120">
            <template #default="{ row }"><el-input v-model="row.name" placeholder="keyword" /></template>
          </el-table-column>
          <el-table-column label="类型" width="120">
            <template #default="{ row }">
              <el-select v-model="row.type">
                <el-option label="string" value="string" />
                <el-option label="integer" value="integer" />
                <el-option label="number" value="number" />
                <el-option label="boolean" value="boolean" />
                <el-option label="object" value="object" />
                <el-option label="array" value="array" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="必填" width="70">
            <template #default="{ row }"><el-switch v-model="row.required" size="small" /></template>
          </el-table-column>
          <el-table-column label="说明" min-width="150">
            <template #default="{ row }"><el-input v-model="row.description" /></template>
          </el-table-column>
          <el-table-column label="默认值" min-width="100">
            <template #default="{ row }"><el-input v-model="row.defaultValue" /></template>
          </el-table-column>
          <el-table-column label="" width="60">
            <template #default="{ $index }">
              <el-button link type="danger" @click="removeParam($index)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-button class="add-row" size="small" @click="addParam">+ 添加参数</el-button>

        <!-- ---------- HTTP 配置 ---------- -->
        <template v-if="toolDrawer.data.toolType === 'HTTP'">
          <el-divider content-position="left">HTTP 配置</el-divider>
          <el-form-item label="请求方法">
            <el-select v-model="toolDrawer.data.config.method" style="width: 140px">
              <el-option v-for="m in ['GET', 'POST', 'PUT', 'DELETE', 'PATCH', 'HEAD']" :key="m" :label="m" :value="m" />
            </el-select>
          </el-form-item>
          <el-form-item label="接口地址" required>
            <el-input v-model="toolDrawer.data.config.url" placeholder="https://api.example.com/search?q={{args.keyword}}" />
          </el-form-item>
          <el-form-item label="鉴权方式">
            <el-select v-model="toolDrawer.data.config.authType" style="width: 180px">
              <el-option label="无需鉴权" value="NONE" />
              <el-option label="Bearer Token" value="BEARER" />
              <el-option label="API Key" value="API_KEY" />
              <el-option label="Basic" value="BASIC" />
              <el-option label="OAuth2 客户端凭证" value="OAUTH2" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="toolDrawer.data.config.authType === 'API_KEY'" label="Key 请求头">
            <el-input v-model="toolDrawer.data.config.authHeader" placeholder="X-API-Key" />
          </el-form-item>
          <el-form-item v-if="['BASIC', 'OAUTH2'].includes(toolDrawer.data.config.authType)" label="clientId">
            <el-input v-model="toolDrawer.data.config.clientId" />
          </el-form-item>
          <el-form-item v-if="toolDrawer.data.config.authType === 'OAUTH2'" label="tokenUrl">
            <el-input v-model="toolDrawer.data.config.tokenUrl" placeholder="https://.../oauth/token" />
          </el-form-item>
          <el-form-item v-if="toolDrawer.data.config.authType !== 'NONE'" label="凭据">
            <el-input
              v-model="toolDrawer.data.secret"
              type="password"
              show-password
              :placeholder="toolDrawer.editingId ? '留空或 **** 表示不修改' : 'API Key / Token / client_secret'"
            />
          </el-form-item>
          <el-form-item label="请求头">
            <div class="kv-box">
              <div v-for="(row, index) in toolDrawer.headerRows" :key="index" class="kv-row">
                <el-input v-model="row.key" placeholder="Header 名" />
                <el-input v-model="row.value" placeholder="值（支持 {{args.xxx}}）" />
                <el-button link type="danger" @click="removeRow(toolDrawer.headerRows, index)">删除</el-button>
              </div>
              <el-button size="small" @click="addHeaderRow">+ 添加请求头</el-button>
            </div>
          </el-form-item>
          <el-form-item label="Query 参数">
            <div class="kv-box">
              <div v-for="(row, index) in toolDrawer.queryRows" :key="index" class="kv-row">
                <el-input v-model="row.key" placeholder="参数名" />
                <el-input v-model="row.value" placeholder="{{args.keyword}}" />
                <el-button link type="danger" @click="removeRow(toolDrawer.queryRows, index)">删除</el-button>
              </div>
              <el-button size="small" @click="addQueryRow">+ 添加 Query 参数</el-button>
            </div>
          </el-form-item>
          <el-form-item label="请求体模板">
            <el-input
              v-model="toolDrawer.data.config.bodyTemplate"
              type="textarea"
              :rows="3"
              placeholder='{"keyword": "{{args.keyword}}"}'
            />
          </el-form-item>
          <el-form-item label="响应提取路径">
            <el-input v-model="toolDrawer.data.config.responsePath" placeholder="$.data.items[0].name（留空返回完整 JSON）" />
          </el-form-item>
          <el-form-item label="响应解析">
            <el-select v-model="toolDrawer.data.config.responseMode" style="width: 140px">
              <el-option label="JSON" value="JSON" />
              <el-option label="纯文本" value="TEXT" />
            </el-select>
          </el-form-item>
        </template>

        <!-- ---------- MCP 配置 ---------- -->
        <template v-if="toolDrawer.data.toolType === 'MCP'">
          <el-divider content-position="left">MCP 配置</el-divider>
          <el-form-item label="服务器" required>
            <el-select
              v-model="toolDrawer.data.config.serverId"
              placeholder="选择 MCP 服务器"
              style="width: 100%"
              @change="onMcpServerChange"
            >
              <el-option
                v-for="server in servers"
                :key="server.id"
                :label="`${server.serverName}（${statusText(server.status)}）`"
                :value="server.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="远端工具" required>
            <el-select v-model="toolDrawer.data.config.remoteTool" placeholder="选择远端工具" filterable style="width: 100%">
              <el-option v-for="item in mcpToolOptions" :key="item.name" :label="item.name" :value="item.name">
                <span>{{ item.name }}</span>
                <span class="option-desc">{{ item.description }}</span>
              </el-option>
            </el-select>
          </el-form-item>
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="参数定义留空时，系统会自动从远端 inputSchema 推导；如需固定参数说明可手动填写。"
          />
        </template>

        <!-- ---------- FUNCTION 配置 ---------- -->
        <template v-if="toolDrawer.data.toolType === 'FUNCTION'">
          <el-divider content-position="left">函数模板</el-divider>
          <el-form-item label="执行模板" required>
            <el-input
              v-model="toolDrawer.data.config.template"
              type="textarea"
              :rows="5"
              placeholder='{{#if args.city}}{{args.city}} 天气查询结果：晴{{else}}未提供城市{{/if}}'
            />
          </el-form-item>
          <el-form-item label="返回值类型">
            <el-select v-model="toolDrawer.data.config.resultMode" style="width: 140px">
              <el-option label="文本" value="TEXT" />
              <el-option label="JSON" value="JSON" />
            </el-select>
          </el-form-item>
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="支持变量：{{args.xxx}}、{{user.id}}、{{tool.code}}、{{now}}、{{uuid}}；支持 {{#if}}/{{else}}/{{/if}} 与 |json、|url 过滤器。"
          />
        </template>
      </el-form>

      <template #footer>
        <el-button @click="toolDrawer.visible = false">取消</el-button>
        <el-button type="primary" :loading="toolDrawer.saving" @click="saveTool">保存</el-button>
      </template>
    </el-drawer>

    <!-- ==================== 测试对话框 ==================== -->
    <el-dialog v-model="testDialog.visible" title="测试个人工具" width="640px">
      <p class="dialog-tip">测试会真实调用外部服务（跳过确认门禁、不要求工具已启用）。</p>
      <el-form label-width="90px">
        <el-form-item label="工具">
          <span>{{ testDialog.tool?.toolName }}（{{ testDialog.tool?.toolCode }}）</span>
        </el-form-item>
        <el-form-item label="参数 JSON">
          <el-input v-model="testDialog.argsText" type="textarea" :rows="8" />
        </el-form-item>
      </el-form>
      <el-input
        v-if="testDialog.result"
        class="result-box"
        :model-value="testDialog.result"
        type="textarea"
        :rows="10"
        readonly
      />
      <template #footer>
        <el-button @click="testDialog.visible = false">关闭</el-button>
        <el-button type="primary" :loading="testDialog.loading" @click="runTest">执行测试</el-button>
      </template>
    </el-dialog>

    <!-- ==================== MCP 服务器编辑抽屉 ==================== -->
    <el-drawer v-model="serverDrawer.visible" :title="serverDrawer.editingId ? '编辑 MCP 服务器' : '新增 MCP 服务器'" size="520px">
      <el-form label-width="100px">
        <el-form-item label="服务器名称" required>
          <el-input v-model="serverDrawer.data.serverName" placeholder="例如 公司知识库" />
        </el-form-item>
        <el-form-item label="端点地址" required>
          <el-input v-model="serverDrawer.data.endpointUrl" placeholder="https://example.com/mcp" />
        </el-form-item>
        <el-form-item label="鉴权方式">
          <el-select v-model="serverDrawer.data.authType" style="width: 100%">
            <el-option label="无需鉴权" value="NONE" />
            <el-option label="Bearer Token" value="BEARER" />
            <el-option label="API Key" value="API_KEY" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="serverDrawer.data.authType === 'API_KEY'" label="Key 请求头">
          <el-input v-model="serverDrawer.data.authHeader" placeholder="X-API-Key" />
        </el-form-item>
        <el-form-item v-if="serverDrawer.data.authType !== 'NONE'" label="凭据">
          <el-input
            v-model="serverDrawer.data.secret"
            type="password"
            show-password
            :placeholder="serverDrawer.editingId ? '留空或 **** 表示不修改' : 'Bearer Token / API Key'"
          />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="serverDrawer.data.enabled" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="serverDrawer.visible = false">取消</el-button>
        <el-button type="primary" :loading="serverDrawer.saving" @click="saveServer">保存</el-button>
      </template>
    </el-drawer>

    <!-- ==================== 远端工具列表抽屉 ==================== -->
    <el-drawer v-model="serverToolsDrawer.visible" :title="`远端工具 - ${serverToolsDrawer.serverName}`" size="720px">
      <p class="dialog-tip">这里展示「同步工具」拉取到的远端工具。停用后，个人工具创建时无法选择该工具。</p>
      <el-table :data="serverToolsDrawer.items" v-loading="serverToolsDrawer.loading" empty-text="还没有同步任何工具">
        <el-table-column prop="name" label="工具名" min-width="160" />
        <el-table-column prop="description" label="描述" min-width="220" show-overflow-tooltip />
        <el-table-column label="启用" width="90">
          <template #default="{ row }">
            <el-switch :model-value="row.enabled" @change="(v: any) => toggleServerTool(row, Boolean(v))" />
          </template>
        </el-table-column>
        <el-table-column label="参数 Schema" min-width="200">
          <template #default="{ row }">
            <el-popover placement="left" width="420" trigger="click">
              <pre class="json-preview">{{ JSON.stringify(row.inputSchema || {}, null, 2) }}</pre>
              <template #reference>
                <el-button link type="primary">查看</el-button>
              </template>
            </el-popover>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>
  </div>
</template>

<style scoped>
.page {
  padding: 4px 2px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 14px;
}

.page-head h2 {
  margin: 0 0 4px;
  font-size: 18px;
  color: #1f2329;
}

.subtitle {
  margin: 0;
  font-size: 13px;
  color: #8b93a1;
}

.hint {
  margin-bottom: 12px;
}

.toolbar {
  display: flex;
  gap: 10px;
  margin-bottom: 12px;
}

.pager {
  margin-top: 12px;
  justify-content: flex-end;
}

.add-row {
  margin-top: 8px;
}

.inline-tip {
  margin-left: 10px;
  font-size: 12px;
  color: #9ca3af;
}

.kv-box {
  width: 100%;
}

.kv-row {
  display: grid;
  grid-template-columns: 1fr 1.6fr auto;
  gap: 8px;
  margin-bottom: 8px;
}

.option-desc {
  margin-left: 8px;
  color: #9ca3af;
  font-size: 12px;
}

.dialog-tip {
  margin: 0 0 12px;
  font-size: 13px;
  color: #6b7280;
}

.result-box {
  margin-top: 8px;
}

.json-preview {
  margin: 0;
  max-height: 360px;
  overflow: auto;
  font-size: 12px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-all;
}

.error-tip {
  margin: 10px 0 0;
  font-size: 12px;
  color: #dc2626;
}
</style>
