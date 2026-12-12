## 实时模式与统一看板（2026-12-10，0.9.0-live-only）

- 删除拍照笑脸模式与切换状态，所有实时采样直接融合当前小羊；拍后仍定格确认，重拍成功前保留旧照。
- 三个 Tab 共用品牌区、48dp 标题、22dp 左右边距与 5:6 看板；按互动页所需操作高度统一计算大小。羊脸样式移到看板下方，拍照 / 切镜头并排，其他操作收进“更多”。照片小窗随看板缩放，避免小屏遮住主体。
- 静态预览单独按 1200×1440 重绘，避免正方形图片在 5:6 看板中留白；原有贺卡导出保持原排版。新增预览为可重建缓存。
- `bash scripts/android.sh check` 通过，Lint 0 错误、3 条既有提示；`bash scripts/android.sh verify emulator-5554` 28 项本地设备检查通过。
- `tests/android_live_face_smoke.py` 在 360×640dp 小屏配置完整通过：三页看板边界完全一致、5:6 比例、按钮同排且无需滚动、前后镜头切换、更多返回原照、旧照保留、后台 / 离页相机释放、拍照定格及重开恢复。默认尺寸的看板边界与主要按钮也通过检查。界面测试使用公开 MediaPipe 人像，临时作品与照片清理后恢复原选择，模拟器尺寸已恢复。
- 安装包 `artifacts/happyyangyear-live-unified-debug.apk`（版本码 14），APK v2 签名校验通过；标准安装包同步更新。仅模拟器验证，未更新真机。

## 贺卡布局与背景比例（2026-12-10，0.8.1-card-layout）

- 作品页侧边距改为 14dp，主图按可用宽度保持 5:6 比例；加载完整 1200×1440 预览，避免放大后使用半尺寸缓存。保存为 48dp 主按钮，选片与继续创作并排为 48dp 次要操作，完成后隐藏状态行。
- 背景问题的原因是将 1672×941 横图直接绘制到不同宽高比的目标矩形。工坊舞台与独立合成图共用等比铺满、居中裁切规则，边缘装饰可能被裁切，主体与装饰不做横纵不同比例缩放。源素材保持原样。
- 1200×1440 导出贺卡左下固定两行「我的第一张 / AI羊年贺卡」，附拍摄日期与可选昵称；右下提供浅色圆角寄语背景，不印提示文字。渲染缓存规则更新，旧作品重建衍生图。
- `bash scripts/android.sh check` 通过，Lint 0 错误、3 条既有提示（依赖升级、固定纵屏、方向 API）。`bash scripts/android.sh verify emulator-5554` 26 项通过，包含圆形背景保持比例与寄语区内部无文字的像素检查。背景回归在修复前明确失败，圆形被拉为约 224×399；修复后通过。
- 最终安装包上的 `python3 tests/android_face_frame_smoke.py emulator-5554 /tmp/yang-card-public-portrait.jpg` 通过：5:6 预览、并排次要操作、完成后无说明行、合成与缩略图、分享 JPEG 与预览文件逐字节一致、重开选片及继续创作跳转。样本为 [MediaPipe 官方公开示例人像](https://storage.googleapis.com/mediapipe-assets/portrait.jpg)，未复制模拟器内私人脸部缓存。测试临时作品清理并恢复原选择。最终页面与导出图为 `artifacts/card-layout-step3.png`、`artifacts/card-layout-export.jpg`。
- APK v2 签名校验通过，版本码 12；安装包为 `artifacts/happyyangyear-card-layout-debug.apk`，标准交付路径 `artifacts/happyyangyear-android-debug.apk` 同步更新。仅安装模拟器，未更新华为真机。

## 换衣首页精简（2026-12-10，0.5.1）

移除首页创意文本框、语音输入、保存/复制描述、生图说明、独立文件夹导入及额外拍照跳转。页面只有“相册选花纹”和“挑一件新衣”两个操作；本地文件夹与多选导入在“挑一件新衣”菜单内，拍照从底部导航进入。构建与 Android lint 通过。旧草稿、作品数据不删除。

## 本地导入与连续作品（2026-12-10）

当前版本 `0.5.0-local-import`。`bash scripts/android.sh check` 已通过（lint 无错误）；模拟器设备端 LocalVerification 20 项检查通过，包含：单份初始草稿、完成作品后导入新增、未完成作品复用、35 份作品重启恢复、拍摄日期优先、图片批量复制与损坏文件跳过、原图保留、内容哈希一致、回滚文件清理、APK 无 INTERNET 权限，以及原有本地数据和离线表情模型检查。

最终 APK 的完整模拟器流程已通过（取消导入、系统文件夹导入、损坏/重复处理、选衣、相机拍摄、日分组、下一份自动创建、旧作品保留、重启恢复）；华为 BRA-AL00 已覆盖安装成功，实机首页确认本地文件夹导入入口与无人员编号，既有草稿仍保留。

完整文件夹流程可运行 `python3 tests/android_import_smoke.py emulator-5554`，仅允许模拟器。该脚本保留已有记录，使用明确命名的 YangImportSmoke 本地文件夹，覆盖取消导入、系统文件夹授权、重复图片、损坏图片、明确选衣、相机拍摄、日期分组、下一批自动新增、旧作品保持和重启恢复。旧 `android_generation_smoke.py` 仅适用于历史在线版本，当前 App 不提供其生成入口。

# Android 本地验证记录

日期：2026-12-09。范围：Android 本地验证版；运行时换衣生成、真人融合、最终画框纪念卡和 iOS 未进入本轮交付。

## 构建与检查

- JDK 17、Gradle 8.9、Android Gradle Plugin 8.7.3、compile / target SDK 35、min SDK 26。
- `:app:assembleDebug`、`:app:assembleDebugAndroidTest`、`:app:lintDebug` 通过。
- Lint：0 个错误；1 个依赖升级提示，MediaPipe 固定在本轮已实测的 `0.10.32`，未因版本提示盲目跨主版本升级。
- 交付 APK 的 v2 签名校验通过；已安装并启动到 API 37 模拟器，未观察到 AndroidRuntime 崩溃日志。
- Gradle Wrapper 固定官方 SHA-256，完整模型与 4 张美术素材已经放进 App，首次构建下载依赖后支持离线构建。
- APK：`artifacts/happyyangyear-android-debug.apk`，约 36 MiB，调试签名，仅用于安装验证。

## 设备侧自动检查

在已有 Pixel 10、ARM64、16KB 页面模拟器上运行 `LocalVerification`，10 项检查通过：

1. 建立 30 位参与者记录。
2. 首次确认后的创作日期不随新创意版本变化。
3. 老师修正的日期保持不变，画画描述保留原话。
4. 切换参与者与重开后，开放创意与归属仍正确。
5. 照片关联拍摄时的服装，切人不串图。
6. 舞台通过稳定 ID 解析选定服装图片。
7. 拒绝媒体路径越界。
8. 非法表情系数被限制到合法范围，丢脸可复位。
9. 损坏活动数据不会被静默替换成空活动。
10. 实际加载打包的 MediaPipe CPU 模型并完成无脸图像推理，无需网络或 Google Play Services。

测试使用独立临时目录，不删除或覆盖正常活动记录。复现：`./scripts/android.sh verify emulator-5554`。

## 页面与本地流程

`tests/android_ui_smoke.py` 限制只能操作模拟器，不清空活动数据；会保留明确的排练记录。验证内容包括：白毛开场、录入并确认创意、选择带翅膀的新衣、滑杆排练、同一服装的横屏舞台、重开恢复、模拟摄像头拍摄和选片、ZIP 素材导出。

已检查真实截图：

- `artifacts/android-workshop.png`：未选衣服时是白毛、轻微失落的小羊。
- `artifacts/android-interaction.png`：星星与翅膀在表情排练时保留。
- `artifacts/android-stage.png`：同一件衣服进入横屏舞台，舞台操作条自动隐藏。
- `artifacts/android-photo-review.png`：原生拍摄后的选片界面。
- `artifacts/android-album.png`：已采集人数与待融合纪念照分别统计。

导出的 `artifacts/emulator-materials.zip` 为模拟摄像头的排练素材，未使用真人儿童照片。已检查 ZIP 完整性、实际 JPEG、所选服装、活动 JSON 与 30 人 CSV 索引。未完成者仍有记录；最终纪念照状态保持 `pending_service`。

## 必须在华为与现场完成的检查

- 设备系统是否支持 Android APK，USB 调试与安装授权是否正常。
- 系统语音输入是否可用，中文转写是否准确；没有服务时手输仍可完成。已确认模拟器能解析系统语音 Activity，但未用真实语音验收中文转写，不能视为语音效果已通过。
- 前后摄像头方向、清晰度、对焦、取景距离，以及主动开启的三张连拍是否连续可靠。
- 实际单人张嘴、微笑、眨眼是否稳定；多人入镜不误驱动，离开取景后复位。
- 连续 10 分钟运行后的温度、帧率和稳定性。
- 手机系统投屏到现场电视的连接、画面比例与端到端延迟，断开恢复不丢记录。
- 多组自由造型图片的表情标定质量，耳朵、帽子、围巾、翅膀等是否完整。

推理界面的 P95 仅包含本地模型推理，未测量完整投屏链路，不能宣称达到需求中建议的 250ms。以上硬件效果仍需真机验收；本次相册兼容入口的核验见下方。

## 相册参考换衣专项

版本 `0.2.0-local` 增加普通照片 / 花纹参考入口，本地试穿与完整角色图片导入分开。Android 13 及以上使用系统 Photo Picker，较旧系统优先调用系统相册；只访问用户选中的图片，不读取整库。

华为连接设备只读检查：Android API 31；图片选择 Intent 可解析到华为相册 `ThirdSelectSlotAlbumActivity`。没有读取真机照片、没有替用户安装或更新真机 App；实际选图操作仍以真机验收为准。

相册专项自动化已通过：取消不换衣、待确认参考图清理、重复 / 整图试穿切换、确认后建立独立新衣版本、原有照片与创作日期不变、其他参与者不受影响、互动沿用同一版本及重开恢复。源码：`tests/android_album_smoke.py`。设备侧检查扩展至 12 项并全部通过，其中新增像素级检查验证只改变身体图案、保留脸与透明轮廓，并保持原始参考图与角色图不被修改。

新版 APK 的 v2 签名校验通过。截图：`artifacts/android-album-pattern-preview.png`、`artifacts/android-album-pattern-interaction.png`。本地数据格式保持兼容，升级不清空原有活动记录。

## 2026-12-10 本地试穿边缘专项

版本 `0.3.1-edge-masks` 使用逐素材身体蒙版与明暗层，源自 SVG 部位指南、原图透明度和材质区域。构建与 Lint 通过，保留 1 条既有 MediaPipe 升级提示；APK 签名校验通过。

先在旧渲染器执行 `(335,990)` 身体侧边回归，检查明确失败；新渲染器通过同一检查。最终 13 项设备侧检查通过，包含三套基础素材的源图哈希、脸、双手、脚与蓝衣翅膀保护。实际 Android 渲染图保存为 `artifacts/mask-preview-white.png`、`mask-preview-red.png`、`mask-preview-blue.png`，已逐张检查。

已有相册作品通过“用原参考图重新试穿”生成新版本，旧扁平作品不自动覆盖。专项脚本 `tests/android_mask_smoke.py` 已通过：原参考图重用、新旧版本保留、照片不变、互动展示与重开恢复。蒙版设计与再生成步骤见 [边缘方案](OUTFIT_MASKS.md)。

当前没有替用户更新华为手机；实际投屏和手机视觉效果仍需装新版复核。本轮不改动后续接入的生成服务。

## 后续完整产品验收

选定运行时服务后，继续验证真实开放换衣、本人辨识度、新衣保留、任务耗时 / 成本、纪念卡准确排字和实际试印。当前素材包不作为最终印刷照片；当前的 2D 嘴眼驱动也不等同于真人脸融合。


## 2026-12-10 移动端精简（0.4.0-mobile）

当前页面以此节与 SPEC v0.8 为准，前文横屏、排练滑杆和版本按钮的截图是历史记录。

- 删除横屏舞台、投屏开关、排练滑杆、USB/额度检查、模型与耗时说明；固定 portrait。Android lint 为 0 错误、3 警告：既有依赖升级提示与两项固定方向提示，后者符合本次仅纵屏的明确要求。
- 保存想法并入生成操作，内部版本与稳定归属继续保留；选定新衣后不重复展示生成预览。
- 相机默认前置，获得权限后进入拍照页自动开启，拍照确认后跳转作品页。
- 作品页显示真实图片及已有作品；纪念照分享单张带画框 JPEG。系统分享面板已显示真实导出预览。
- `bash scripts/android.sh check` 通过；`bash scripts/android.sh verify emulator-5554` 14 项原生检查通过，新增 ContentProvider 的 JPEG MIME 与实际文件读取检查。
- 自动化生成使用本地 MOCK 图片，不调用付费模型、不代表真实人脸融合质量验收。华为真机的前置取景、JPEG 方向及授权流程需装机复核。
- 新版安装包：`artifacts/happyyangyear-android-debug.apk`；截图为 `artifacts/mobile-workshop.png`、`mobile-camera.png`、`mobile-album.png`。

完整模拟服务回归已通过：一次操作保存想法并生成、显式选衣、后台任务保持归属、前置拍摄与选片、双参考图纪念照任务、确认后单张画框 JPEG 分享，以及其他参与者数据不变。运行命令：`/usr/bin/python3 tests/android_generation_smoke.py emulator-5554`。

纵屏专项 `tests/android_ui_smoke.py` 已通过：系统请求旋转后界面仍为 portrait；选衣后自动前置取景、单拍选片、自动跳转作品页、退出重开服装和照片恢复。

## 2026-12-10 本机人脸合成与数字相框（0.6.0-face-frame）

按本轮确认采用离线真人脸部裁剪融合，保留真人五官比例；没有接入在线重绘。`FacePortraitRenderer` 使用打包的 MediaPipe IMAGE 模式识别单人脸，校正 EXIF 和前置镜像后对齐，脸部轮廓与柔边蒙版保护羊角、羊毛、服装及透明外轮廓。无脸、多人脸、未定位的导入造型不输出假成品。导入造型通过眼嘴三点对齐；照片按自己的 `outfitId` 使用拍照时的新衣。

Step2 显示干净合成图及独立照片小窗，换照片提示仅属于交互层。Step3 主图与缩略图使用独立绘制的数字相框，分享 1200×1440 JPEG；不截图整个 View，不包含照片小窗与换照片提示。原始照片、旧版作品仍保留；衍生图缓存可重建，删除照片或作品时清理合成缓存。

验证结果：

- `bash scripts/android.sh check` 通过；Lint 0 错误，4 条提示为依赖升级、两项既有纵屏提示与新衣橱的字符串拼接提示。
- `bash scripts/android.sh verify emulator-5554` 22 项通过；增加拍照服装归属、脸部像素替换、羊身及源图保护、独立相框输出、未定位造型拒绝检查。
- 使用本轮用户截图中裁剪的单人照片执行可选 `faceFixture` 原生验证，23 项通过，覆盖实际人脸检测与无脸拒绝路径。个人照片只临时放入模拟器缓存，未作为测试素材加入源码。
- `tests/android_face_frame_smoke.py` 验证 Step2 合成成功与换照片提示、Step3 无提示及照片小窗、相框分享文件与预览缓存逐字节一致、重开恢复与重新选片返回 Step2；临时作品与选择在脚本结束时清理、恢复。
- 已检查真实截图 `artifacts/face-frame-step2.png`、`face-frame-step3.png`，分享图为 `artifacts/face-frame-export.jpg`。发现较宽屏幕的底层舞台边缘重复后，已将 Step2 舞台统一为正方形，并在合成图就绪后隐藏底层舞台。

交付包：`artifacts/happyyangyear-face-frame-debug.apk`。本轮在模拟器验证，没有更新华为真机；目标手机的拍摄清晰度、长时间运行及任意自由造型的融合视觉仍需实际使用确认。


## 2026-12-10 前置摄像头实时换脸（0.7.0-live-face）

Step2 增加“拍照笑脸 / 实时变小羊”，实时入口默认前置，可切换镜头；已有照片在新拍照成功前保持选定。静态和实时共用脸部轮廓、对齐及柔边融合；实时仅绘制最大 256px 的局部脸层，羊身保持原图。识别与融合在工作线程执行，每 100ms 尝试采样，忙碌时丢帧而不积压；超过 800ms 的结果及旧相机代次回调丢弃。无脸或识别到多人时移除人脸；后台、离页与切镜头立即清掉脸层并释放旧相机。

验证中发现 VIDEO 模式在单人到双人样本切换时沿用单脸结果，独立双人首帧正常。最终使用 IMAGE 模式对每个采样帧重新检测，连续单人→双人→无脸通过。该测试用于检测状态变化，不能代替真实多人场景的识别准确率评估。静态 MPImage 使用独立副本，避免 close 回收调用方的原始照片。

- `bash scripts/android.sh check` 通过，Lint 0 错误、3 条既有提示（依赖升级与两项纵屏提示）。
- 原生 LocalVerification 使用已有验证截图的小窗单人脸临时样本，25 项通过：重复实时帧、局部位图尺寸、脸部像素变化、羊角/羊耳/羊身/脚/透明轮廓保护、舞台绘制与图层回收、禁止卡通嘴覆盖真人、未知标定、多脸及丢脸退出，并保留原有持久化/服装归属/离线模型/分享检查。
- `tests/android_face_frame_smoke.py` 通过：Step2 合成、Step3 干净数字相框及缩略图、JPEG 分享与缓存逐字节一致、重开与重新选片。
- `tests/android_live_face_smoke.py` 验证模式切换、前置默认与后置切换、旧笑脸保留、后台/离页释放相机、拍照定格、拍摄方向及服装归属、重开恢复。测试只操作模拟器，临时作品与照片清理并恢复原选择。
- APK v2 签名校验通过，版本码 9，仅相机权限，无联网权限。安装包：`artifacts/happyyangyear-live-face-debug.apk`。

效果记录：`artifacts/live-face-render-verification.png` 是实际检测样本后通过 StageView 绘制的单帧，来源为已有测试截图，不是手机实时摄像头截图；`artifacts/live-face-step2-camera.png` 为模拟器相机入口，模拟器图案不是真人人脸；`artifacts/live-face-step2-photo.png` 为拍照模式。没有更新华为真机，真实前置镜像、活动现场多人/遮挡、持续运行温升、帧率及电视端到端延迟仍待真机体验。


## 2026-12-10 完整额头、眉毛与下巴（0.7.1-full-face）

原先按眼距放大人脸后用较矮的羊脸蒙版裁切，导致额头和下巴缺失。现在先校正人脸倾斜，读取完整面部轮廓，再以 48×48 局部网格逐行适配到羊脸；尽量保持中间五官比例，外围脸颊填满脸部，两侧额头上沿提高并避让中间羊毛刘海。完整人脸 extrema 留在柔边蒙版内，源轮廓超出取景则提示完整入镜。源轮廓裁剪继续排除背景与头发，静态和实时共用处理；缓存规则升级为 face-v6-full-face，以重建旧合成结果。没有新增持久化字段。

- `bash scripts/android.sh check` 通过；Lint 0 错误、3 条既有提示。
- 使用完整人像执行 LocalVerification，26 项通过。新增高透明度色带检查分别确认额头、眉毛与下巴在静态及 256px 实时图层中可见；新增缺少下巴的输入拒绝、中央羊毛刘海像素保持检查。其他羊身保护、模型识别、单/多/无脸与回收测试均通过。
- 预览：`artifacts/full-face-render-verification.png`，实际通过 StageView 绘制。测试人像来自 [MediaPipe 示例公开素材](https://storage.googleapis.com/mediapipe-assets/portrait.jpg)，[官方示例引用](https://codepen.io/mediapipe-preview/pen/OJBVQJm)；不是用户相机现场截图，也没有添加到源码测试素材。
- `tests/android_face_frame_smoke.py` 通过，覆盖新版静态合成、数字相框、分享文件一致性、重开及重新选片；临时作品与测试照片已清理。APK v2 签名通过。
- 新 APK：`artifacts/happyyangyear-full-face-debug.apk`，版本码 10。尚未更新华为真机。
