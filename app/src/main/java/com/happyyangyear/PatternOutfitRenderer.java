package com.happyyangyear;

import android.graphics.*;

/** Local pattern preview, not semantic image generation. Face and silhouette are retained. */
final class PatternOutfitRenderer {
  static Bitmap render(Bitmap base, Bitmap reference, boolean repeat, Bitmap mask, Bitmap shade) {
    if (base == null || reference == null || mask == null || shade == null)
      throw new IllegalArgumentException("图片或身体蒙版读取失败，请重新选图");
    if (base.getWidth() != mask.getWidth()
        || base.getHeight() != mask.getHeight()
        || shade.getWidth() != base.getWidth()
        || shade.getHeight() != base.getHeight())
      throw new IllegalArgumentException("身体蒙版与小羊尺寸不匹配");
    Bitmap result = base.copy(Bitmap.Config.ARGB_8888, true);
    Canvas canvas = new Canvas(result);
    float width = base.getWidth(), height = base.getHeight();
    Shader.TileMode mode = repeat ? Shader.TileMode.REPEAT : Shader.TileMode.CLAMP;
    BitmapShader shader = new BitmapShader(reference, mode, mode);
    Matrix matrix = new Matrix();
    float scale =
        repeat
            ? width * .22f / reference.getWidth()
            : Math.max(width * .68f / reference.getWidth(), height * .43f / reference.getHeight());
    matrix.setScale(scale, scale);
    if (repeat) matrix.postTranslate(width * .16f, height * .44f);
    else
      matrix.postTranslate(
          width * .5f - reference.getWidth() * scale / 2,
          height * .655f - reference.getHeight() * scale / 2);
    shader.setLocalMatrix(matrix);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    paint.setShader(shader);
    Bitmap fabric = Bitmap.createBitmap(base.getWidth(), base.getHeight(), Bitmap.Config.ARGB_8888);
    Canvas layer = new Canvas(fabric);
    layer.drawRect(0, 0, width, height, paint);
    paint.setShader(null);
    paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.MULTIPLY));
    layer.drawBitmap(shade, 0, 0, paint);
    paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    layer.drawBitmap(mask, 0, 0, paint);
    // Retain original alpha, including partially transparent paper fibers.
    paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
    canvas.drawBitmap(fabric, 0, 0, paint);
    fabric.recycle();
    return result;
  }

  static Bitmap partAsset(android.content.Context context, String baseAsset, String suffix) {
    String name =
        baseAsset.substring(baseAsset.lastIndexOf('/') + 1).replace(".png", suffix + ".png");
    return StageView.asset(context, "art/masks/" + name);
  }
}
