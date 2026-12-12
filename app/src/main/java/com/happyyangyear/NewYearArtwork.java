package com.happyyangyear;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Rebuildable, private offline renders. No UI overlays are ever captured into these images. */
final class NewYearArtwork implements AutoCloseable {
  interface Listener { void done(File scene, File frame, String error); }
  private final Context context;
  private final LocalStore store;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final Handler main = new Handler(Looper.getMainLooper());
  private volatile boolean closed;
  private FacePortraitRenderer renderer;

  NewYearArtwork(Context context, LocalStore store) {
    this.context = context.getApplicationContext(); this.store = store;
  }

  void load(JSONObject person, JSONObject photo, Listener listener) {
    try {
      // Snapshot on the UI thread so selection changes cannot contaminate an in-flight render.
      JSONObject selected = store.photoOutfit(person, photo);
      if (selected == null) throw new IOException("找不到拍照时的新衣，请重新选择新衣并拍照");
      JSONObject outfit = new JSONObject(selected.toString()), smile = new JSONObject(photo.toString());
      if (!FacePortraitRenderer.validRig(outfit.optJSONObject("rig")))
        throw new IOException("先对齐小羊的眼睛和嘴巴，再合成笑脸");
      String name = person.optString("nickname"), date = store.photoDay(photo);
      String background = FestiveBackgrounds.captured(smile);
      worker.execute(() -> {
        if (closed) return;
        try {
          File photoFile = store.media(smile.getString("path"));
          String stamp = smile.toString() + outfit.toString() + photoFile.lastModified() + photoFile.length();
          if (!"sample".equals(outfit.optString("source"))) {
            File artFile = store.media(outfit.getString("path"));
            stamp += ":" + artFile.lastModified() + ":" + artFile.length();
          }
          File dir = new File(context.getCacheDir(), "newyear-artwork");
          if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法保存合成作品，请检查可用空间");
          String key = hash("face-v11-" + FestiveBackgrounds.VERSION + ":" + background + ":" + stamp);
          File sceneFile = new File(dir, key + ".png");
          File previewFile = new File(dir, key + "-preview.png");
          File frameFile = new File(dir, hash("card-v2-message-area:" + key + name + ":" + date) + ".jpg");
          if (!sceneFile.isFile() || !previewFile.isFile()) compose(outfit, smile, background, photoFile, sceneFile, previewFile);
          if (!frameFile.isFile()) {
            Bitmap scene = BitmapFactory.decodeFile(sceneFile.getPath());
            if (scene == null) { sceneFile.delete(); throw new IOException("合成作品无法读取，请重试"); }
            Bitmap framed = null;
            try {
              framed = FacePortraitRenderer.frame(scene, name, date);
              write(frameFile, framed, Bitmap.CompressFormat.JPEG);
            } finally { scene.recycle(); if (framed != null) framed.recycle(); }
          }
          post(listener, previewFile, frameFile, null);
        } catch (Exception e) {
          post(listener, null, null, e.getMessage() == null ? "合成暂未完成，请重试" : e.getMessage());
        }
      });
    } catch (Exception e) { post(listener, null, null, e.getMessage()); }
  }

  private void compose(JSONObject outfit, JSONObject smile, String background, File photoFile, File output, File previewOutput) throws Exception {
    Bitmap art = null, photo = null, character = null, backdrop = null, scene = null, preview = null;
    try {
      art = "sample".equals(outfit.optString("source")) ? StageView.asset(context, outfit.getString("path"))
          : ArtworkImporter.decode(context, Uri.fromFile(store.media(outfit.getString("path"))));
      photo = ArtworkImporter.decode(context, Uri.fromFile(photoFile));
      if (art == null || photo == null) throw new IOException("新衣或照片无法读取，请重新选择");
      if (smile.optBoolean("front")) {
        Matrix mirror = new Matrix(); mirror.setScale(-1, 1);
        Bitmap mirrored = Bitmap.createBitmap(photo, 0, 0, photo.getWidth(), photo.getHeight(), mirror, true);
        if (mirrored != photo) photo.recycle();
        photo = mirrored;
      }
      if (renderer == null) renderer = new FacePortraitRenderer(context);
      character = renderer.replace(art, FaceStyles.rig(outfit.getJSONObject("rig"), outfit, FaceStyles.of(smile)), photo);
      backdrop = FestiveBackgrounds.load(context, background);
      scene = FacePortraitRenderer.scene(character, backdrop);
      write(output, scene, Bitmap.CompressFormat.PNG);
      preview = FacePortraitRenderer.scene(character, backdrop, 1200, 1440);
      write(previewOutput, preview, Bitmap.CompressFormat.PNG);
    } finally {
      for (Bitmap image : new Bitmap[] {art, photo, character, backdrop, scene, preview})
        if (image != null) image.recycle();
    }
  }

  private static String hash(String value) throws Exception {
    byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    StringBuilder hex = new StringBuilder();
    for (byte b : bytes) hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
    return hex.toString();
  }

  private static void write(File destination, Bitmap bitmap, Bitmap.CompressFormat format) throws IOException {
    AtomicFile file = new AtomicFile(destination);
    FileOutputStream out = null;
    try {
      out = file.startWrite();
      if (!bitmap.compress(format, 95, out)) throw new IOException("合成图片保存失败");
      file.finishWrite(out);
    } catch (IOException e) { if (out != null) file.failWrite(out); throw e; }
  }

  private void post(Listener listener, File scene, File frame, String error) {
    main.post(() -> { if (!closed) listener.done(scene, frame, error); });
  }

  static Bitmap preview(File file, int max) {
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(file.getPath(), options);
    options.inSampleSize = 1;
    while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > max) options.inSampleSize *= 2;
    options.inJustDecodeBounds = false;
    return BitmapFactory.decodeFile(file.getPath(), options);
  }

  @Override public void close() {
    closed = true;
    worker.execute(() -> { if (renderer != null) renderer.close(); });
    worker.shutdown();
  }

  void clearCache() {
    worker.execute(() -> {
      File[] files = new File(context.getCacheDir(), "newyear-artwork").listFiles();
      if (files != null) for (File file : files) file.delete();
    });
  }
}
