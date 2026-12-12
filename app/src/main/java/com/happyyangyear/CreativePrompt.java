package com.happyyangyear;

/** Local prompt preparation preserves the child's words; it does not submit a generation. */
final class CreativePrompt {
  static String from(String words) {
    return "为参考图中的同一只小羊设计新年新衣。小朋友的原话：\n"
        + words
        + "\n完整表达这份创意，允许羊毛颜色与花纹、帽子、围巾、翅膀和其他开放造型，"
        + "不要把立体造型擅自改成羊毛图案。保留可辨认的小羊特征，正面完整构图，"
        + "主要服装与配件清楚可见，方便后续以同一图片驱动表情。"
        + "延续温暖剪纸与绘本纸感，不添加文字、署名、画框或水印；纪念文字之后独立排版。";
  }
}
