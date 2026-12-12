package com.happyyangyear;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.io.*;
import org.json.JSONObject;

/** Animates the selected artwork itself. It never substitutes a stock character. */
final class StageView extends View {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private Bitmap backdrop;
  private String backgroundId = FestiveBackgrounds.DEFAULT;
  private Bitmap artwork;
  private FacePortraitRenderer.FaceLayer liveFace;
  final ExpressionState expression = new ExpressionState();
  private JSONObject rig;
  private boolean theatre;
  private boolean winter = true;
  private final WinterScene snow = new WinterScene();
  private final WinterBehavior winterBehavior = new WinterBehavior();
  private final WinterLamb winterLamb = new WinterLamb();
  private boolean winterMotion;
  private String caption = "一起把想象，穿成新衣。";
  private final RectF characterRect = new RectF();
  private final RectF backgroundRect = new RectF();
  private final float[] vertices = new float[(32 + 1) * (40 + 1) * 2];
  private boolean calibrating;
  private int calibrationStep;
  private final float[] anchors = new float[6];

  interface CalibrationListener {
    void done(JSONObject rig);
  }

  private CalibrationListener calibrationListener;

  StageView(Context context) {
    super(context);
    backdrop = FestiveBackgrounds.load(context, backgroundId);
    artwork = winterLamb(context);
    rig = sampleRig();
    setContentDescription("雪地里等待新衣的白毛小羊");
    setLayerType(View.LAYER_TYPE_SOFTWARE, null);
  }

  static Bitmap asset(Context c, String name) {
    try (InputStream in = c.getAssets().open(name)) {
      return BitmapFactory.decodeStream(in);
    } catch (IOException e) {
      return null;
    }
  }

  /** Cool only the light ivory wool; keep the peach face, horns, hooves and alpha. */
  static Bitmap winterLamb(Context context) {
    Bitmap source = asset(context, "art/sheep-white.png");
    if (source == null) return null;
    Bitmap result = source.copy(Bitmap.Config.ARGB_8888, true);
    int[] pixels = new int[result.getWidth() * result.getHeight()];
    result.getPixels(pixels, 0, result.getWidth(), 0, 0, result.getWidth(), result.getHeight());
    for (int i = 0; i < pixels.length; i++) {
      int color = pixels[i], r = Color.red(color), g = Color.green(color), b = Color.blue(color);
      float amount = Math.max(0, Math.min(1, (g - 145) / 40f))
          * Math.max(0, Math.min(1, (65 - (r - g)) / 25f));
      if (Color.alpha(color) == 0 || b < 110 || b > g || g > r) continue;
      pixels[i] = Color.argb(Color.alpha(color), Math.min(255, r + Math.round(5 * amount)),
          Math.min(255, g + Math.round(20 * amount)), Math.min(255, b + Math.round(37 * amount)));
    }
    result.setPixels(pixels, 0, result.getWidth(), 0, 0, result.getWidth(), result.getHeight());
    source.recycle();
    return result;
  }

  void winter(boolean value) {
    winter = value;
    winterBehavior.pause();
    setContentDescription(value ? "雪地里等待新衣的白毛小羊" : "穿着所选新衣的小羊");
    invalidate();
  }

  static JSONObject sampleRig() {
    try {
      return new JSONObject()
          .put("lx", .397)
          .put("ly", .294)
          .put("rx", .605)
          .put("ry", .294)
          .put("mx", .5)
          .put("my", .35);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  void background(String id) {
    if (backgroundId.equals(id)) return;
    Bitmap next = FestiveBackgrounds.load(getContext(), id);
    if (backdrop != null) backdrop.recycle();
    backdrop = next;
    backgroundId = id == null ? FestiveBackgrounds.DEFAULT : id;
    invalidate();
  }

  void artwork(Bitmap bitmap, JSONObject anchors) {
    clearLiveFace();
    winter = false;
    winterBehavior.pause();
    artwork = bitmap;
    rig = anchors;
    expression.reset();
    setContentDescription("穿着所选新衣的小羊");
    invalidate();
  }

  Bitmap portraitArtwork() { return artwork; }
  JSONObject portraitRig() { return calibrating ? null : rig; }

  void portraitRig(JSONObject value) { rig = value; }

  void liveFace(FacePortraitRenderer.FaceLayer layer) {
    clearLiveFace();
    liveFace = layer;
    expression.reset();
    setContentDescription(layer == null
        ? (winter ? "雪地里等待新衣的白毛小羊" : "穿着所选新衣的小羊") : "实时换脸的小羊");
    invalidate();
  }

  void clearLiveFace() {
    if (liveFace != null) { liveFace.close(); liveFace = null; }
    setContentDescription(winter ? "雪地里等待新衣的白毛小羊" : "穿着所选新衣的小羊");
    invalidate();
  }

  @Override protected void onDetachedFromWindow() {
    winterBehavior.pause();
    removeCallbacks(winterFrame);
    clearLiveFace();
    super.onDetachedFromWindow();
  }

  private final Runnable winterFrame = this::invalidate;

  @Override protected void onWindowVisibilityChanged(int visibility) {
    super.onWindowVisibilityChanged(visibility);
    if (winterBehavior != null) winterBehavior.pause();
    if (winterFrame != null) removeCallbacks(winterFrame);
    if (visibility == VISIBLE) invalidate();
  }

  @Override protected void onVisibilityChanged(View changedView, int visibility) {
    super.onVisibilityChanged(changedView, visibility);
    if (winterBehavior != null) winterBehavior.pause();
    if (winterFrame != null) removeCallbacks(winterFrame);
    if (visibility == VISIBLE) invalidate();
  }

  @Override public void onWindowFocusChanged(boolean hasFocus) {
    super.onWindowFocusChanged(hasFocus);
    winterBehavior.pause();
    removeCallbacks(winterFrame);
    if (hasFocus) invalidate();
  }

  void theatre(boolean value) {
    theatre = value;
    invalidate();
  }

  void caption(String value) {
    caption = value;
    invalidate();
  }

  boolean canAnimate() {
    return rig != null;
  }

  void expression(float mouth, float smile, float left, float right) {
    expression.update(mouth, smile, left, right);
    invalidate();
  }

  void neutral() {
    expression.reset();
    invalidate();
  }

  void calibrate(CalibrationListener listener) {
    calibrating = true;
    calibrationStep = 0;
    calibrationListener = listener;
    rig = null;
    invalidate();
  }

  String calibrationHint() {
    return new String[] {"点一下画面左侧眼睛中心", "点一下画面右侧眼睛中心", "点一下嘴巴中心"}[Math.min(2, calibrationStep)];
  }

  @Override
  protected void onDraw(Canvas c) {
    super.onDraw(c);
    int w = getWidth(), h = getHeight();
    c.drawColor(Color.rgb(249, 240, 222));
    if (winter) snow.background(c, w, h);
    else if (backdrop != null) {
      backgroundRect.set(backgroundBounds(backdrop, w, h));
      c.drawBitmap(backdrop, null, backgroundRect, paint);
    }
    boolean wide = theatre && w > h;
    if (artwork == null) return;
    winterMotion = winter && liveFace == null && !calibrating
        && isAttachedToWindow() && isShown() && hasWindowFocus()
        && getWindowVisibility() == VISIBLE && android.animation.ValueAnimator.areAnimatorsEnabled();
    winterBehavior.update(android.os.SystemClock.uptimeMillis(), winterMotion);
    artworkBounds(artwork, w, h, wide, characterRect);
    float artWidth = characterRect.width(), artHeight = characterRect.height();
    c.save();
    c.translate(characterRect.left, characterRect.top);
    c.scale(artWidth / artwork.getWidth(), artHeight / artwork.getHeight());
    drawCharacter(c);
    if (winter && liveFace == null && !calibrating)
      winterLamb.draw(c, artwork.getWidth(), artwork.getHeight(), winterBehavior);
    c.restore();
    if (winter) {
      snow.flakes(c, w, h, (long) (winterBehavior.time() * 1000));
      removeCallbacks(winterFrame);
      if (winterMotion) {
        if (winterBehavior.action != WinterBehavior.Action.IDLE || winterBehavior.burstAge >= 0)
          postOnAnimation(winterFrame);
        else postOnAnimationDelayed(winterFrame, 32);
      }
    }
    if (wide) {
      paint.setColor(Color.rgb(161, 48, 38));
      paint.setTypeface(Typeface.create("serif", Typeface.NORMAL));
      paint.setTextSize(h * .035f);
      c.drawText("小 羊 新 衣  ·  2 0 2 7", w * .14f, h * .29f, paint);
      paint.setTextSize(h * .098f);
      c.drawText("穿上想象，", w * .14f, h * .44f, paint);
      c.drawText("一起大笑。", w * .14f, h * .57f, paint);
      paint.setColor(Color.rgb(111, 90, 67));
      paint.setTextSize(h * .033f);
      c.drawText(caption, w * .14f, h * .69f, paint);
    }
    if (calibrating) {
      paint.setTextSize(16 * getResources().getDisplayMetrics().scaledDensity);
      paint.setColor(Color.rgb(151, 39, 32));
      paint.setTypeface(Typeface.DEFAULT_BOLD);
      c.drawText(calibrationHint(), 16, 30 * getResources().getDisplayMetrics().density, paint);
      for (int i = 0; i < calibrationStep; i++) {
        c.drawCircle(
            characterRect.left + anchors[i * 2] * characterRect.width(),
            characterRect.top + anchors[i * 2 + 1] * characterRect.height(),
            6,
            paint);
      }
    }
  }

  /** Keep the complete plate visible, including lantern tassels, without stretching. */
  static RectF backgroundBounds(Bitmap image, int w, int h) {
    float scale = Math.min((float) w / image.getWidth(), (float) h / image.getHeight());
    float width = image.getWidth() * scale, height = image.getHeight() * scale;
    return new RectF((w - width) / 2, (h - height) / 2, (w + width) / 2, (h + height) / 2);
  }

  static RectF artworkBounds(Bitmap artwork, int w, int h, boolean wide) {
    RectF bounds = new RectF();
    artworkBounds(artwork, w, h, wide, bounds);
    return bounds;
  }

  private static void artworkBounds(Bitmap artwork, int w, int h, boolean wide, RectF bounds) {
    float artHeight = h * (wide ? .84f : .87f);
    float artWidth = artHeight * artwork.getWidth() / artwork.getHeight();
    float maxWidth = w * (wide ? .47f : .86f);
    if (artWidth > maxWidth) {
      artHeight *= maxWidth / artWidth;
      artWidth = maxWidth;
    }
    float cx = w * (wide ? .67f : .5f), bottom = h * .94f;
    bounds.set(cx - artWidth / 2, bottom - artHeight, cx + artWidth / 2, bottom);
  }

  private void drawCharacter(Canvas c) {
    float w = artwork.getWidth(), h = artwork.getHeight();
    if (liveFace != null && !calibrating) {
      liveFace.drawArtwork(c, artwork, paint);
      return;
    }
    if (rig == null || calibrating) {
      c.drawBitmap(artwork, 0, 0, paint);
      return;
    }
    float lx = (float) rig.optDouble("lx"), ly = (float) rig.optDouble("ly");
    float rx = (float) rig.optDouble("rx"), ry = (float) rig.optDouble("ry");
    float mx = (float) rig.optDouble("mx"), my = (float) rig.optDouble("my");
    float eyeDistance = Math.max(.03f, Math.abs(rx - lx));
    float leftBlink = Math.max(expression.leftBlink, winterMotion ? winterBehavior.blink : 0);
    float rightBlink = Math.max(expression.rightBlink, winterMotion ? winterBehavior.blink : 0);
    float mouth = Math.max(expression.mouth, winterMotion ? winterBehavior.sneeze * .55f : 0);
    int p = 0;
    for (int row = 0; row <= 40; row++)
      for (int col = 0; col <= 32; col++) {
        float x = col / 32f, y = row / 40f;
        float dy =
            -(y - ly)
                    * leftBlink
                    * .84f
                    * gauss(x - lx, y - ly, eyeDistance * .23f, .045f)
                - (y - ry)
                    * rightBlink
                    * .84f
                    * gauss(x - rx, y - ry, eyeDistance * .23f, .045f);
        dy += (y - my) * mouth * .9f * gauss(x - mx, y - my, eyeDistance * .36f, .055f);
        vertices[p++] = (x + (winterMotion ? winterBehavior.offsetX(x, y) : 0)) * w;
        vertices[p++] = (y + dy + (winterMotion ? winterBehavior.offsetY(x, y) : 0)) * h;
      }
    c.drawBitmapMesh(artwork, 32, 40, vertices, 0, null, 0, paint);
    if (mouth > .12f) {
      if (winterMotion) {
        float dx = winterBehavior.offsetX(mx, my), dy = winterBehavior.offsetY(mx, my);
        mx += dx; my += dy;
      }
      float mw = eyeDistance * w * (.19f + expression.smile * .12f),
          mh = h * .027f * mouth;
      paint.setColor(Color.rgb(91, 49, 36));
      c.drawOval(mx * w - mw / 2, my * h - mh * .18f, mx * w + mw / 2, my * h + mh, paint);
      paint.setColor(Color.rgb(215, 135, 116));
      c.drawOval(
          mx * w - mw * .27f, my * h + mh * .58f, mx * w + mw * .27f, my * h + mh * .92f, paint);
    }
  }

  private float gauss(float x, float y, float sx, float sy) {
    return (float) Math.exp(-.5f * (x * x / (sx * sx) + y * y / (sy * sy)));
  }

  @Override
  public boolean onTouchEvent(android.view.MotionEvent event) {
    if (!calibrating) return super.onTouchEvent(event);
    if (event.getAction() != MotionEvent.ACTION_UP) return true;
    if (!characterRect.contains(event.getX(), event.getY())) return true;
    anchors[calibrationStep * 2] = (event.getX() - characterRect.left) / characterRect.width();
    anchors[calibrationStep * 2 + 1] = (event.getY() - characterRect.top) / characterRect.height();
    calibrationStep++;
    if (calibrationStep == 3) {
      if (Math.abs(anchors[2] - anchors[0]) < .025f) {
        calibrationStep = 0;
        invalidate();
        return true;
      }
      try {
        rig =
            new JSONObject()
                .put("lx", anchors[0])
                .put("ly", anchors[1])
                .put("rx", anchors[2])
                .put("ry", anchors[3])
                .put("mx", anchors[4])
                .put("my", anchors[5]);
        calibrating = false;
        calibrationListener.done(rig);
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
    }
    performClick();
    invalidate();
    return true;
  }

  @Override
  public boolean performClick() {
    super.performClick();
    return true;
  }
}
