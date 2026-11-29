"""服务级配置。

这里集中存放 MCP 服务的元信息，避免散落在各处。
注意：MCP 协议的 serverInfo 中 name/version 会通过 FastMCP 初始化参数上报，
客户端（Claude Desktop、Cursor、MCP Inspector 等）据此识别服务身份。
"""

# 服务名称：出现在 initialize 响应的 serverInfo.name 字段中
SERVER_NAME = "text-toolkit"

# 服务说明：会随 initialize 响应下发给客户端，作为「如何使用本服务」的提示词，
# 帮助上层大模型判断何时调用哪个工具。写得越清晰，工具选择越准确。
SERVER_INSTRUCTIONS = """这是一个通用的文本/计算工具服务，提供三个工具：
1. transform_text：对文本做大小写、反转、去空白等转换。
2. calculate：安全地计算一个数学表达式（支持 + - * / // % ** 和括号）。
3. analyze_text：统计文本的字符数、词数、行数、中文字符数等指标。
当用户提出「转换/统计某段文本」或「计算某个算术表达式」时，优先调用对应工具，
不要自行心算或猜测结果。"""

# HTTP 类传输（sse / streamable-http）的默认监听地址；stdio 传输不使用这两项
DEFAULT_HOST = "127.0.0.1"
DEFAULT_PORT = 8000

# 日志级别：仅输出到 stderr，绝不影响 stdout 上的 JSON-RPC 通道
LOG_LEVEL = "INFO"
