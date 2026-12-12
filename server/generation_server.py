#!/usr/bin/env python3
"""USB-only Seedream gateway. Standard library; no provider secret leaves this Mac."""
import argparse
import base64
import concurrent.futures
import hashlib
import hmac
import json
import os
from pathlib import Path
import re
import secrets
import shlex
import sqlite3
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT = Path(__file__).resolve().parent
ARK_URL = "https://ark.cn-beijing.volces.com/api/v3/images/generations"
MAX_BODY = 12 * 1024 * 1024
MAX_RESULT = 32 * 1024 * 1024
ID = re.compile(r"^[a-zA-Z0-9-]{1,100}$")


class Problem(Exception):
    def __init__(self, status, message):
        self.status, self.message = status, message


def configuration():
    values = {}
    path = ROOT / ".env"
    if path.exists():
        if path.is_symlink() or path.stat().st_mode & 0o077:
            raise SystemExit("server/.env 必须是权限 600 的普通文件。")
        for line in path.read_text().splitlines():
            if not line.strip() or line.lstrip().startswith("#"):
                continue
            key, sep, raw = line.partition("=")
            if not sep or not re.fullmatch(r"[A-Z_]+", key):
                raise SystemExit("server/.env 格式错误；请重新运行配置向导。")
            parts = shlex.split(raw, comments=False)
            if len(parts) > 1:
                raise SystemExit("server/.env 格式错误；不会执行文件里的命令。")
            values[key] = parts[0] if parts else ""
    for key in ("ARK_API_KEY", "ARK_PRIMARY_MODEL", "ARK_BACKUP_MODEL",
                "ARK_PRIMARY_LIMIT", "ARK_BACKUP_LIMIT"):
        if key in os.environ:
            values[key] = os.environ[key]
    key = values.get("ARK_API_KEY", "").strip()
    if not key:
        raise SystemExit("尚未配置 Key。请在自己的终端运行 bash scripts/setup-generation.sh。")
    primary = values.get("ARK_PRIMARY_MODEL", "doubao-seedream-5-0-lite-260128")
    backup = values.get("ARK_BACKUP_MODEL", "doubao-seedream-4-0-260415")
    for model in (primary, backup):
        if not re.fullmatch(r"(?:doubao-seedream-[a-zA-Z0-9-]+|ep-[a-zA-Z0-9-]+)", model):
            raise SystemExit("模型 ID 无效，请从方舟控制台复制 Model ID 或 ep- 接入点 ID。")
    if primary == backup:
        raise SystemExit("主模型与备用模型应使用不同 ID。")
    try:
        limits = {primary: int(values.get("ARK_PRIMARY_LIMIT", "50")),
                  backup: int(values.get("ARK_BACKUP_LIMIT", "200"))}
        if any(n < 0 or n > 10000 for n in limits.values()):
            raise ValueError()
    except ValueError:
        raise SystemExit("额度必须为 0 至 10000 的整数。")
    return key, primary, backup, limits


def device_token(state):
    state.mkdir(mode=0o700, parents=True, exist_ok=True)
    os.chmod(state, 0o700)
    path = state / "device-token"
    if not path.exists():
        with path.open("x") as output:
            os.chmod(path, 0o600)
            output.write(secrets.token_urlsafe(32))
    return path.read_text().strip()


class Gateway:
    def __init__(self, key):
        self.key = key

    def __call__(self, model, payload):
        body = {"model": model, "prompt": payload["prompt"], "image": payload["images"],
                "size": "2K", "response_format": "b64_json", "stream": False,
                "sequential_image_generation": "disabled", "watermark": True}
        request = urllib.request.Request(ARK_URL, json.dumps(body).encode(),
                                         {"Authorization": "Bearer " + self.key,
                                          "Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(request, timeout=180) as response:
                raw = response.read(MAX_RESULT + 1)
            if len(raw) > MAX_RESULT:
                raise Problem(502, "返回图片过大；请检查方舟任务，不会自动重新提交。")
            result = json.loads(raw)
        except urllib.error.HTTPError as error:
            # Provider bodies can echo input; never forward/log them or the key.
            if error.code in (401, 403):
                raise Problem(502, "方舟鉴权或模型权限不足，请检查 Key 和模型开通状态。")
            if error.code == 404:
                raise Problem(502, "方舟模型 ID 不可用，请从控制台确认版本或接入点 ID。")
            if error.code == 429:
                raise Problem(502, "方舟限流或额度不足；请检查控制台后再主动重试。")
            raise Problem(502, "方舟未返回可用图片；请检查控制台。不会自动切模型或重发。")
        if result.get("error") or not result.get("data") or result["data"][0].get("error"):
            raise Problem(502, "模型未生成图片，可能因审核或参数限制；请检查控制台。")
        encoded = result["data"][0].get("b64_json", "")
        try:
            data = base64.b64decode(encoded, validate=True)
        except (ValueError, TypeError):
            raise Problem(502, "模型返回图片格式异常；不会自动重发。")
        if not data or len(data) > 24 * 1024 * 1024:
            raise Problem(502, "模型未返回有效图片；不会自动重发。")
        if not (data.startswith(b"\x89PNG\r\n\x1a\n") or data.startswith(b"\xff\xd8\xff")):
            raise Problem(502, "模型返回了不支持的图片格式。")
        return data


class Jobs:
    def __init__(self, state, primary, backup, limits, gateway):
        self.state, self.primary, self.backup = state, primary, backup
        self.limits, self.gateway = limits, gateway
        self.token = device_token(state)
        self.lock = threading.RLock()
        self.pool = concurrent.futures.ThreadPoolExecutor(max_workers=1)
        self.db = sqlite3.connect(str(state / "jobs.sqlite3"), check_same_thread=False)
        self.db.row_factory = sqlite3.Row
        self.db.execute("""CREATE TABLE IF NOT EXISTS jobs (
            id TEXT PRIMARY KEY, digest TEXT NOT NULL, owner TEXT NOT NULL,
            model TEXT NOT NULL, status TEXT NOT NULL, payload TEXT,
            result BLOB, message TEXT NOT NULL DEFAULT '', created REAL NOT NULL)""")
        # A crash after sending must never trigger a second paid generation.
        self.db.execute("UPDATE jobs SET status='unknown', payload=NULL, message=? WHERE status='running'",
                        ("后端重启，无法确认方舟是否已完成；请先检查控制台，不会自动重发。",))
        self.db.commit()
        for row in self.db.execute("SELECT id FROM jobs WHERE status='queued'").fetchall():
            self.pool.submit(self.run, row["id"])

    def usage(self):
        with self.lock:
            counts = {row[0]: row[1] for row in self.db.execute(
                "SELECT model, COUNT(*) FROM jobs GROUP BY model")}
            return [{"model": model, "submitted": counts.get(model, 0), "limit": self.limits[model],
                     "remaining": max(0, self.limits[model] - counts.get(model, 0))}
                    for model in (self.primary, self.backup)]

    def submit(self, payload):
        if not isinstance(payload, dict):
            raise Problem(400, "无效任务。")
        for key in ("id", "owner", "activityId", "ideaId"):
            if not isinstance(payload.get(key), str) or not ID.fullmatch(payload[key]):
                raise Problem(400, "任务归属信息无效。")
        if payload.get("kind") not in ("outfit", "portrait"):
            raise Problem(400, "未知生成类型。")
        prompt = payload.get("prompt")
        images = payload.get("images")
        if not isinstance(prompt, str) or not 1 <= len(prompt) <= 6000:
            raise Problem(400, "画画描述应为 1 至 6000 字。")
        if not isinstance(images, list) or not 1 <= len(images) <= 2:
            raise Problem(400, "需要一至两张参考图片。")
        for image in images:
            if not isinstance(image, str) or not image.startswith(("data:image/png;base64,", "data:image/jpeg;base64,")):
                raise Problem(400, "只接收本机选定图片，不接收外部图片链接。")
            try:
                raw = base64.b64decode(image.partition(",")[2], validate=True)
            except ValueError:
                raise Problem(400, "参考图编码无效。")
            if not 1 <= len(raw) <= 4 * 1024 * 1024:
                raise Problem(400, "参考图过大。")
            if not (raw.startswith(b"\x89PNG\r\n\x1a\n") or raw.startswith(b"\xff\xd8\xff")):
                raise Problem(400, "参考图必须为 PNG 或 JPEG。")
        digest = hashlib.sha256(json.dumps(payload, sort_keys=True).encode()).hexdigest()
        with self.lock:
            existing = self.db.execute("SELECT * FROM jobs WHERE id=?", (payload["id"],)).fetchone()
            if existing:
                if existing["digest"] != digest:
                    raise Problem(409, "同一任务不能更换创意或参考图。")
                return self.view(existing)
            usage = self.usage()
            if payload.get("modelPreference", "auto") == "backup":
                candidates = usage[1:]
            elif payload.get("modelPreference", "auto") == "auto":
                candidates = usage
            else:
                raise Problem(400, "未知模型选择。")
            model = next((item["model"] for item in candidates if item["remaining"] > 0), None)
            if model is None:
                raise Problem(409, "本机配置的调用额度已用完；检查控制台和剩余额度后再调整。")
            if self.db.execute("SELECT COUNT(*) FROM jobs WHERE status IN ('queued','running')").fetchone()[0] >= 30:
                raise Problem(429, "队列已满，请等待已有任务完成。")
            self.db.execute("INSERT INTO jobs(id,digest,owner,model,status,payload,created) VALUES(?,?,?,?,?,?,?)",
                            (payload["id"], digest, payload["owner"], model, "queued",
                             json.dumps(payload), time.time()))
            self.db.commit()
            self.pool.submit(self.run, payload["id"])
            return self.get(payload["id"])

    @staticmethod
    def view(row):
        return {key: row[key] for key in ("id", "owner", "model", "status", "message")}

    def get(self, job_id):
        with self.lock:
            row = self.db.execute("SELECT * FROM jobs WHERE id=?", (job_id,)).fetchone()
            if not row:
                raise Problem(404, "未找到任务；可以用相同任务编号恢复提交。")
            return self.view(row)

    def image(self, job_id):
        with self.lock:
            row = self.db.execute("SELECT result FROM jobs WHERE id=? AND status='succeeded'", (job_id,)).fetchone()
            if not row or not row[0]:
                raise Problem(404, "图片尚未完成或已删除。")
            return row[0]

    def run(self, job_id):
        with self.lock:
            row = self.db.execute("SELECT * FROM jobs WHERE id=?", (job_id,)).fetchone()
            if not row or row["status"] != "queued":
                return
            self.db.execute("UPDATE jobs SET status='running' WHERE id=?", (job_id,))
            self.db.commit()
            payload = json.loads(row["payload"])
        try:
            result = self.gateway(row["model"], payload)
            status, message = "succeeded", ""
        except Problem as error:
            result, status, message = None, "failed", error.message
        except Exception:
            # A transport/parse error can happen after a successful paid call.
            result, status, message = None, "unknown", "连接中断，无法确认方舟是否已生成；先检查控制台，不会自动重发。"
        with self.lock:
            self.db.execute("UPDATE jobs SET status=?,message=?,result=?,payload=NULL WHERE id=?",
                            (status, message, result, job_id))
            self.db.commit()

    def close(self):
        self.pool.shutdown(wait=True)
        self.db.close()


def http_server(jobs, port=8787):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass  # Do not log photo data, prompts, tokens, or URLs.

        def send_data(self, status, body, mime="application/json"):
            if not isinstance(body, bytes):
                body = json.dumps(body, ensure_ascii=False).encode()
            self.send_response(status)
            self.send_header("Content-Type", mime)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            try:
                self.wfile.write(body)
            except (BrokenPipeError, ConnectionResetError):
                pass

        def dispatch(self):
            self.connection.settimeout(20)
            supplied = self.headers.get("Authorization", "")
            if not hmac.compare_digest(supplied, "Bearer " + jobs.token):
                raise Problem(401, "设备未配对或凭证已失效，请重新运行 USB 连接脚本。")
            if self.command == "GET" and self.path == "/v1/status":
                return self.send_data(200, {"status": "ready", "models": jobs.usage(),
                                            "quotaNote": "本机提交上限，不是方舟账号实时余额"})
            if self.command == "POST" and self.path == "/v1/jobs":
                try:
                    length = int(self.headers.get("Content-Length", "0"))
                except ValueError:
                    raise Problem(400, "无效请求长度。")
                if length < 1 or length > MAX_BODY:
                    raise Problem(413, "请求过大。")
                try:
                    payload = json.loads(self.rfile.read(length))
                except (ValueError, UnicodeDecodeError):
                    raise Problem(400, "请求格式无效。")
                return self.send_data(202, jobs.submit(payload))
            match = re.fullmatch(r"/v1/jobs/([a-zA-Z0-9-]{1,100})(/image)?", self.path)
            if self.command == "GET" and match:
                if match[2]:
                    data = jobs.image(match[1])
                    mime = "image/png" if data.startswith(b"\x89PNG") else "image/jpeg"
                    return self.send_data(200, data, mime)
                return self.send_data(200, jobs.get(match[1]))
            raise Problem(404, "接口不存在。")

        def handle_request(self):
            try:
                self.dispatch()
            except Problem as error:
                self.send_data(error.status, {"error": error.message})
            except Exception:
                self.send_data(500, {"error": "本机后端异常，任务记录保留；请重新检查连接。"})

        do_GET = handle_request
        do_POST = handle_request

    return ThreadingHTTPServer(("127.0.0.1", port), Handler)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8787)
    args = parser.parse_args()
    os.umask(0o077)
    key, primary, backup, limits = configuration()
    jobs = Jobs(ROOT / ".state", primary, backup, limits, Gateway(key))
    server = http_server(jobs, args.port)
    print(f"小羊生图后端已启动：127.0.0.1:{args.port}（仅本机 / USB）", flush=True)
    print("Key 已载入，不会发送到 APK。按 Ctrl-C 停止。", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
        jobs.close()


if __name__ == "__main__":
    main()
