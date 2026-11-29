/**
 * 模型管理接口封装 —— 对齐后端 LlmModelController / LlmChatController。
 * 页面组件只 import 这里的方法。
 */
import request from './request'
import type { Result } from '@/types'
import { useAuthStore } from '@/stores/auth'

export interface LlmModel {
  id: number
  modelId: string
  modelName: string
  modelType: string      // BUILTIN / CUSTOM
  modelScope: string     // BUILTIN / PLATFORM / PRIVATE
  status: string         // ENABLED / DISABLED
  apiBase: string
  apiKey: string         // 后端脱敏返回 ****
  categoryId: number | null
  categoryName: string | null
  isActive: number       // 0/1
  remark?: string
  createdBy?: number | null
  createTime?: string
  updateTime?: string
}

export interface LlmModelSaveReq {
  modelId: string
  modelName: string
  apiBase: string
  apiKey?: string        // 空表示不修改原密钥
  modelScope?: string    // ROOT 可选，USER 会被强制 PRIVATE
  categoryId?: number | null
  status?: string
  remark?: string
}

export interface LlmChatReq {
  prompt: string
  /** 目标会话 id；首次对话不传，后端自动新建并返回 */
  sessionId?: number | null
}
/** 对话返回：sessionId 用于把多轮消息归入同一会话 */
export interface LlmChatResp {
  sessionId: number | null
  reply: string
}
export interface LlmModelTestReq { apiBase: string; apiKey: string; modelId: string }

/** 列表（自动按当前用户可见性过滤，后端做的） */
export function listModels(categoryId?: number): Promise<Result<LlmModel[]>> {
  return request.get('/llm/models', { params: categoryId ? { categoryId } : {} })
}
/** 详情（自己可见的才返回，别人的 PRIVATE → 403） */
export function getModel(id: number): Promise<Result<LlmModel>> {
  return request.get(`/llm/models/${id}`)
}
/** 新增 */
export function createModel(data: LlmModelSaveReq): Promise<Result<LlmModel>> {
  return request.post('/llm/models', data)
}
/** 修改 */
export function updateModel(id: number, data: LlmModelSaveReq): Promise<Result<LlmModel>> {
  return request.put(`/llm/models/${id}`, data)
}
/** 删除 */
export function deleteModel(id: number): Promise<Result<void>> {
  return request.delete(`/llm/models/${id}`)
}
/** 激活为当前对话模型（可见就能激活，不要求所有权） */
export function activateModel(id: number): Promise<Result<void>> {
  return request.put(`/llm/models/${id}/activate`)
}
/** 连接测试（临时调用，不走 DB） */
export function testConnection(data: LlmModelTestReq): Promise<Result<any>> {
  return request.post('/llm/models/test', data)
}
/** 对话：模型可能先调工具再总结，本地 7B 可能耗时 1-3 分钟，单独放宽超时；对话内容后端自动落库 */
export function chat(data: LlmChatReq): Promise<Result<LlmChatResp>> {
  return request.post('/llm/chat', data, { timeout: 300000 })
}

// ==================== SSE 流式对话 ====================

/** 流式事件回调：token 为增量文本，fullText 为累积全文（方便直接绑定到气泡） */
export interface ChatStreamHandlers {
  /** 后端分配/确认会话 id（新会话首次对话时下发） */
  onMeta?: (sessionId: number) => void
  /** 收到一个增量分片 */
  onToken?: (text: string, fullText: string) => void
  /** 正常结束：reply 为后端落库的完整回复（可能与前端累积内容存在细微差异，作为最终值） */
  onDone?: (payload: { sessionId: number | null; reply: string }) => void
  /** 业务错误事件（模型失败、超时等）：后端已落库错误文案 */
  onError?: (message: string) => void
  /** 工具开始执行（P2 执行轨迹） */
  onToolStart?: (toolCode: string) => void
  /** 工具执行结束 */
  onToolEnd?: (payload: { toolCode: string; success: boolean; elapsedMs: number }) => void
  /** 写操作需要用户确认（P2 确认卡片） */
  onConfirmRequired?: (payload: { pendingActionId: string; toolCode: string; message: string }) => void
}

/** 流式对话返回值（与同步接口结构一致，方便调用方复用） */
export interface ChatStreamResult {
  sessionId: number | null
  reply: string
}

/**
 * 静默超时：后端每 15s 会发一次 SSE 注释心跳，正常情况下不会连续 90s 没有任何字节。
 * 若超过该时间仍无数据，说明连接已假死（网关/代理断开但浏览器未感知），主动结束避免按钮卡死。
 */
const STREAM_STALL_TIMEOUT_MS = 90_000

/**
 * SSE 流式对话（POST + fetch + ReadableStream）。
 * <p>
 * 为什么不用 EventSource：EventSource 只支持 GET，无法携带请求体，也无法自定义 Authorization 头；
 * 本项目的鉴权是 `Authorization: Bearer <token>`，因此必须用 fetch 读取 ReadableStream 手动解析 SSE。
 * <p>
 * 取消：传入 AbortController.signal，调用 controller.abort() 即可中断连接；
 * 后端会检测到连接断开，把已生成内容落库并标注"已停止生成"。
 *
 * @param data     对话请求（prompt + 可选 sessionId）
 * @param handlers 流式事件回调
 * @param signal   取消信号
 * @returns 流正常结束后返回后端确认的 sessionId 与完整回复；异常/取消时抛错
 */
export async function chatStream(
  data: LlmChatReq,
  handlers: ChatStreamHandlers = {},
  signal?: AbortSignal,
): Promise<ChatStreamResult> {
  const auth = useAuthStore()

  /** 发起一次流式请求；token 每次重新读取，方便 401 刷新后重试 */
  const doFetch = (token: string | null) => fetch('/recruit/llm/chat/stream', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      // 明确告知服务端期望 SSE；同时避免中间层做内容协商或压缩
      Accept: 'text/event-stream',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: JSON.stringify(data),
    signal,
  })

  let resp = await doFetch(auth.accessToken)

  // access token 过期（JWT 过滤器返回 401）：复用 refreshToken 刷新一次后重试。
  // 流式请求绕过了 axios 拦截器，这里手动补上同样的续期逻辑，避免长对话中途登录态过期直接失败。
  if (resp.status === 401 && auth.refreshToken) {
    try {
      const { refresh } = await import('@/api/auth')
      const body = await refresh({ refreshToken: auth.refreshToken })
      auth.setTokens(body.data.accessToken, body.data.refreshToken)
      resp = await doFetch(auth.accessToken)
    } catch {
      auth.clear()
      throw new Error('登录已过期，请重新登录')
    }
  }

  if (!resp.ok) {
    // 非 2xx：后端异常统一返回 Result JSON，尽量把后端 message 透出给用户
    let message = `请求失败（HTTP ${resp.status}）`
    try {
      const body = await resp.json()
      if (body?.message) message = body.message
    } catch { /* 非 JSON 响应体（如网关错误页），保留默认文案 */ }
    throw new Error(message)
  }
  if (!resp.body) {
    throw new Error('当前浏览器不支持流式响应（ReadableStream 不可用），请升级浏览器')
  }

  const reader = resp.body.getReader()
  const decoder = new TextDecoder('utf-8')
  /** 未解析完的半帧缓冲；TCP 分包可能把一帧拆成多块，必须跨 chunk 拼接 */
  let buffer = ''
  let fullText = ''
  let sessionId: number | null = data.sessionId ?? null
  let finished = false
  let serverError: string | null = null
  let donePayload: ChatStreamResult | null = null

  /** 解析单个 SSE 帧（event + data），帧之间以空行分隔 */
  const handleFrame = (frame: string) => {
    if (!frame.trim()) return
    let event = 'message'
    const dataLines: string[] = []
    for (const rawLine of frame.split(/\r?\n/)) {
      // 空行 / 以 ':' 开头的行为 SSE 注释（后端心跳 ":ping"），忽略
      if (!rawLine || rawLine.startsWith(':')) continue
      if (rawLine.startsWith('event:')) {
        event = rawLine.slice('event:'.length).trim()
      } else if (rawLine.startsWith('data:')) {
        // 规范允许 data 后有一个空格；多行 data 用换行拼接
        dataLines.push(rawLine.slice('data:'.length).replace(/^ /, ''))
      }
    }
    if (dataLines.length === 0) return

    let payload: any
    try {
      payload = JSON.parse(dataLines.join('\n'))
    } catch {
      return // 非 JSON（理论上不会出现），跳过该帧，不影响后续分片
    }

    if (event === 'meta') {
      if (payload?.sessionId != null) {
        sessionId = Number(payload.sessionId)
        handlers.onMeta?.(sessionId as number)
      }
      return
    }
    if (event === 'token') {
      const piece = String(payload?.text ?? '')
      if (!piece) return
      fullText += piece // 累积全文，保证顺序与完整性由前端自身维护
      handlers.onToken?.(piece, fullText)
      return
    }
    if (event === 'done') {
      finished = true
      const reply = typeof payload?.reply === 'string' && payload.reply ? payload.reply : fullText
      donePayload = {
        sessionId: payload?.sessionId != null ? Number(payload.sessionId) : sessionId,
        reply,
      }
      handlers.onDone?.(donePayload)
      return
    }
    if (event === 'error') {
      finished = true
      serverError = String(payload?.message || '生成失败')
      handlers.onError?.(serverError)
      return
    }
    if (event === 'tool_start') {
      handlers.onToolStart?.(String(payload?.toolCode || ''))
      return
    }
    if (event === 'tool_end') {
      handlers.onToolEnd?.({
        toolCode: String(payload?.toolCode || ''),
        success: Boolean(payload?.success),
        elapsedMs: Number(payload?.elapsedMs || 0),
      })
      return
    }
    if (event === 'confirm_required') {
      handlers.onConfirmRequired?.({
        pendingActionId: String(payload?.pendingActionId || ''),
        toolCode: String(payload?.toolCode || ''),
        message: String(payload?.message || '该操作需要确认'),
      })
    }
  }

  /** 最近一次收到字节的时间：用于识别假死连接 */
  let lastActivity = Date.now()
  /** 是否因静默超时被主动结束 */
  let stalled = false
  // 看门狗：连接假死时浏览器可能长时间不回调 read()，这里主动 cancel 触发结束
  const watchdog = setInterval(() => {
    if (finished || stalled) return
    if (Date.now() - lastActivity > STREAM_STALL_TIMEOUT_MS) {
      stalled = true
      try { reader.cancel() } catch { /* 已释放则忽略 */ }
    }
  }, 5000)

  try {
    // 逐块读取：只有完整帧（以空行结尾）才解析渲染，避免把半截 JSON 交给 JSON.parse。
    // 收到 done/error 终止事件后立即退出循环，不再等服务端关闭连接：
    // 服务端 complete() 后个别代理/浏览器可能迟迟不给 EOF，会让「停止生成」按钮长时间卡住。
    while (!finished) {
      const { done, value } = await reader.read()
      if (done) break
      lastActivity = Date.now()
      buffer += decoder.decode(value, { stream: true })
      let match = /\r?\n\r?\n/.exec(buffer)
      while (match) {
        const frame = buffer.slice(0, match.index)
        buffer = buffer.slice(match.index + match[0].length)
        handleFrame(frame)
        if (finished) break
        match = /\r?\n\r?\n/.exec(buffer)
      }
    }
    // 仅自然 EOF 时才补解析残留最后一帧（已被终止事件结束时无需再解析后续内容）
    if (!finished) {
      buffer += decoder.decode()
      if (buffer.trim()) handleFrame(buffer)
    }
  } finally {
    clearInterval(watchdog)
    // 收到终止事件后主动取消读取，尽快释放连接，不依赖服务端 EOF
    if (finished) {
      try { await reader.cancel() } catch { /* 已关闭则忽略 */ }
    }
    // 及时释放读锁，避免大体积响应时连接/内存被长期占用
    try { reader.releaseLock() } catch { /* 已释放则忽略 */ }
  }

  if (finished) {
    if (serverError) throw new Error(serverError)
    return donePayload ?? { sessionId, reply: fullText }
  }
  if (stalled) {
    throw new Error('连接长时间无响应，已自动结束，请重试')
  }
  if (signal?.aborted) {
    throw new DOMException('已停止生成', 'AbortError')
  }
  throw new Error('连接已中断，未收到完整回复')
}

