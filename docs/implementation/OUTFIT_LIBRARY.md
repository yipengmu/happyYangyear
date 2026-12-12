# 图片新衣模板库 · 2026-12-10

首页“挑一件新衣”直接打开衣橱，以完整小羊的双列缩略图展示穿衣效果。大屏使用三列。主题模板与本作品已保存新衣分别切换；图片卡片显示名称、主题和“正在穿”标记，底部提供文件夹导入及本地多选。点图先看完整预览，再点击“就穿这件新衣”提交，取消与返回不修改数据。

模板是打包在 APK 中的离线素材，目录为 `app/src/main/assets/art/outfits/`，`catalog.json` 维护稳定 id、名称、主题、图片路径、独立五官坐标。六套儿童主题排在原有红梅新衣、星星翅膀之前，总计八套。

| 文件 | 名称 | 主要识别元素 |
| --- | --- | --- |
| dino.png | 小恐龙探险家 | 绿色外套、恐龙贴布、橙色口袋与圆钝背刺 |
| space.png | 星际小宇航员 | 米白蓝色宇航服、火箭与行星 |
| truck.png | 工程车小队长 | 黄色外套、挖掘机、蓝色口袋 |
| ocean.png | 海洋小水手 | 青绿色水手服、鲸鱼与珊瑚 |
| rainbow.png | 彩虹糖果屋 | 彩虹条纹、云朵口袋、太阳胸章 |
| hero.png | 勇气小超人 | 蓝衣、金色星章、红披风 |

六张均由当前对话内置 `image_gen` 生成，以 `art/sheep-red.png` 为编辑参考，原生 RGBA 透明背景，1199 × 1312。ChatCut 仅进行了项目准备与报价，因套餐不包含生图权限而没有提交；用户随后明确选择改用对话内置工具。没有向运行时 App 接入生图服务。

## 生成提示词

每张独立调用内置工具，`transparent_background: true`，参考均为仓库原有 `sheep-red.png`。实际提示采用以下共同约束和对应主题要求；措辞按主题轻微变化，完整执行词保留在本次对话工具调用中。

```text
Use case: precise-object-edit. Production transparent PNG character for 小羊新衣 children's dress-up app. Change ONLY the reference lamb's red jacket into [theme outfit]. Preserve exact SAME lamb identity, original head, cream paper wool, horns, ears, eye and mouth positions, brown hooves, front-facing standing pose, full-body framing, original image dimensions and subject scale. Match artisanal tactile layered paper-cut gouache children's storybook illustration. Entire lamb visible, face completely unobstructed. Original cheerful child-friendly design. Real alpha transparent background. No scenery, no shadow, no lettering, no logo, no licensed characters, no watermark. One single complete lamb already wearing this outfit.
```

各主题的 outfit 要求：

- Dinosaur: soft moss-green little dinosaur adventure jacket with a cute smiling dinosaur patch, cream wool edging, orange pockets, and small rounded dinosaur spikes on shoulders below the ears. No headwear.
- Space: ivory and sky-blue child astronaut jacket with a friendly colorful rocket patch, small planet embroidery and gold cuffs. No helmet.
- Construction: sunshine-yellow construction-team jacket with a large friendly toy excavator embroidery on chest, denim blue pockets, cream wool trim, little toy traffic-cone patch. No helmet or hat.
- Ocean: teal and cream little sailor jacket with a big friendly smiling blue whale patch, tiny coral embroidery, a navy sailor collar below the neck, cream wool cuffs and pearl-like buttons. No hat, no handheld objects.
- Rainbow: soft pastel rainbow-striped cozy jacket, two cloud-shaped pockets and a smiling sunshine badge, cream wool collar and cuffs.
- Hero: cobalt-blue little superhero jacket with a large golden five-pointed star badge on chest, cream wool trim and a short flowing red cape behind shoulders below ears. No mask, no weapons, no hat.

## 数据与渲染

选用模板仍保存为兼容现有渲染/导出流程的 `source: sample`，增加 `templateId`。同一未完成作品再次选择同一模板时复用已有版本，避免重复记录；已有确认笑脸时仅在真正确认新模板后新建作品，原照片与原服装绑定保持不变。保存失败回滚选择及新增作品。

缩略图按需在后台采样解码，GridView 复用卡片，8 MiB 缓存；回填检查图片标识，避免滚动后错图。完整预览确认前检查图片可读。关闭图库或销毁 Activity 后停止缩略图任务。

新增素材的双眼坐标按每张实际深色眼睛区域分别记录，嘴部沿用相同构图中心附近并人工看图核对。打包检查验证实际图片、alpha、独立 rig 和眼睛落点。新素材没有审核过的身体蒙版，因此相册花纹操作使用原有白毛基础造型；不错误复用旧蒙版。若要在这些新衣上继续叠加花纹，应为各图新增并审核专用蒙版。

## 验证

- `scripts/android.sh check`：Android lint、APK 与 instrumentation 编译。
- `scripts/android.sh verify emulator-5554`：本地存储、素材、透明通道、坐标与离线模型检查。
- `python3 tests/android_outfit_library_smoke.py emulator-5554`：实际点选、取消不变、选用保存、已选标记、我的新衣、模板去重、滚动及重启恢复。
- `python3 tests/android_import_smoke.py emulator-5554`：原生系统文件夹导入、损坏/重复文件处理及选图确认。

模拟器截图保存在 `artifacts/outfit-library-*.png`。儿童偏好和华为手机实际触控、投屏效果仍需现场观察，不将这六套主题视为已经验证的偏好结论。

本轮已通过：构建与 lint（0 errors，仅保留 3 条原有依赖/纵屏警告），模拟器 instrumentation 23 项检查，新衣图库完整 UI smoke。
文件夹导入回归已分段续跑通过：取消不创建空作品、重复/损坏统计、缩略图选用确认、拍摄服装归属、日期分组、自动新建下一份作品、旧作品保留和重启恢复。脚本同时修正为支持已有重复测试素材，并使用较慢的滚动定位日期标题。
