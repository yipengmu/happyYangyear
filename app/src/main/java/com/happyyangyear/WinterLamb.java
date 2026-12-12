package com.happyyangyear;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

/** Snow rests on wool landmarks of sheep-white.png, in the same local space as its mesh. */
final class WinterLamb {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path cap = new Path();
  // x, surface y, half-width, depth. Keep the face, eyes and horns clear.
  private static final float[][] PATCHES = {
      {.387f, .057f, .033f, .009f}, {.446f, .035f, .040f, .012f},
      {.510f, .014f, .044f, .014f}, {.565f, .035f, .032f, .010f},
      {.623f, .070f, .028f, .010f},
      {.310f, .468f, .028f, .008f}, {.687f, .466f, .029f, .009f},
      {.262f, .548f, .026f, .008f}, {.741f, .545f, .027f, .008f},
      {.346f, .620f, .025f, .007f}, {.624f, .655f, .029f, .008f}
  };
  private final float[] releaseX = new float[PATCHES.length];
  private final float[] releaseY = new float[PATCHES.length];
  private float previousBurst = -1;

  void draw(Canvas c, float w, float h, WinterBehavior pose) {
    for (int i = 0; i < PATCHES.length; i++) {
      float[] p = PATCHES[i];
      float amount = WinterBehavior.smooth((pose.snow - (i % 4) * .045f) / .75f);
      if (amount < .01f) continue;
      float x = p[0] + pose.offsetX(p[0], p[1]);
      float y = p[1] + pose.offsetY(p[0], p[1]);
      float half = p[2] * (.38f + amount * .62f) * w;
      float depth = p[3] * amount * h;
      x *= w; y *= h;
      // A scalloped cap with a thin blue underside, rather than a flat white sticker.
      cap.reset(); cap.moveTo(x - half, y + depth * .18f);
      cap.cubicTo(x - half, y - depth * .5f, x - half * .68f, y - depth, x - half * .32f, y - depth * .7f);
      cap.cubicTo(x - half * .1f, y - depth * 1.35f, x + half * .4f, y - depth * 1.15f, x + half * .55f, y - depth * .6f);
      cap.quadTo(x + half, y - depth * .65f, x + half, y + depth * .15f);
      cap.quadTo(x, y + depth * .65f, x - half, y + depth * .18f);
      paint.setColor(0xaac3d8e2); c.drawPath(cap, paint);
      c.save(); c.translate(0, -Math.max(.5f, depth * .18f));
      paint.setColor(0xf5f8fcff); c.drawPath(cap, paint); c.restore();
    }
    drawShed(c, w, h, pose);
    // A tiny condensation puff only accompanies the sneeze, and dissipates quickly.
    if (pose.sneezeMistAge >= 0) {
      float progress = pose.sneezeMistAge / .85f;
      float x = (.50f + pose.offsetX(.5f, .35f)) * w;
      float y = (.36f + pose.offsetY(.5f, .35f) + progress * .045f) * h;
      paint.setColor(Color.argb((int) (85 * (1 - progress) * WinterBehavior.smooth(progress / .12f)), 250, 253, 255));
      for (int i = 0; i < 5; i++) {
        float spread = (.008f + progress * .024f) * (i - 2);
        c.drawCircle(x + spread * w, y + Math.abs(i - 2) * h * .004f,
            w * (.007f + progress * .009f), paint);
      }
    }
  }

  private void drawShed(Canvas c, float w, float h, WinterBehavior pose) {
    float age = pose.burstAge;
    if (age < 0) { previousBurst = -1; return; }
    if (previousBurst < 0 || age < previousBurst) {
      for (int i = 0; i < PATCHES.length; i++) {
        float[] p = PATCHES[i];
        releaseX[i] = p[0] + pose.offsetX(p[0], p[1]);
        releaseY[i] = p[1] + pose.offsetY(p[0], p[1]);
      }
    }
    previousBurst = age;
    float fade = 1 - WinterBehavior.smooth((age - .6f) / .9f);
    paint.setColor(Color.argb((int) (230 * fade), 249, 253, 255));
    for (int i = 0; i < PATCHES.length * 4; i++) {
      int anchor = i / 4;
      float direction = i % 2 == 0 ? -1 : 1;
      float vx = direction * (.06f + (i * 17 % 11) * .012f);
      float vy = -.06f - (i * 7 % 9) * .009f;
      float x = releaseX[anchor] + vx * age;
      float y = releaseY[anchor] + vy * age + .18f * age * age;
      float size = w * (.0018f + (i % 3) * .0013f) * pose.shedAmount();
      c.drawOval(x * w - size * 1.4f, y * h - size, x * w + size * 1.4f, y * h + size, paint);
    }
  }
}
