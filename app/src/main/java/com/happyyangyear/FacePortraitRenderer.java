package com.happyyangyear;

import android.content.Context;
import android.graphics.*;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker;
import java.io.IOException;
import java.util.List;
import org.json.JSONObject;

/** Offline photo cutout and alignment. All coordinates refer to the upright, preview-mirrored photo. */
final class FacePortraitRenderer implements AutoCloseable {
  private final FaceLandmarker model;

  FacePortraitRenderer(Context context) {
    model = FaceLandmarker.createFromOptions(context,
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
            .setRunningMode(RunningMode.IMAGE).setNumFaces(2).build());
  }

  Bitmap replace(Bitmap artwork, JSONObject rig, Bitmap photo) throws IOException {
    // MPImage.close owns/recycles its bitmap; keep the caller's source photo intact.
    try (MPImage image = new BitmapImageBuilder(photo.copy(Bitmap.Config.ARGB_8888, false)).build()) {
      List<List<NormalizedLandmark>> faces = model.detect(image).faceLandmarks();
      if (faces.size() != 1) throw new IOException(faces.isEmpty()
          ? "没有找到清晰的人脸，请换一张正面笑脸照片" : "照片中有多张人脸，请换一张单人照片");
      try (FaceLayer layer = faceLayer(artwork, rig, photo, faces.get(0), 0)) {
        Bitmap result = Bitmap.createBitmap(artwork.getWidth(), artwork.getHeight(), Bitmap.Config.ARGB_8888);
        layer.drawArtwork(new Canvas(result), artwork, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        return result;
      }
    }
  }

  /** Only this small, owned face patch changes during live preview; the full outfit stays put. */
  static final class FaceLayer implements AutoCloseable {
    final Bitmap bitmap;
    final RectF bounds;
    final float headCutY;
    FaceLayer(Bitmap bitmap, RectF bounds) { this(bitmap, bounds, 0); }
    FaceLayer(Bitmap bitmap, RectF bounds, float headCutY) {
      this.bitmap = bitmap; this.bounds = bounds; this.headCutY = headCutY;
    }
    void drawArtwork(Canvas canvas, Bitmap artwork, Paint paint) {
      canvas.save();
      if (headCutY > 0) canvas.clipRect(0, headCutY, artwork.getWidth(), artwork.getHeight());
      canvas.drawBitmap(artwork, 0, 0, paint); canvas.restore();
      draw(canvas, paint);
    }
    void draw(Canvas canvas, Paint paint) { canvas.drawBitmap(bitmap, null, bounds, paint); }
    @Override public void close() { if (!bitmap.isRecycled()) bitmap.recycle(); }
  }

  static FaceLayer faceLayer(Bitmap artwork, JSONObject rig, Bitmap photo,
      List<NormalizedLandmark> points, int maxSize) throws IOException {
    float[] anchors = new float[6];
    midpoint(points, 33, 133, photo, anchors, 0);
    midpoint(points, 362, 263, photo, anchors, 2);
    midpoint(points, 61, 291, photo, anchors, 4);
    Path contour = new Path();
    int[] oval = {10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397,
        365, 379, 378, 400, 377, 152, 148, 176, 149, 150, 136, 172, 58, 132, 93,
        234, 127, 162, 21, 54, 103, 67, 109};
    for (int i = 0; i < oval.length; i++) {
      NormalizedLandmark point = points.get(oval[i]);
      float x = point.x() * photo.getWidth(), y = point.y() * photo.getHeight();
      if (i == 0) contour.moveTo(x, y); else contour.lineTo(x, y);
    }
    contour.close();
    return faceLayer(artwork, rig, photo, anchors, contour, maxSize);
  }

  private static void midpoint(List<NormalizedLandmark> points, int a, int b,
      Bitmap image, float[] output, int at) {
    output[at] = (points.get(a).x() + points.get(b).x()) * .5f * image.getWidth();
    output[at + 1] = (points.get(a).y() + points.get(b).y()) * .5f * image.getHeight();
  }

  static boolean validRig(JSONObject rig) {
    if (rig == null) return false;
    for (String key : new String[] {"lx", "ly", "rx", "ry", "mx", "my"}) {
      double value = rig.optDouble(key, Double.NaN);
      if (!Double.isFinite(value) || value <= 0 || value >= 1) return false;
    }
    float[] target = target(rig, 1, 1);
    return target[2] - target[0] > .025f
        && target[5] > (target[1] + target[3]) / 2 + .01f;
  }

  private static float[] target(JSONObject rig, float w, float h) {
    float lx = (float) rig.optDouble("lx"), ly = (float) rig.optDouble("ly");
    float rx = (float) rig.optDouble("rx"), ry = (float) rig.optDouble("ry");
    if (lx > rx) { float x = lx, y = ly; lx = rx; ly = ry; rx = x; ry = y; }
    return new float[] {lx * w, ly * h, rx * w, ry * h,
        (float) rig.optDouble("mx") * w, (float) rig.optDouble("my") * h};
  }

  /** Soft face-only mask protects wool, horns, ears, outfit and alpha outside the face. */
  static Bitmap blend(Bitmap artwork, JSONObject rig, Bitmap photo, float[] source) throws IOException {
    try (FaceLayer layer = faceLayer(artwork, rig, photo, source, null, 0)) {
      Bitmap result = Bitmap.createBitmap(artwork.getWidth(), artwork.getHeight(), Bitmap.Config.ARGB_8888);
      layer.drawArtwork(new Canvas(result), artwork, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
      return result;
    }
  }

  static FaceLayer faceLayer(Bitmap artwork, JSONObject rig, Bitmap photo, float[] source,
      Path contour, int maxSize) throws IOException {
    if (!validRig(rig)) throw new IOException("先对齐小羊的眼睛和嘴巴，再合成笑脸");
    float[] dest = target(rig, artwork.getWidth(), artwork.getHeight());
    float distance = (float) Math.hypot(dest[2] - dest[0], dest[3] - dest[1]);
    float cx = (dest[0] + dest[2]) / 2, eyeY = (dest[1] + dest[3]) / 2;
    float eyeSpan = (float) Math.hypot(source[2] - source[0], source[3] - source[1]);
    if (eyeSpan < 5) throw new IOException("人脸角度不适合，请换一张正面照片");
    // First undo camera/head roll, then fit the COMPLETE facial oval. Eye-only alignment
    // magnified the face until the forehead, eyebrows and chin fell outside the sheep mask.
    Matrix upright = new Matrix();
    upright.setRotate((float) -Math.toDegrees(Math.atan2(source[3] - source[1], source[2] - source[0])),
        (source[0] + source[2]) / 2, (source[1] + source[3]) / 2);
    Path uprightContour = new Path();
    RectF sourceFace = new RectF();
    if (contour != null) {
      contour.transform(upright, uprightContour);
      uprightContour.computeBounds(sourceFace, true);
    } else {
      float[] anchors = source.clone();
      upright.mapPoints(anchors);
      float eyeX = (anchors[0] + anchors[2]) / 2, y = (anchors[1] + anchors[3]) / 2;
      sourceFace.set(eyeX - eyeSpan * .95f, y - eyeSpan * .8f,
          eyeX + eyeSpan * .95f, anchors[5] + eyeSpan * .65f);
    }
    if (sourceFace.width() < 5 || sourceFace.height() < 5)
      throw new IOException("请露出完整的额头和下巴，再试一次");
    // Reject a predicted contour outside the captured image instead of drawing a cut-off chin.
    RectF captured = new RectF(0, 0, photo.getWidth(), photo.getHeight());
    RectF visibleFace = new RectF();
    if (contour != null) contour.computeBounds(visibleFace, true);
    else { upright.mapRect(captured); visibleFace.set(sourceFace); }
    if (!captured.contains(visibleFace))
      throw new IOException("请退后一点，露出完整的额头和下巴，再试一次");
    String style = FaceStyles.of(rig);
    if (!FaceStyles.CLASSIC.equals(style))
      return portraitLayer(artwork, rig, photo, upright, sourceFace, dest, style, maxSize);
    float bottom = dest[5] + distance * .40f, top = eyeY - distance * .58f;
    RectF face = new RectF(cx - distance * 1.02f, top, cx + distance * 1.02f, bottom);
    // Inset the extrema into the opaque part of the feather. Fit the full vertical extent,
    // then extend the cheeks to the wider sheep opening without flattening the central features.
    RectF fit = new RectF(face);
    fit.inset(face.width() * .025f, face.height() * .045f);
    // Allocate only the rotated face bounds, capped for live frames. Do not copy a full outfit
    // or repeat model inference for each preview frame.
    Matrix rotation = new Matrix();
    float angle = (float) Math.toDegrees(Math.atan2(dest[3] - dest[1], dest[2] - dest[0]));
    rotation.setRotate(angle, face.centerX(), face.centerY());
    RectF bounds = new RectF();
    rotation.mapRect(bounds, face);
    bounds.set((float) Math.floor(bounds.left), (float) Math.floor(bounds.top),
        (float) Math.ceil(bounds.right), (float) Math.ceil(bounds.bottom));
    float scale = maxSize > 0 ? Math.min(1, maxSize / Math.max(bounds.width(), bounds.height())) : 1;
    int width = Math.max(1, Math.round(bounds.width() * scale));
    int height = Math.max(1, Math.round(bounds.height() * scale));
    Bitmap layer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    Canvas canvas = new Canvas(layer);
    canvas.scale(width / bounds.width(), height / bounds.height());
    canvas.translate(-bounds.left, -bounds.top);
    // Canonicalize only the small detected face, never the full outfit.
    float cropScale = Math.min(1, (maxSize > 0 ? maxSize : 512f)
        / Math.max(sourceFace.width(), sourceFace.height()));
    int cropW = Math.max(1, Math.round(sourceFace.width() * cropScale));
    int cropH = Math.max(1, Math.round(sourceFace.height() * cropScale));
    Bitmap crop = Bitmap.createBitmap(cropW, cropH, Bitmap.Config.ARGB_8888);
    Matrix cropMatrix = new Matrix(upright);
    cropMatrix.postTranslate(-sourceFace.left, -sourceFace.top);
    cropMatrix.postScale(cropW / sourceFace.width(), cropH / sourceFace.height());
    Canvas cropCanvas = new Canvas(crop);
    if (contour != null) {
      Path croppedContour = new Path();
      contour.transform(cropMatrix, croppedContour);
      cropCanvas.clipPath(croppedContour);
    }
    cropCanvas.drawBitmap(photo, cropMatrix, paint);
    canvas.save();
    canvas.rotate(angle, face.centerX(), face.centerY());
    float[] outline = contour == null ? null : uprightContour.approximate(.5f);
    final int columns = 48, rows = 48;
    float[] mesh = new float[(columns + 1) * (rows + 1) * 2];
    int at = 0;
    for (int row = 0; row <= rows; row++) {
      float v = row / (float) rows;
      float sourceY = sourceFace.top + sourceFace.height() * Math.max(.001f, Math.min(.999f, v));
      float left = Float.POSITIVE_INFINITY, right = Float.NEGATIVE_INFINITY;
      if (outline != null) {
        for (int i = 3; i < outline.length; i += 3) {
          float x1 = outline[i - 2], y1 = outline[i - 1], x2 = outline[i + 1], y2 = outline[i + 2];
          if (y1 == y2 || sourceY < Math.min(y1, y2) || sourceY > Math.max(y1, y2)) continue;
          float x = x1 + (x2 - x1) * (sourceY - y1) / (y2 - y1);
          left = Math.min(left, x); right = Math.max(right, x);
        }
      }
      if (!Float.isFinite(left) || !Float.isFinite(right)) { left = sourceFace.left; right = sourceFace.right; }
      float sourceHalf = Math.max(1, (right - left) / 2), sourceCenter = (left + right) / 2;
      float profile = (float) Math.sqrt(Math.max(.0001f, 1 - (v * 2 - 1) * (v * 2 - 1)));
      float targetHalf = fit.width() / 2 * profile;
      float coreScale = Math.min(1, fit.height() / sourceFace.height() * sourceHalf / targetHalf);
      for (int col = 0; col <= columns; col++) {
        float sourceX = sourceFace.left + col / (float) columns * sourceFace.width();
        float u = Math.max(-3, Math.min(3, (sourceX - sourceCenter) / sourceHalf));
        float x = fit.centerX() + targetHalf * (coreScale * u + (1 - coreScale) * u * u * u);
        float nx = (x - fit.centerX()) / (fit.width() / 2);
        mesh[at++] = x;
        // The sheep's central wool fringe dips below its temples. Keep the full human
        // forehead underneath that fringe while filling the higher corners over the old brows.
        mesh[at++] = fit.top + v * fit.height()
            + distance * .14f * (float) Math.exp(-nx * nx / .08f) * (1 - v);
      }
    }
    canvas.drawBitmapMesh(crop, columns, rows, mesh, 0, null, 0, paint);
    canvas.restore();
    crop.recycle();
    // A radial alpha mask feathers inward, never blurring photo pixels into the wool or clothes.
    Bitmap mask = Bitmap.createBitmap(layer.getWidth(), layer.getHeight(), Bitmap.Config.ARGB_8888);
    Canvas maskCanvas = new Canvas(mask);
    maskCanvas.scale(width / bounds.width(), height / bounds.height());
    maskCanvas.translate(-bounds.left, -bounds.top);
    maskCanvas.save();
    maskCanvas.translate(face.centerX(), face.centerY());
    maskCanvas.rotate(angle);
    maskCanvas.scale(face.width() / 2, face.height() / 2);
    Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    maskPaint.setShader(new RadialGradient(0, 0, 1,
        new int[] {Color.WHITE, Color.WHITE, Color.TRANSPARENT}, new float[] {0, .88f, 1}, Shader.TileMode.CLAMP));
    maskCanvas.drawCircle(0, 0, 1, maskPaint);
    maskCanvas.restore();
    paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    canvas.save();
    canvas.setMatrix(new Matrix());
    canvas.drawBitmap(mask, 0, 0, paint);
    canvas.restore();
    // Preserve the original character silhouette as well.
    canvas.drawBitmap(artwork, 0, 0, paint);
    paint.setXfermode(null);
    mask.recycle();
    return new FaceLayer(layer, bounds);
  }

  /** Uniform scaling preserves the person's proportions instead of widening cheeks to a sheep oval. */
  private static FaceLayer portraitLayer(Bitmap artwork, JSONObject rig, Bitmap photo, Matrix upright,
      RectF sourceFace, float[] dest, String style, int maxSize) {
    float d = (float)Math.hypot(dest[2] - dest[0], dest[3] - dest[1]);
    float cx = (dest[0] + dest[2]) / 2, eyeY = (dest[1] + dest[3]) / 2;
    RectF head = new RectF(sourceFace);
    // Include some hair above the detected facial oval, without sampling outside the photograph.
    RectF uprightPhoto = new RectF(0, 0, photo.getWidth(), photo.getHeight());
    upright.mapRect(uprightPhoto);
    head.top = Math.max(uprightPhoto.top, head.top - head.height() * .20f);
    float bottom = eyeY + d * .76f;
    float factor = Math.min(d * 1.94f / head.height(), d * 1.96f / head.width());
    // Reserve space ABOVE the portrait for the large ram horns inside the exported bitmap.
    // Expanding the live patch alone would still cut the horn tips off in a saved character.
    if (FaceStyles.CURLS.equals(style) || FaceStyles.EARS.equals(style))
      factor = Math.min(factor, Math.max(1, bottom - d * .04f)
          / (head.height() * (FaceStyles.EARS.equals(style) ? 1.40f : 1.30f)));
    RectF face = new RectF(cx - head.width() * factor / 2, bottom - head.height() * factor,
        cx + head.width() * factor / 2, bottom);
    float angle = (float)Math.toDegrees(Math.atan2(dest[3] - dest[1], dest[2] - dest[0]));
    float halfWidth = FaceStyles.CURLS.equals(style) ? Math.max(d * 1.85f, face.width() * 1.25f) : d * 1.85f;
    float above = FaceStyles.CURLS.equals(style) ? Math.max(d * .45f, face.height() * .29f)
        : FaceStyles.EARS.equals(style) ? Math.max(d * .45f, face.height() * .38f) : d * .45f;
    RectF local = new RectF(cx - halfWidth, face.top - above, cx + halfWidth, bottom + d * .30f);
    Matrix rotation = new Matrix(); rotation.setRotate(angle, cx, eyeY);
    RectF bounds = new RectF(); rotation.mapRect(bounds, local);
    bounds.set((float)Math.floor(bounds.left), (float)Math.floor(bounds.top),
        (float)Math.ceil(bounds.right), (float)Math.ceil(bounds.bottom));
    float scale = maxSize > 0 ? Math.min(1, maxSize / Math.max(bounds.width(), bounds.height())) : 1;
    Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(bounds.width() * scale)),
        Math.max(1, Math.round(bounds.height() * scale)), Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(bitmap); c.scale(bitmap.getWidth() / bounds.width(), bitmap.getHeight() / bounds.height());
    c.translate(-bounds.left, -bounds.top); c.rotate(angle, cx, eyeY);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    boolean replaceHead = rig.optBoolean("replaceHead");
    // An unknown imported illustration may contain a painted background. Preserve it;
    // only bundled transparent characters have a known head/body boundary.
    if (!replaceHead) {
      p.setColor(0xffffefdb);
      c.drawOval(cx - d * 1.08f, eyeY - d * .68f, cx + d * 1.08f, bottom, p);
    }
    // Wool collar joins the new portrait to the original outfit below the head boundary.
    for (int i = 0; i < 7; i++) {
      float x = cx + (i - 3) * d * .24f;
      float y = bottom + d * (.045f + .045f * (1 - Math.abs(i - 3) / 3f));
      p.setColor(i % 2 == 0 ? 0xfffff6e7 : 0xfff6e9d4);
      c.drawOval(x - d * .22f, y - d * .15f, x + d * .22f, y + d * .15f, p);
    }
    FaceStyles.behind(c, face, style, p);
    p.setColor(0xffe8d5bf);
    RectF rim = new RectF(face); rim.inset(-d * .016f, -d * .016f); c.drawOval(rim, p);
    c.save(); Path headClip = new Path(); headClip.addOval(face, Path.Direction.CW); c.clipPath(headClip);
    Matrix transform = new Matrix(upright);
    transform.postTranslate(-head.left, -head.top); transform.postScale(factor, factor);
    transform.postTranslate(face.left, face.top);
    c.drawBitmap(photo, transform, p); c.restore();
    FaceStyles.fringe(c, face, style, p);
    return new FaceLayer(bitmap, bounds, replaceHead ? bottom - d * .07f : 0);
  }

  static Bitmap scene(Bitmap character, Bitmap backdrop) {
    return scene(character, backdrop, 1200, 1200);
  }

  static Bitmap scene(Bitmap character, Bitmap backdrop, int width, int height) {
    Bitmap result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(result);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    canvas.drawColor(0xfff7f1e5);
    if (backdrop != null) canvas.drawBitmap(backdrop, null, StageView.backgroundBounds(backdrop, width, height), paint);
    canvas.drawBitmap(character, null, StageView.artworkBounds(character, width, height, false), paint);
    return result;
  }

  static Bitmap frame(Bitmap scene, String nickname, String date) {
    Bitmap result = Bitmap.createBitmap(1200, 1440, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(result);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    canvas.drawColor(0xfff7f1e5);
    paint.setColor(0xffa8342b);
    canvas.drawRoundRect(new RectF(12, 12, 1188, 1428), 34, 34, paint);
    paint.setColor(0xffd9b675);
    canvas.drawRoundRect(new RectF(32, 32, 1168, 1408), 23, 23, paint);
    paint.setColor(0xfffff9ed);
    canvas.drawRoundRect(new RectF(42, 42, 1158, 1398), 16, 16, paint);
    paint.setTextAlign(Paint.Align.CENTER);
    paint.setColor(0xffa8342b); paint.setTextSize(26);
    canvas.drawText("2 0 2 7  ·  小 羊 新 衣", 600, 88, paint);
    canvas.drawBitmap(scene, null, new RectF(76, 114, 1124, 1162), paint);
    // Keep the title on the left and reserve an unprinted writing area on the right.
    paint.setColor(0xfff4ead7);
    canvas.drawRoundRect(new RectF(482, 1200, 1124, 1364), 18, 18, paint);
    paint.setTextAlign(Paint.Align.LEFT);
    paint.setColor(0xff382d28); paint.setTextSize(42);
    paint.setTypeface(Typeface.create("serif", Typeface.NORMAL));
    canvas.drawText("我的第一张", 76, 1238, paint);
    canvas.drawText("AI羊年贺卡", 76, 1292, paint);
    paint.setTypeface(Typeface.DEFAULT); paint.setTextSize(26); paint.setColor(0xff807362);
    String owner = android.text.TextUtils.ellipsize(nickname.trim(), new android.text.TextPaint(paint), 350,
        android.text.TextUtils.TruncateAt.END).toString();
    if (!owner.isEmpty()) canvas.drawText(owner, 76, 1328, paint);
    canvas.drawText(date.replace('-', '.'), 76, owner.isEmpty() ? 1342 : 1364, paint);
    return result;
  }

  @Override public void close() { model.close(); }
}
