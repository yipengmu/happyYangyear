package com.happyyangyear;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Offline access to completed artwork from earlier app versions. Never submits or polls jobs. */
final class SavedArtwork {
  private final Activity activity;
  private final LocalStore store;
  private final Runnable refresh;
  private final BooleanSupplier save;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService files = Executors.newSingleThreadExecutor();
  private boolean active, working, closed;

  SavedArtwork(Activity activity, LocalStore store, Runnable refresh, BooleanSupplier save) {
    this.activity = activity;
    this.store = store;
    this.refresh = refresh;
    this.save = save;
    try {
      if (!store.data.has("generationJobs")) store.data.put("generationJobs", new JSONArray());
    } catch (JSONException error) { throw new IllegalStateException(error); }
  }

  void resume() { active = true; }
  void pause() { active = false; }
  void close() { closed = true; pause(); files.shutdown(); }
  private JSONArray jobs() { return store.data.optJSONArray("generationJobs"); }
  private int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
  private void updated() { if (active && !closed) refresh.run(); }
  private void toast(String value) { Toast.makeText(activity, value, Toast.LENGTH_LONG).show(); }

  private void action(LinearLayout parent, String value, Runnable click, boolean enabled) {
    Button button = new Button(activity);
    button.setText(value); button.setTextSize(14); button.setAllCaps(false);
    button.setTextColor(0xfffffbf3);
    GradientDrawable bg = new GradientDrawable(); bg.setColor(0xffa8342b); bg.setCornerRadius(dp(12));
    button.setBackground(bg); button.setEnabled(enabled);
    button.setOnClickListener(v -> click.run());
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(50));
    params.topMargin = dp(8); parent.addView(button, params);
  }

  void album(LinearLayout parent) {
    String selected = store.current().optString("selectedPortrait");
    if (!selected.isEmpty()) {
      for (int i = 0; i < jobs().length(); i++) {
        JSONObject job = jobs().optJSONObject(i);
        if (!selected.equals(job.optString("id"))) continue;
        try {
          ImageView image = new ImageView(activity);
          image.setImageBitmap(decode(store.media(job.optString("resultPath"))));
          image.setScaleType(ImageView.ScaleType.FIT_CENTER);
          image.setContentDescription("我的新年纪念照");
          parent.addView(image, new LinearLayout.LayoutParams(-1, dp(300)));
        } catch (Exception ignored) { }
      }
      action(parent, "保存纪念照", this::exportCards, !working);
    }
    history(parent, "portrait");
  }

  boolean busy() { return working; }

  boolean hasPortraits() {
    String owner = store.current().optString("id");
    for (int i = 0; i < jobs().length(); i++) {
      JSONObject job = jobs().optJSONObject(i);
      if (owner.equals(job.optString("owner")) && "portrait".equals(job.optString("kind"))
          && "done".equals(job.optString("status"))) return true;
    }
    return false;
  }

  private void history(LinearLayout parent, String kind) {
    String owner = store.current().optString("id");
    for (int i = jobs().length() - 1; i >= 0; i--) {
      JSONObject job = jobs().optJSONObject(i);
      if (!owner.equals(job.optString("owner")) || !kind.equals(job.optString("kind"))) continue;
      String status = job.optString("status");
      if (!"done".equals(status)) continue;
      if ("done".equals(status)
          && (("outfit".equals(kind) && !job.optString("outfitIdResult").isEmpty()
              && job.optString("outfitIdResult").equals(store.current().optString("selectedOutfit")))
              || ("portrait".equals(kind)
                  && job.optString("id").equals(store.current().optString("selectedPortrait"))))) return;
      if ("done".equals(status)) {
        try {
          ImageView image = new ImageView(activity);
          image.setImageBitmap(decode(store.media(job.optString("resultPath"))));
          image.setScaleType(ImageView.ScaleType.FIT_CENTER);
          image.setContentDescription("portrait".equals(kind) ? "新年纪念照" : "新衣预览");
          parent.addView(image, new LinearLayout.LayoutParams(-1, dp(220)));
        } catch (Exception ignored) { }
        action(parent, "portrait".equals(kind) ? "查看纪念照" : "就穿这件", () -> preview(job), true);
      }
      break;
    }
  }

  private static Bitmap decode(File file) {
    BitmapFactory.Options options = new BitmapFactory.Options(); options.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(file.getPath(), options); options.inSampleSize = 1;
    while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 2048) options.inSampleSize *= 2;
    options.inJustDecodeBounds = false;
    Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
    if (bitmap == null) return null;
    try {
      int orientation = new ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
      Matrix matrix = new Matrix();
      switch (orientation) {
        case 2: matrix.setScale(-1, 1); break;
        case 3: matrix.setRotate(180); break;
        case 4: matrix.setScale(1, -1); break;
        case 5: matrix.setRotate(90); matrix.postScale(-1, 1); break;
        case 6: matrix.setRotate(90); break;
        case 7: matrix.setRotate(270); matrix.postScale(-1, 1); break;
        case 8: matrix.setRotate(270); break;
        default: break;
      }
      if (!matrix.isIdentity()) {
        Bitmap upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        if (upright != bitmap) bitmap.recycle();
        bitmap = upright;
      }
    } catch (IOException ignored) { }
    return bitmap;
  }

  void clearPerson(JSONObject person, ArrayList<String> paths) throws JSONException {
    JSONArray remaining = new JSONArray();
    for (int i = 0; i < jobs().length(); i++) {
      JSONObject job = jobs().optJSONObject(i);
      if (!person.optString("id").equals(job.optString("owner"))) { remaining.put(job); continue; }
      JSONArray references = job.optJSONArray("references");
      if (references != null) for (int j = 0; j < references.length(); j++) paths.add(references.optString(j));
      if (!job.optString("resultPath").isEmpty()) paths.add(job.optString("resultPath"));
    }
    store.data.put("generationJobs", remaining);
    person.remove("selectedPortrait");
  }

  private void preview(JSONObject job) {
    try {
      Bitmap image = BitmapFactory.decodeFile(store.media(job.getString("resultPath")).getPath());
      if (image == null) { toast("图片无法读取，原任务仍保留"); return; }
      ImageView view = new ImageView(activity); view.setAdjustViewBounds(true); view.setImageBitmap(image);
      ScrollView scroll = new ScrollView(activity); scroll.addView(view);
      new AlertDialog.Builder(activity).setTitle("喜欢这件作品吗？")
          .setView(scroll).setNegativeButton("再看看", null)
          .setPositiveButton("portrait".equals(job.optString("kind")) ? "确认为纪念照" : "就穿这件", (d, w) -> {
            try {
              JSONObject person = store.person(job.getString("owner"));
              if ("portrait".equals(job.getString("kind"))) {
                person.put("selectedPortrait", job.getString("id")); job.put("confirmed", true);
              } else {
                String id = job.optString("outfitIdResult");
                if (id.isEmpty()) {
                  id = LocalStore.uid();
                  person.getJSONArray("outfits").put(new JSONObject().put("id", id).put("name", "我的 AI 新衣")
                      .put("source", "seedream").put("path", job.getString("resultPath"))
                      .put("ideaId", job.getString("ideaId")).put("generationId", job.getString("id"))
                      .put("model", job.optString("model")).put("createdAt", System.currentTimeMillis()));
                  job.put("outfitIdResult", id);
                }
                person.put("selectedOutfit", id);
              }
              if (save.getAsBoolean()) { updated(); toast("已选好作品"); }
            } catch (Exception error) { toast("选用失败，生成记录仍保留"); }
          }).show();
    } catch (Exception error) { toast("无法打开生成结果"); }
  }

  private Bitmap card(JSONObject person, JSONObject job) throws Exception {
    Bitmap image = decode(store.media(job.getString("resultPath")));
    if (image == null) throw new IOException("纪念照图片不存在");
    Bitmap card = Bitmap.createBitmap(1600, 2400, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(card); canvas.drawColor(0xfff7f1e5);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG); paint.setColor(0xffa8342b); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(18);
    canvas.drawRoundRect(new RectF(55, 55, 1545, 2345), 45, 45, paint);
    float scale = Math.min(1380f / image.getWidth(), 1850f / image.getHeight());
    float width = image.getWidth() * scale, height = image.getHeight() * scale;
    paint.setStyle(Paint.Style.FILL); paint.setFilterBitmap(true);
    canvas.drawBitmap(image, null, new RectF((1600 - width) / 2, 110 + (1850 - height) / 2, (1600 + width) / 2, 110 + (1850 + height) / 2), paint);
    image.recycle(); paint.setTextAlign(Paint.Align.CENTER); paint.setTextSize(57); paint.setColor(0xff382d28);
    String name = person.optString("nickname").isEmpty() ? "我的新年作品" : person.optString("nickname");
    while (paint.measureText(name) > 1320 && paint.getTextSize() > 24) paint.setTextSize(paint.getTextSize() - 2);
    canvas.drawText(name, 800, 2070, paint); paint.setTextSize(42);
    canvas.drawText(person.optString("creationDate").replace('-', '.'), 800, 2160, paint);
    canvas.drawText("我的第一次AI小羊创作", 800, 2250, paint);
    return card;
  }

  private void exportCards() {
    if (working) return;
    try {
      JSONObject person = new JSONObject(store.current().toString()), selected = null;
      for (int i = 0; i < jobs().length(); i++)
        if (jobs().optJSONObject(i).optString("id").equals(person.optString("selectedPortrait")))
          selected = new JSONObject(jobs().optJSONObject(i).toString());
      if (selected == null) { toast("先选好一张纪念照吧"); return; }
      final JSONObject job = selected;
      working = true;
      files.execute(() -> {
        try {
          File dir = new File(activity.getCacheDir(), "exports");
          if (!dir.exists() && !dir.mkdirs()) throw new IOException();
          File file = new File(dir, "yang-card-" + System.currentTimeMillis() + ".jpg");
          Bitmap bitmap = card(person, job);
          try (FileOutputStream out = new FileOutputStream(file)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) throw new IOException();
          } finally { bitmap.recycle(); }
          main.post(() -> {
            working = false;
            if (closed || !active) return;
            Uri uri = Uri.parse("content://com.happyyangyear.exports/" + file.getName());
            Intent intent = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri);
            intent.setClipData(ClipData.newRawUri("新年纪念照", uri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(intent, "保存或分享纪念照"));
          });
        } catch (Exception error) { main.post(() -> { working = false; toast("纪念照保存失败，请重试"); }); }
      });
    } catch (Exception error) { working = false; toast("暂时无法保存，请重试"); }
  }
}
