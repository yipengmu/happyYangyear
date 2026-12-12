# 2026-12-11 华为手机启动闪退修复

手机 BRA_AL00 在启动 `MainActivity` 时，`LocalStore` 初始化 `FestiveBackgrounds` 读取背景目录，调用运行时不存在的 `InputStream.readAllBytes()`，导致 `NoSuchMethodError`，主线程退出。

修复：使用 `InputStream.read(byte[])` 循环写入 `ByteArrayOutputStream`，保持原有 UTF-8 JSON 解析与异常处理。未清除用户数据。

验证命令：`python3 tests/android_startup_smoke.py <手机序列号>`。

- 修复前：第一轮冷启动失败，应用 PID 为空、MainActivity 未恢复至前台，崩溃日志指向 `FestiveBackgrounds.java:21`。
- 修复后：APK 构建通过，覆盖安装成功，同一手机连续三轮冷启动通过，每次等待三秒后应用进程仍存在、MainActivity 保持前台。

该检查覆盖本次启动故障，不代表相机与全部创作流程已重新验收。
