#!/usr/bin/env python3
"""不依赖 MCP 客户端的协作看板命令行。需要 Python 3.9+。"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request

READ = {"list_tasks", "get_task", "list_sessions"}
TOOLS = READ | {"register_session", "heartbeat", "end_session", "create_task",
                "edit_task", "claim_task", "update_task", "handoff_task",
                "finish_task", "reopen_task", "comment_task"}


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


class BoardError(Exception):
    pass


def request(url, token, method, params, rid=None, version=None):
    payload = {"jsonrpc": "2.0", "method": method, "params": params}
    if rid is not None:
        payload["id"] = rid
    headers = {"Content-Type": "application/json", "Accept": "application/json, text/event-stream"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if version:
        headers["MCP-Protocol-Version"] = version
    req = urllib.request.Request(url, json.dumps(payload).encode(), headers)
    with urllib.request.build_opener(NoRedirect).open(req, timeout=8) as response:
        if rid is None:
            return
        raw = response.read(4_000_001)
        if len(raw) > 4_000_000:
            raise BoardError("响应过大，请减少 limit")
        reply = json.loads(raw)
    if reply.get("id") != rid or "result" not in reply:
        raise BoardError("服务拒绝请求，请核对工具名、权限和字段")
    return reply["result"]


def invoke(url, token, name, args):
    hello = request(url, token, "initialize", {
        "protocolVersion": "2025-11-25", "capabilities": {},
        "clientInfo": {"name": "rebili-cloud", "version": "1.0.0"}}, 1)
    version = hello["protocolVersion"]
    request(url, token, "notifications/initialized", {}, version=version)
    if name == "probe":
        result = request(url, token, "tools/list", {}, 2, version)
        tools = {tool["name"] for tool in result["tools"]}
        if not READ <= tools:
            raise BoardError("缺少看板读取工具")
        return {"mode": "write" if TOOLS <= tools else "read"}
    result = request(url, token, "tools/call", {"name": name, "arguments": args}, 2, version)
    content = result["content"][0]["text"]
    if result.get("isError"):
        raise BoardError(content[:400])
    return json.loads(content)


def state_path(url, token, handle, directory):
    key = hashlib.sha256((url + token + handle).encode()).hexdigest()
    return Path(directory) / ("rb-session-" + key)


def run(url, token, name, args, handle, directory):
    if "session" in args:
        raise BoardError("脚本自动管理会话，请只用 --handle")
    if name == "probe" or name in READ:
        return invoke(url, token, name, args)
    if name == "register_session":
        if handle:
            raise BoardError("每个对话只注册一次，请复用已有句柄")
        handle = secrets.token_hex(12)
    elif not re.fullmatch("[a-f0-9]{24}", handle or ""):
        raise BoardError("请使用注册时返回的句柄")
    state = state_path(url, token, handle, directory)
    if name == "register_session":
        result = invoke(url, token, name, args)
        try:
            with state.open("x", encoding="utf8") as output:
                output.write(result.pop("session"))
        except OSError:
            raise BoardError("无法保存会话状态，请检查 REBILI_BOARD_STATE 目录或重新注册")
        result["handle"] = handle
        return result
    if not state.is_file() or state.is_symlink():
        raise BoardError("会话不可用，请先查任务归属再重新注册")
    args["session"] = state.read_text(encoding="utf8")
    result = invoke(url, token, name, args)
    if name == "end_session":
        state.unlink()
    return result


def main():
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tool", choices=sorted(TOOLS | {"probe"}))
    parser.add_argument("args", nargs="?", default="{}", help="JSON 对象，- 从标准输入读取")
    parser.add_argument("--handle", help="注册返回的本会话句柄")
    opts = parser.parse_args()
    url = os.environ.get("REBILI_BOARD_URL", "").strip()
    token = os.environ.get("REBILI_BOARD_TOKEN", "").strip()
    if not url or not token:
        if opts.tool == "probe":
            print('{"mode":"offline","reason":"未设置看板地址或工具令牌"}')
            return 0
        print("请通过环境变量配置 REBILI_BOARD_URL 和 REBILI_BOARD_TOKEN", file=sys.stderr)
        return 2
    try:
        parsed = urllib.parse.urlsplit(url)
        if parsed.scheme != "https" and parsed.hostname not in {"127.0.0.1", "localhost"}:
            raise BoardError("看板地址必须使用 HTTPS")
        args = json.loads(sys.stdin.read() if opts.args == "-" else opts.args)
        if not isinstance(args, dict):
            raise BoardError("参数须为 JSON 对象")
        directory = os.environ.get("REBILI_BOARD_STATE") or tempfile.gettempdir()
        print(json.dumps(run(url, token, opts.tool, args, opts.handle, directory), ensure_ascii=False))
        return 0
    except urllib.error.HTTPError as exc:
        print("看板 HTTP", exc.code, "请检查权限、配置和连接", file=sys.stderr)
    except BoardError as exc:
        print(str(exc).replace(token, "***"), file=sys.stderr)
        return 3
    except (OSError, ValueError, KeyError, IndexError, TypeError, AttributeError):
        print("连接或参数异常，写入结果未知，先查询再决定是否重试", file=sys.stderr)
    return 2


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf8")
        sys.stderr.reconfigure(encoding="utf8")
    sys.exit(main())
