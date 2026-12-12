package com.happyyangyear;

import android.graphics.*;

/** Quiet, resolution-independent snowy opening, with the centre left for the lamb. */
final class WinterScene {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private int width, height;
  private Shader sky;
  private Bitmap cachedBackground;

  void background(Canvas canvas, int w, int h) {
    if (w <= 0 || h <= 0) return;
    if (cachedBackground == null || cachedBackground.getWidth() != w || cachedBackground.getHeight() != h) {
      if (cachedBackground != null) cachedBackground.recycle();
      cachedBackground = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
      renderBackground(new Canvas(cachedBackground), w, h);
    }
    canvas.drawBitmap(cachedBackground, 0, 0, paint);
  }

  private void renderBackground(Canvas canvas, int w, int h) {
    if (sky == null || width != w || height != h) {
      width = w; height = h;
      sky = new LinearGradient(0, 0, 0, h, 0xffb4ccd9, 0xffe6eff3, Shader.TileMode.CLAMP);
    }
    paint.setShader(sky);
    canvas.drawRect(0, 0, w, h, paint);
    paint.setShader(null);
    // Soft distant drifts and sparse firs stay at the edges of the stage.
    paint.setColor(0xffcddfe6);
    canvas.drawOval(-w * .35f, h * .57f, w * 1.1f, h * 1.25f, paint);
    fir(canvas, w * .08f, h * .68f, h * .32f);
    fir(canvas, w * .92f, h * .73f, h * .4f);
    paint.setColor(0xffedf4f7);
    canvas.drawOval(-w * .2f, h * .76f, w * 1.4f, h * 1.32f, paint);
    paint.setColor(0xfff7fafb);
    canvas.drawOval(-w * .4f, h * .86f, w * 1.1f, h * 1.28f, paint);
    paint.setColor(0xffd4e2e9);
    canvas.drawOval(w * .36f, h * .918f, w * .65f, h * .962f, paint);
    // Subtle paper fibres, fixed in place rather than flickering each frame.
    paint.setColor(0x16ffffff);
    for (int i = 0; i < 650; i++) {
      float x = ((i * 73 + 19) % 997) / 997f * w;
      float y = ((i * 149 + 43) % 991) / 991f * h;
      canvas.drawLine(x, y, x + 1.8f, y + .6f, paint);
    }
  }

  private void fir(Canvas c, float x, float bottom, float size) {
    paint.setColor(0xffa9c4d0);
    for (int i = 0; i < 3; i++) {
      float top = bottom - size + i * size * .2f, half = size * (.19f + i * .055f);
      path.reset(); path.moveTo(x, top);
      path.lineTo(x - half, top + size * .48f);
      path.quadTo(x, top + size * .41f, x + half, top + size * .48f);
      path.close(); c.drawPath(path, paint);
    }
  }

  void flakes(Canvas c, int w, int h, long time) {
    for (int i = 0; i < 40; i++) {
      float phase = (time % 60000) / 60000f;
      float x = (((i * 137 + 29) % 997) / 997f
          + .018f * (float) Math.sin(phase * Math.PI * 2 + i)) * w;
      float y = (((i * 211 + 71) % 991) / 991f + phase * (i % 3 + 1)) % 1f * h;
      paint.setColor(i % 3 == 0 ? 0xddffffff : 0x99ffffff);
      c.drawCircle(x, y, Math.max(1, h * (.002f + i % 3 * .0015f)), paint);
    }
  }
}
