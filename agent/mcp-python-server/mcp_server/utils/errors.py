"""工具层通用错误类型与参数校验辅助函数。

设计要点：
- 工具内部校验失败时抛出 ToolInputError（业务语义的「参数不合法」）；
- 工具对外暴露前再包装为 MCP SDK 的 ToolError，
  这样客户端收到的是 isError=True 的工具执行结果，
  而不是 JSON-RPC 协议级错误，符合 MCP 规范对工具错误的约定。
"""


class ToolInputError(ValueError):
    """工具入参不合法（空文本、非法表达式、不支持的枚举值等）。"""


def require_non_empty_text(value: str, field: str) -> str:
    """校验字符串参数非空，返回原值（不做裁剪，避免改写用户输入）。

    :param value: 待校验的入参
    :param field: 参数名，用于拼接错误信息，便于客户端定位问题
    """
    if not isinstance(value, str):
        raise ToolInputError(f"参数 {field} 必须是字符串，实际类型为 {type(value).__name__}")
    if value.strip() == "":
        raise ToolInputError(f"参数 {field} 不能为空字符串")
    return value
