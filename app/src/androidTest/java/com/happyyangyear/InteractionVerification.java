package com.happyyangyear;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import org.json.*;

/** Real UI handlers with an isolated wardrobe; no device photos or saved works are edited. */
final class InteractionVerification {
  static Object get(Object object, String key) throws Exception {
    Field f = object.getClass().getDeclaredField(key); f.setAccessible(true); return f.get(object);
  }
  static void set(Object object, String key, Object value) throws Exception {
    Field f = object.getClass().getDeclaredField(key); f.setAccessible(true); f.set(object, value);
  }
  static void render(MainActivity activity) throws Exception {
    Method m = MainActivity.class.getDeclaredMethod("render"); m.setAccessible(true); m.invoke(activity);
  }
  static void awaitCamera(Instrumentation instrument, MainActivity app, boolean expectedFront) throws Exception {
    long deadline = SystemClock.uptimeMillis() + 12000;
    while (SystemClock.uptimeMillis() < deadline) {
      boolean[] ready = {false};
      instrument.runOnMainSync(() -> {
        try {
          CameraController camera = (CameraController)get(app, "camera");
          ready[0] = camera != null && camera.ready() && camera.frontFacing() == expectedFront;
        } catch (Exception ignored) { }
      });
      if (ready[0]) return;
      Thread.sleep(25);
    }
    throw new AssertionError("Camera did not become ready, front=" + expectedFront);
  }
  static Button button(View view, String name) {
    if (view instanceof Button && name.equals(((Button) view).getText().toString())) return (Button)view;
    if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
      Button found = button(((ViewGroup)view).getChildAt(i), name); if (found != null) return found;
    }
    return null;
  }
  static void run(Instrumentation instrument) {
    Bundle result = new Bundle(); StringBuilder report = new StringBuilder();
    ArrayList<String> failures = new ArrayList<>();
    MainActivity activity = null; LocalStore original = null;
    try {
      File isolated = new File(instrument.getTargetContext().getCacheDir(), "interaction-verification");
      Context context = new ContextWrapper(instrument.getTargetContext()) {
        @Override public File getFilesDir() { return isolated; }
      };
      LocalStore store = new LocalStore(context);
      store.data.put("participants", new JSONArray().put(LocalStore.emptyWork("interaction-test")));
      store.data.put("current", 0);
      JSONObject work = store.current();
      for (String color : new String[] {"red", "blue"}) work.getJSONArray("outfits").put(new JSONObject()
          .put("id", color).put("name", color).put("source", "sample")
          .put("path", "art/sheep-" + color + ".png").put("rig", StageView.sampleRig()));
      work.put("selectedOutfit", "red");
      activity = (MainActivity) instrument.startActivitySync(new Intent(instrument.getTargetContext(), MainActivity.class)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      MainActivity app = activity;
      original = (LocalStore)get(app, "store");
      instrument.runOnMainSync(() -> {
        try {
          set(app, "resumed", false); set(app, "store", store); set(app, "tab", 1);
          ((NewYearArtwork)get(app, "newYearArtwork")).close();
          set(app, "newYearArtwork", new NewYearArtwork(app, store));
          render(app);
          // Empty wardrobe must use the same live portrait pipeline as a dressed lamb.
          work.put("selectedOutfit", ""); render(app);
          StageView bare = (StageView)get(app, "stage");
          View bareRoot = (View)get(app, "root");
          Bitmap bareFace = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888);
          bareFace.eraseColor(Color.MAGENTA);
          ArrayList<Bitmap> patches = new ArrayList<>();
          for (int i = 0; i < FaceStyles.IDS.length; i++) {
            button(bareRoot, FaceStyles.NAMES[i]).performClick();
            JSONObject rig = bare.portraitRig();
            if (!FacePortraitRenderer.validRig(rig) || !FaceStyles.IDS[i].equals(FaceStyles.of(rig))
                || !rig.optBoolean("replaceHead"))
              failures.add("undressed live style cannot render: " + FaceStyles.IDS[i]);
            if (FacePortraitRenderer.validRig(rig)) {
              try (FacePortraitRenderer.FaceLayer layer = FacePortraitRenderer.faceLayer(bare.portraitArtwork(),
                  rig, bareFace, new float[] {100, 130, 200, 130, 150, 230}, null, 256)) {
                for (Bitmap previous : patches) if (previous.sameAs(layer.bitmap))
                  failures.add("undressed live styles have identical rendered patches");
                patches.add(layer.bitmap.copy(Bitmap.Config.ARGB_8888, false));
              }
            }
            if (!work.optString("selectedOutfit").isEmpty())
              failures.add("live style switch dressed the undressed lamb");
            if (bareRoot != get(app, "root") || bare != get(app, "stage"))
              failures.add("undressed style switch rebuilds the camera surface");
          }
          bareFace.recycle();
          for (Bitmap patch : patches) patch.recycle();
          if (FaceStyles.rig(null, new JSONObject().put("source", "import"), FaceStyles.EARS) != null)
            failures.add("uncalibrated imported artwork must still require face alignment");
          work.put("selectedOutfit", "red"); render(app);
          View root = (View)get(app, "root"); Object stage = get(app, "stage");
          Button toggle = button(root, "切换镜头");
          if (toggle == null) throw new AssertionError("camera permission required for camera switch check");
          long start = SystemClock.uptimeMillis(); toggle.performClick();
          report.append("Camera switch UI: ").append(SystemClock.uptimeMillis() - start).append(" ms\n");
          if (root != get(app, "root") || stage != get(app, "stage")) failures.add("camera switch rebuilds the page and artwork");
          root = (View)get(app, "root"); stage = get(app, "stage");
          start = SystemClock.uptimeMillis(); button(root, "霸气盘角").performClick();
          report.append("Ram horn switch UI: ").append(SystemClock.uptimeMillis() - start).append(" ms\n");
          if (root != get(app, "root") || stage != get(app, "stage")) failures.add("decoration switch rebuilds the page and camera surface");
          Bitmap photo = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888); photo.eraseColor(Color.MAGENTA);
          try (FileOutputStream out = new FileOutputStream(store.media("test.jpg"))) { photo.compress(Bitmap.CompressFormat.JPEG, 90, out); }
          work.getJSONArray("photos").put(new JSONObject().put("id", "old-photo").put("path", "test.jpg")
              .put("outfitId", "red").put("faceStyle", FaceStyles.EARS));
          work.put("selectedPhoto", "old-photo").put("selectedOutfit", "blue");
          set(app, "retakeOwner", null); render(app);
          Bitmap worn = ((StageView)get(app, "stage")).portraitArtwork();
          Bitmap blue = StageView.asset(app, "art/sheep-blue.png");
          if (!worn.sameAs(blue)) failures.add("interaction shows the captured old outfit after selecting blue");
          blue.recycle();
          JSONObject completed = store.current();
          String completedSnapshot = completed.toString();
          Method wear = MainActivity.class.getDeclaredMethod("wearLibraryOutfit", JSONObject.class, boolean.class);
          wear.setAccessible(true);
          JSONObject redTemplate = new JSONObject().put("id", "red-template").put("name", "红梅新衣")
              .put("path", "art/sheep-red.png").put("rig", StageView.sampleRig());
          if (!(Boolean)wear.invoke(app, redTemplate, true)
              || !completed.toString().equals(completedSnapshot)
              || !store.selectedPhoto(store.current()).optString("outfitId").equals("red"))
            failures.add("wear confirmation did not preserve the original and reuse its face on red");
          Bitmap red = StageView.asset(app, "art/sheep-red.png");
          if (!((StageView)get(app, "stage")).portraitArtwork().sameAs(red))
            failures.add("wear confirmation did not refresh the interaction stage immediately");
          red.recycle();
          Bitmap art = StageView.asset(app, "art/sheep-red.png");
          for (String style : FaceStyles.IDS) {
            long drawStart = SystemClock.elapsedRealtimeNanos();
            for (int i = 0; i < 16; i++) {
              try (FacePortraitRenderer.FaceLayer layer = FacePortraitRenderer.faceLayer(art,
                  FaceStyles.rig(StageView.sampleRig(), work.getJSONArray("outfits").getJSONObject(0), style),
                  photo, new float[] {100, 130, 200, 130, 150, 230}, null, 256)) { }
            }
            report.append(style).append(" live patch mean: ")
                .append((SystemClock.elapsedRealtimeNanos() - drawStart) / 16 / 1000000f).append(" ms\n");
          }
          // Drive capture completion, including a retake, through the actual saved-photo handler.
          Method finish = MainActivity.class.getDeclaredMethod("finishShots", String.class, ArrayList.class);
          finish.setAccessible(true);
          for (int attempt = 0; attempt < 2; attempt++) {
            JSONObject current = store.current();
            JSONObject shot = new JSONObject(current.getJSONArray("photos").getJSONObject(0).toString())
                .put("id", "capture-navigation-" + attempt);
            current.getJSONArray("photos").put(shot);
            set(app, "tab", 1); set(app, "resumed", true);
            set(app, "retakeOwner", attempt == 0 ? null : current.optString("id"));
            ArrayList<JSONObject> shots = new ArrayList<>(); shots.add(shot);
            finish.invoke(app, current.optString("id"), shots);
            if ((Integer)get(app, "tab") != 2 || get(app, "camera") != null
                || !shot.optString("id").equals(current.optString("selectedPhoto")))
              failures.add("successful capture/retake must select the photo and open collection: " + attempt);
          }
          set(app, "resumed", false);
          photo.recycle(); art.recycle();
        } catch (Throwable error) { failures.add(error.toString()); }
      });
      if (failures.isEmpty()) {
        instrument.runOnMainSync(() -> {
          try {
            set(app, "resumed", true);
            set(app, "tab", 1);
            set(app, "retakeOwner", store.current().optString("id"));
            render(app);
          } catch (Exception error) { throw new RuntimeException(error); }
        });
        awaitCamera(instrument, app, (Boolean)get(app, "front"));
        Object camera = get(app, "camera"), texture = get(app, "texture"), stage = get(app, "stage");
        for (int i = 0; i < 4; i++) {
          final int clicks = i == 3 ? 3 : 1;
          long started = SystemClock.uptimeMillis();
          instrument.runOnMainSync(() -> {
            try {
              for (int n = 0; n < clicks; n++) button((View)get(app, "root"), "切换镜头").performClick();
            } catch (Exception error) { throw new RuntimeException(error); }
          });
          awaitCamera(instrument, app, (Boolean)get(app, "front"));
          if (get(app, "camera") != camera || get(app, "texture") != texture || get(app, "stage") != stage)
            failures.add("hardware switch replaced controller, texture or stage");
          report.append("Hardware switch ").append(i + 1).append(" (clicks=").append(clicks)
              .append("): ").append(SystemClock.uptimeMillis() - started).append(" ms to ready\n");
        }
      }
      report.append(failures.isEmpty() ? "PASS interaction regression checks\n" : "FAILED: " + failures + "\n");
    } catch (Throwable error) { failures.add(error.toString()); report.append("FAILED: ").append(error); }
    finally {
      if (activity != null && original != null) {
        MainActivity app = activity; LocalStore old = original;
        instrument.runOnMainSync(() -> { try { set(app, "store", old); app.finish(); } catch (Exception ignored) { } });
      }
    }
    result.putString("stream", report.toString());
    instrument.finish(failures.isEmpty() ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
  }
}
