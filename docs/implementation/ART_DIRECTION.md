# 新年视觉素材与使用约定

## 安装包图标（2026-12-11）

已使用内置 `image_gen`，以 `sheep-red.png` 为角色参考，生成无文字的羊头与红衣领透明素材。奶白羊毛、金色羊角和盘扣延续应用角色，朱红底色 `#AD352C` 单独由 Android 绘制。

- 原始生成图：`artifacts/branding/lamb-logo-source.png`。
- 1024px 方形成品：`artifacts/branding/lamb-logo.png`；圆形预览：`artifacts/branding/lamb-logo-round.png`。
- Manifest 的安装图标与圆形图标均引用 `@mipmap/ic_launcher`，Android 26 及以上使用自适应前景和纯色背景，另附五档密度 PNG。
- 运行 `swift tools/build_launcher_icons.swift` 可以从原图重新打包资源。脚本仅裁去透明边距、缩放和合成背景，不重绘角色；自适应前景主体占画布宽度 60%，为系统裁切留白。

生成提示词核心规格：单个正面微笑小羊头像与小型红色唐装领口、一个金色盘扣；参考既有角色身份与剪纸水粉纸感；奶白圆团羊毛、蜜金弯角、粉色内耳、桃色脸颊；简化轮廓以适配小图标；方形透明画布；无文字、数字、场景、容器或水印。使用内置生图，无 CLI/API 回退。

生成日期：2026-12-09。制作方式：内置 `image_gen`，按 `imagegen` 技能执行；没有调用项目的 OpenAI API，也没有将运行时生图服务接进 App。

## 风格

采用有纸纤维的剪纸与水粉绘本风格：暖米白作底，朱红作主色，暗金点缀，靛蓝作为第二套新衣的辅助色。小羊轮廓圆润，保留纸张的不规则边缘。文字与按钮由原生界面绘制，不烘焙到图片中，便于投屏、无障碍与后续国际化。

素材文件在 `app/src/main/assets/art/`，已真实接入工坊预览、互动角色与横屏舞台；不是仅放在设计稿中的占位图。两套衣服均明确标记“预置样衣”，不被冒充为孩子创意的生成结果。

| 文件 | 用途 | 背景 |
| --- | --- | --- |
| `newyear-stage.png` | 工坊角色预览、横屏舞台；灯笼、梅枝、流动红纸山纹围住留白 | 不透明米白纸面 |
| `sheep-white.png` | 默认开场：只有白毛，略显失落，等待孩子设计新衣 | 原生透明 alpha |
| `sheep-red.png` | 红梅新衣：朱红唐装、盘扣与梅花 | 原生透明 alpha |
| `sheep-blue.png` | 星星翅膀：同一小羊换靛蓝星星唐装与纸质翅膀，验证开放造型连续性 | 原生透明 alpha |

第二套衣服以前一张小羊作为编辑参考，保留角色身份、脸部位置与纸感。嘴眼的准确标定仍以实际素材检查为准，不能仅依赖生成模型的“完全不变”承诺。

白毛版本同样编辑自红衣参考图：去掉服装与配件，恢复全身奶白羊毛、保留比例及五官位置，改为轻微失落的表情。它是故事的初始状态；红衣与翅膀样衣只在主动选择后揭晓。

2026-12-10 开场调整：未选新衣时，`StageView.winterLamb` 在内存中降低浅色羊毛的黄调，保留原始透明度、脸、羊角和蹄子；原始 `sheep-white.png` 与试穿蒙版不改动。`WinterScene` 原生绘制冷蓝天空、远处松树、积雪和缓慢飘雪，按视口尺寸缩放。明确选择新衣后使用原有 `newyear-stage.png`，衣橱预览和已拍作品始终维持新年场景。工坊标题旁的“可怜小羊羔”小标识支持一键恢复白毛雪景：未完成作品只取消当前穿搭，已完成作品完整保留并开启下一份空白创作；重复点击不重复新增空白作品。

## 生成提示词

以下为实际提交的提示词，未使用 CLI/API 回退。星星翅膀与白毛版本均参考红衣小羊进行编辑，保留 alpha。

### 舞台背景

```text
Use case: stylized-concept. Asset type: production background artwork for a native Android Chinese New Year children's creative sheep app, landscape phone stage mirrored to a television. Create one landscape 16:9 artisanal Chinese woodblock and layered rice-paper illustration. Warm ivory handmade paper field occupying the central 75 percent, with extremely subtle visible paper grain. Along only outer edges: a few rich cinnabar-red paper cut plum branches, two small traditional red lanterns near upper corners, sparse muted antique gold flecks, bottom edge a flowing red paper-cut ribbon landscape. Restrained tactile editorial design, warm, joyful and sophisticated, appealing to young children and adults, natural asymmetry and hand-cut irregularities. The entire center is calm empty cream negative space for an animated sheep and live app typography. No text, no numbers, no sheep, no people, no UI, no symbols that resemble text, no watermark. Avoid glossy 3D, gradients, neon, busy confetti, generic AI fantasy rendering. This image itself is the final background, not a photo of a poster or device.
```

### 红梅新衣

```text
Use case: stylized-concept. Asset type: isolated production character artwork, transparent PNG for a native Android Chinese New Year children's creative app named 小羊新衣. A single adorable full-body little lamb standing facing directly forward, rounded fluffy cream wool, small curved honey-colored horns, long soft ears pointing out sideways, gentle black eyes and a tiny simple smiling mouth, warm peach muzzle. Wearing a beautifully crafted cinnabar red Chinese New Year padded tang jacket with cream edging, two antique gold frog fastenings, small restrained plum blossom embroidered details. Short legs with dark brown hooves, arms slightly away from torso, both hands visible. Artisanal layered paper-cut and painted gouache illustration, subtle paper fibers and dry brush edges, handcrafted storybook editorial character, naturally irregular warm shapes, tactile and memorable. Entire lamb including ears horns and feet visible, straight-on symmetrical pose, generous transparent margins all sides. Face occupies upper third and is unobstructed so app can animate subtle mouth and eye expressions without changing outfit. No objects held, no background, no text, no numbers, no watermark, no sticker outline, no floor shadow. Avoid plastic 3D, glossy gradients, clipart look and generic vector emoji.
```

### 星星翅膀

```text
Use case: precise-object-edit. This is a second outfit sample for the SAME native Android creative sheep app. Preserve the exact same little lamb identity, face, facial features, horns, ears, wool, pose, size, framing, transparent background, and handcrafted tactile paper-cut gouache style. Change ONLY the red jacket into a deep muted indigo Chinese New Year tang jacket with warm cream edging, antique gold frog fastenings, and small hand-cut gold five-pointed star embroidery. Add two small artisanal cream and pale gold paper fairy wings extending from behind the shoulders, remaining below the ears. Keep the entire lamb and wings visible and the image dimensions and face position exactly unchanged. No text, no watermark, no floor shadow. It must look like the same character dressed by a child's imaginative wish, not a different lamb.
```

## 表情与连续性

### 白毛开场提示词

```text
Use case: precise-object-edit. Asset type: opening scene character for the SAME 小羊新衣 Chinese New Year Android children's app. Preserve this exact lamb's identity, proportions, ears, horns, pose, framing, facial feature locations, image dimensions and handcrafted layered paper-cut gouache texture. Remove the red jacket and ALL clothing, gold buttons, embroidery and accessories. Its body and arms are now entirely covered in the same natural fluffy white and warm ivory wool as its head, with unchanged dark brown hooves. It has only its plain white wool, waiting for children to design new clothes. Give it a very gently wistful, slightly unhappy expression: tiny downward mouth and subtly concerned eyebrows, still cute and reassuring, never crying. Face unobstructed, looking forward. No red or blue clothing anywhere. Entire character visible, actual transparent background preserved, no text, no watermark, no floor shadow. This is an asset edit, not a new illustration layout; preserve the face anchor positions.
```

每个服装版本保存自己的图片路径及归一化的两眼、嘴巴坐标。`StageView` 始终读取选定版本的图片，对局部网格施加表情系数，并覆盖张嘴内部。衣服与翅膀来自同一图片，不另选一套角色。导入图未标定时只静态展示；三次点击标定后才启用动画。

这是一种用于验证连续性的 2D 方案，不代表已验证任意造型都具有自然表情。侧脸、遮挡、脸部很小或非小羊作品须另做样片；最终真人融合仍待运行时服务选定。

## 离线识别资源

模型：Google MediaPipe Face Landmarker，`float16/1/face_landmarker.task`，原始下载地址：<https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task>。本地路径：`app/src/main/assets/face_landmarker.task`。打包模型和 CPU 推理避免运行时下载，App 不要求 Google Play Services。

实现参考：[Google 官方 Android 示例](https://github.com/google-ai-edge/mediapipe-samples/tree/main/examples/face_landmarker/android)。模型耗时仅显示推理耗时，完整互动效果仍需在华为与实际投屏链路上验收。
