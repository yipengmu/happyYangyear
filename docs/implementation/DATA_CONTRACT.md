> 0.9.1 换衣复用头像：进入互动页时，若 `selectedOutfit` 与选定笑脸的 `outfitId` 不同，保留原完成作品，新增一份衣橱副本及选定笑脸记录，使用独立照片 ID、相同不可变源文件路径，并将 `outfitId` 指向新衣。`reusedFromPhoto` 保存源照片 ID；原拍摄日期、镜头方向与样式不变。重复进入不重复创建。删除照片和作品时扫描全部记录引用，只有最后一份引用消失后才删除共享文件。样式缓存升级 `face-v10-goat-horns`。

> 头像样式修订（2026-12-10，0.8.0）：作品新增 `faceStyle` 作为拍摄/实时默认样式，新作品默认 `ears`。照片新增 `faceStyle`，拍摄时快照，可在 Step2 主动修改。枚举为 `ears` / `curls` / `hood` / `classic`；缺失或未知值回退 `classic`，兼容旧照片。修改照片样式同时更新所属作品的重拍偏好，不改其他照片。源照片、新衣和标定保持不变；渲染时复制 rig 并附加临时样式与已知透明角色标志。场景缓存使用包含照片样式的 `face-v9-ram-horns` 键，新请求自动重建。实时不保存逐帧图像。

> 实时换脸修订（2026-12-10，0.7.0）：不新增持久化字段。模式、前后摄像头与重拍作品 ID 只属于 Activity 状态；实时预览不写入 photos。逐帧离线识别恰好一张脸时，以真实面部轮廓与柔边区域绘制局部 FaceLayer，当前服装 rig 决定目标位置；不对真人脸再做卡通嘴眼变形。无脸/多人不返回 FaceLayer，未知 rig 不猜测位置。舞台接管局部位图并在更新、退出或后台时回收，失效相机代次的异步结果直接丢弃。照片仍保留拍摄时 outfitId，front 记录实际使用的镜头方向，镜像合成与照片小窗一致。切模式不改 selectedPhoto；新照片保存成功后才替换。

> 当前本地工作流修订（2026-12-10）：为兼容旧文件，保留 schema=1 与 participants 数组名称，但数组现在承载动态作品记录，允许任意非零长度；新安装只有一份空记录，内部稳定 id 不显示为人员编号。已有选定笑脸的记录视为完成；成功导入下一批图片时追加空白作品并切换 current，重拍只更新原记录 selectedPhoto。照片新增 captureDate（拍摄设备本地 yyyy-MM-dd）与 captureTimezone，日分组优先使用 captureDate；旧照片回退到 createdAt。导入新衣 source=import，name 保留文件名，contentHash 为应用规范化 PNG 的 SHA-256，同作品内去重。generationJobs 只用于已下载结果的离线访问，不提交/轮询旧任务。素材索引 final_portrait_status 改为 external_workflow。

# Android 本地数据与后续 iOS 契约

本轮只实现 Android 原生客户端；下述语义供 Android 验证后制作 iOS 时沿用，不承诺直接复用 Android 视图或 Camera2 代码。

## 活动与版本

`schema: 1` 的本地 JSON 活动包含稳定活动 ID、标题、当前参与者索引和 30 个参与者。参与者以 `001` 至 `030` 编号，不要求真实姓名。活动通过 `AtomicFile` 保存，发生语法损坏时停止加载，不创建空活动覆盖原记录。

每位参与者包含：

| 字段 | 语义 |
| --- | --- |
| `id`, `nickname` | 稳定编号与主持人确认的可选纪念署名 |
| `draft`, `lastTranscript` | 可编辑草稿与最近一次系统语音转写的原话 |
| `ideas[]` | 确认后的版本：独立 ID、原文、最近语音原话快照、准备好的生图描述、时间戳 |
| `creationDate` | 首次确认创意的当地日期，`YYYY-MM-DD`；修订或导出不改变 |
| `creationTimezone`, `creationDateSource` | 记录时区与 `first_confirmed_idea` / `teacher_corrected` 来源 |
| `outfits[]` | 服装版本：稳定 ID、来源 `sample` / `import` / `album_pattern` / `seedream`、图片路径、关联创意版本 ID、时间戳、可选表情标定；AI 作品另存模型与生成任务 ID |
| `selectedOutfit` | 当前主动选定的服装版本 ID，不使用数组位置作为引用 |
| `photos[]` | 原始笑脸：稳定 ID、私有媒体路径、拍摄时的服装 ID、拍摄时间戳 |
| `selectedPhoto` | 主持人明确选定的笑脸 ID；拍完不会自动确认 |
| `selectedPortrait` | 主持人明确确认的纪念照任务 ID；为空表示未确认 |

三张连拍开始时固定参与者与服装 ID。每张照片立即保存；离开相机页、切人或生命周期停止时终止后续拍摄，保留已完成张数。选片与真人融合是不同动作；纪念照生成后另行预览确认，才能计入已完成数量。

相册参考换衣使用 `source: album_pattern`，附加 `referencePath`（私有参考图副本）、`baseAsset`（基础角色）、`repeatPattern` 和 `renderMethod: local_pattern`。选图时固定参与者、创意版本和基础角色；确认后才更新 `selectedOutfit`。取消只清理待确认参考图。删除参与者时同时删除其私有参考图；导出前明确说明包含所选服装的参考图。

精细蒙版版本另记 `maskVersion: 1`。已有扁平作品不自动改写；使用原参考图重新试穿时复制参考图并创建新的独立服装版本。每套基础角色使用与源 PNG 哈希对应的身体蒙版和明暗层，不复用通用身体路径。

Android 13 及以上优先使用系统 Photo Picker；较旧系统调用相册的图片选择入口，没有相册处理器时回退系统文件选择器。只获取被选中图片的访问授权，不申请整库读取权限。参考：[Android Photo Picker 官方文档](https://developer.android.com/training/data-storage/shared/photo-picker)。

## 表情

实时表情使用 `jawOpen`、左右 `mouthSmile` 平均值和左右 `eyeBlink`，值域为 0 至 1。非法值归零，模型检测多人或丢脸时归零。CPU 模型在设备本地运行，最多检测两张脸以识别多人场景；仅恰好一张脸时驱动角色。

服装版本自己的 `rig` 使用归一化 `lx, ly, rx, ry, mx, my` 描述画面左眼、右眼和嘴的位置。没有标定的导入图保持静态，不能改用预置羊来掩盖缺失。`StageView` 对同一张图片的局部网格和嘴部做动画，服装与翅膀保持原图。

UI 的推理耗时 / P95 来自最近最多 120 次单人识别，不包括相机采集、渲染或投屏。它不能代替端到端验收数据。

## 导出与后续纪念卡

当前 ZIP 是“采集素材包”：仅包含已明确选定的原始笑脸、所选服装、活动 JSON 和全部 30 人的 CSV 索引。缺失项仍列在索引中，`final_portrait_status` 固定为 `pending_service`。昵称、创作日期及“我的第一次AI小羊创作”供后续排版使用，不表示已经完成纪念卡。

已确认纪念照可通过独立入口导出 1600 × 2400 JPEG 画框卡和全员索引 ZIP，使用当前署名与创作日期独立排版，改字不重新生成角色。初版为单一红框模板；真人融合质量、更多模板和实际打印安全区仍须样片验证。原始采集素材包继续保留，索引中的 `pending_service` 是历史素材包字段，不用于判断新的纪念照任务状态。

App 声明相机与网络权限；图片导入走系统选择器，导出通过只读内容提供器授权某个 ZIP。系统语音通过外部识别 Activity 请求、优先离线；系统服务可能联网，无法提供时保留手动输入。方舟 Key 不在 APK 或活动 JSON 中；USB 凭证独立保存在 `files/generation-connection.json`，不随活动导出，HTTP 仅允许 `127.0.0.1`。

## USB 生成任务

活动顶层增加 `generationJobs[]`，维持原有 `schema: 1` 兼容。每项包含任务 UUID、`owner`、活动 ID、创意 ID、类型、提示词快照、参考图私有副本路径、拍摄时服装 ID、可选照片 ID、模型选择、模型结果及状态。UI 线程统一保存活动；网络线程只使用独立快照。切人不改变任务输入；生成结束不自动选用新衣或纪念照。AI 新衣没有默认表情标定，须与导入作品一样标定。

手机状态包括 `pending`、`queued`、`running`、`connection_error`、`failed`、`unknown`、`done`。连接中断时保留原 UUID，恢复先查任务，服务器不存在才按相同 UUID 提交；状态未知不自动重发到云端。主动改用 4.0 重试会生成新 UUID，并保留原创意和图片副本。`done` 仅表示图片已保存，不等于主持人已确认。

Mac SQLite 保存幂等摘要、归属、模型、状态与结果；成功或失败后清除输入内容。已开始执行的任务在后端重启后标记 `unknown`，不会自动重发。模型调用次数按数据库中已接受的任务保守累计，默认 50 / 200，无法代表云端实时免费余额。删除手机参与者不删除 Mac 数据库或平台数据，详见 [USB 安全与使用说明](SEEDREAM_USB.md)。
