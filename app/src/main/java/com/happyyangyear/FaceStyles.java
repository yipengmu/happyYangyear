package com.happyyangyear;

import android.graphics.*;
import org.json.JSONObject;

/** Stable style ids shared by live, still and exported portraits. */
final class FaceStyles {
  static final String CLASSIC = "classic", EARS = "ears", CURLS = "curls", HOOD = "hood";
  static final String[] IDS = {EARS, CURLS, HOOD, CLASSIC};
  static final String[] NAMES = {"萌萌山羊角", "霸气盘角", "软萌头套", "原版羊脸"};
  private static Bitmap ramDecoration;
  static String normalize(String id) {
    for (String value : IDS) if (value.equals(id)) return value;
    return CLASSIC;
  }
  static String of(JSONObject record) { return normalize(record == null ? "" : record.optString("faceStyle")); }
  static String name(String id) {
    for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return NAMES[i];
    return NAMES[3];
  }
  static JSONObject rig(JSONObject original, JSONObject outfit, String style) {
    // The undressed lamb uses the built-in white artwork and its known face anchors.
    // Unknown imported outfits must still require their own calibration.
    if (original == null && outfit == null) original = StageView.sampleRig();
    if (original == null) return null;
    try {
      // Never mutate the outfit's persisted calibration or another in-flight frame.
      return new JSONObject(original.toString()).put("faceStyle", normalize(style))
          .put("replaceHead", outfit == null || ("sample".equals(outfit.optString("source"))
              || "album_pattern".equals(outfit.optString("source"))));
    } catch (Exception e) { throw new IllegalStateException(e); }
  }

  /** Local coordinates: face is centered on x=0, with its top at 0 and bottom at 1. */
  static void behind(Canvas c, RectF face, String style, Paint p) {
    if (CURLS.equals(style)) {
      Bitmap horns = ramDecoration();
      c.drawBitmap(horns, null, new RectF(face.centerX() - face.width() * 1.35f,
          face.top - face.height() * .40f, face.centerX() + face.width() * 1.35f,
          face.top + face.height() * 1.12f), p);
      return;
    }
    drawBehind(c, face, style, p);
  }

  /** Cache the static textured horns once, instead of paths, gradients and clipping on every frame. */
  static synchronized Bitmap ramDecoration() {
    if (ramDecoration == null) {
      float unit = 384;
      ramDecoration = Bitmap.createBitmap(Math.round(unit * 2.7f), Math.round(unit * 1.52f), Bitmap.Config.ARGB_8888);
      Canvas canvas = new Canvas(ramDecoration);
      drawBehind(canvas, new RectF(unit * 1.35f - unit / 2, unit * .4f,
          unit * 1.35f + unit / 2, unit * 1.4f), CURLS, new Paint(3));
    }
    return ramDecoration;
  }

  private static void drawBehind(Canvas c, RectF face, String style, Paint p) {
    c.save(); c.translate(face.centerX(), face.top); c.scale(face.width(), face.height());
    if (HOOD.equals(style)) {
      p.setColor(0xffe5cdb0); c.drawOval(-.61f, -.12f, .61f, 1.08f, p);
      p.setColor(0xfffff7e8); c.drawOval(-.59f, -.10f, .59f, 1.06f, p);
      for (int i = 0; i < 24; i++) {
        double a = i * Math.PI * 2 / 24;
        float x = (float)Math.cos(a) * .53f, y = .47f + (float)Math.sin(a) * .53f;
        p.setColor(i % 2 == 0 ? 0xfffff9ef : 0xfff5e9d8);
        c.drawOval(x - .105f, y - .075f, x + .105f, y + .075f, p);
      }
    }
    // Ears sit outside the face. No stickers are placed over the child's features.
    for (int side : new int[] {-1, 1}) {
      c.save(); c.scale(side, 1); c.rotate(HOOD.equals(style) ? 10 : -16, .54f, .22f);
      p.setColor(CURLS.equals(style) ? 0xff896346 : 0xffb3977e); c.drawOval(.43f, .11f, .86f, .34f, p);
      p.setColor(0xfffff6e7); c.drawOval(.44f, .10f, .85f, .32f, p);
      p.setColor(CURLS.equals(style) ? 0xffd4ad7c : 0xffedb5b0); c.drawOval(.51f, .16f, .79f, .28f, p);
      c.restore();
    }
    if (CURLS.equals(style)) {
      for (int side : new int[] {-1, 1}) {
        c.save(); c.scale(side, 1); ramHorn(c, p); c.restore();
      }
    } else if (EARS.equals(style)) {
      // Short, swept ivory goat horns are visibly different from the ram's wide curled horns.
      for (int side : new int[] {-1, 1}) {
        c.save(); c.scale(side, 1);
        Path horn = new Path(); horn.moveTo(.25f, .055f);
        horn.cubicTo(.22f, -.10f, .34f, -.31f, .52f, -.34f);
        horn.cubicTo(.46f, -.23f, .42f, -.10f, .47f, .045f); horn.close();
        p.setColor(0xfffffaed); c.drawPath(horn, p);
        p.setColor(0xffbba6a4); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(.012f);
        c.drawPath(horn, p);
        p.setColor(0xffe3c8c7); p.setStrokeWidth(.013f);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(.28f, -.04f, .445f, -.015f, p);
        c.drawLine(.30f, -.12f, .435f, -.085f, p);
        c.drawLine(.35f, -.20f, .45f, -.17f, p);
        p.setStyle(Paint.Style.FILL); c.restore();
      }
      // A small blush bow sits outside the face near one ear.
      p.setColor(0xffe9b3c3);
      c.save(); c.rotate(-12, -.63f, .16f);
      c.drawOval(-.78f, .08f, -.63f, .24f, p);
      c.drawOval(-.64f, .10f, -.49f, .26f, p);
      p.setColor(0xffc98fa3); c.drawCircle(-.635f, .17f, .04f, p);
      c.restore();
    }
    c.restore();
  }

  /** Wide, swept ram horns have a different silhouette from the horn-free wool hood. */
  private static void ramHorn(Canvas c, Paint p) {
    Path horn = new Path();
    horn.moveTo(.35f, .08f);
    horn.cubicTo(.44f, -.22f, .85f, -.35f, 1.08f, -.12f);
    horn.cubicTo(1.30f, .13f, 1.12f, .50f, .88f, .50f);
    horn.cubicTo(.65f, .50f, .59f, .29f, .72f, .18f);
    horn.cubicTo(.88f, .04f, 1.02f, .22f, .90f, .29f);
    horn.cubicTo(.87f, .30f, .84f, .28f, .84f, .25f);
    horn.cubicTo(.74f, .27f, .80f, .42f, .92f, .37f);
    horn.cubicTo(1.11f, .27f, 1.09f, .03f, .90f, -.04f);
    horn.cubicTo(.72f, -.10f, .60f, .05f, .55f, .18f);
    horn.close();
    p.setShader(new LinearGradient(.55f, -.24f, 1.02f, .48f,
        new int[] {0xfff2d497, 0xffbf884a, 0xff795135}, new float[] {0, .48f, 1}, Shader.TileMode.CLAMP));
    c.drawPath(horn, p); p.setShader(null);
    p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.ROUND);
    p.setStrokeWidth(.022f); p.setColor(0xff68472f); c.drawPath(horn, p);
    c.save(); c.clipPath(horn);
    p.setColor(0xff8c5d34); p.setStrokeWidth(.018f);
    for (int i = 0; i < 12; i++) {
      double a = -2.65 + i * .40;
      float x = (float)Math.cos(a), y = (float)Math.sin(a);
      Path ridge = new Path();
      ridge.moveTo(.87f + x * .20f, .12f + y * .13f);
      ridge.quadTo(.87f + x * .30f - y * .025f, .12f + y * .25f + x * .015f,
          .87f + x * .39f, .12f + y * .36f);
      c.drawPath(ridge, p);
    }
    p.setColor(0xffffe6b3); p.setStrokeWidth(.016f);
    Path highlight = new Path(); highlight.moveTo(.49f, -.10f);
    highlight.cubicTo(.68f, -.28f, .96f, -.24f, 1.08f, -.03f); c.drawPath(highlight, p);
    c.restore(); p.setStyle(Paint.Style.FILL);
  }

  static void fringe(Canvas c, RectF face, String style, Paint p) {
    c.save(); c.translate(face.centerX(), face.top); c.scale(face.width(), face.height());
    // A small wool tuft / headband stays above the forehead; the face remains unobscured.
    if (CURLS.equals(style)) {
      p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(.028f); p.setColor(0xffb58c53);
      c.drawArc(new RectF(-.49f, -.04f, .49f, .40f), 195, 150, false, p); p.setStyle(Paint.Style.FILL);
    }
    int tufts = HOOD.equals(style) ? 5 : 3;
    for (int i = 0; i < tufts; i++) {
      float x = (i - (tufts - 1) / 2f) * .105f;
      p.setColor(i % 2 == 0 ? 0xfffffbf2 : 0xfff2e5d2);
      c.drawOval(x - .09f, -.075f - (i % 2) * .025f, x + .09f, .035f, p);
    }
    c.restore();
  }
}
