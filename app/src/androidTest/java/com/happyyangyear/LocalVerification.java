package com.happyyangyear;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import java.io.*;
import java.util.concurrent.*;
import org.json.*;

/** Device-side checks exercise Android storage and the actual packaged native model. */
public final class LocalVerification extends Instrumentation {
  private Bundle arguments;
  @Override
  public void onCreate(Bundle args) {
    super.onCreate(args);
    arguments = args;
    start();
  }

  @Override
  public void onStart() {
    if (arguments != null && "true".equals(arguments.getString("interaction"))) {
      InteractionVerification.run(this);
      return;
    }
    Bundle result = new Bundle();
    int count = 0;
    File testRoot = new File(getTargetContext().getCacheDir(), "verification-" + System.nanoTime());
    Context context =
        new ContextWrapper(getTargetContext()) {
          @Override
          public File getFilesDir() {
            return testRoot;
          }
        };
    try {
      LocalStore store = new LocalStore(context);
      check(store.people().length() == 1, "one initial work, no preallocated participant roster");
      store.people().put(LocalStore.emptyWork("002"));
      count++;
      JSONObject a = store.person("001"), b = store.person("002");
      a.put("draft", "草莓围巾和恐龙翅膀");
      store.confirmIdea(a, a.optString("draft"), 1800000000000L);
      String firstDate = a.getString("creationDate");
      store.confirmIdea(a, "草莓围巾和更大的恐龙翅膀", 1800300000000L);
      check(
          a.getString("creationDate").equals(firstDate),
          "later creative versions preserve the original creation date");
      count++;
      a.put("creationDate", "2027-01-09");
      store.confirmIdea(a, "保留翅膀，再加星星", 1800600000000L);
      check(
          a.getString("creationDate").equals("2027-01-09")
              && a.getJSONArray("ideas")
                  .getJSONObject(0)
                  .getString("prompt")
                  .contains(a.optString("draft")),
          "teacher correction persists and prompt preserves original words");
      count++;
      a.getJSONArray("outfits")
          .put(
              new JSONObject()
                  .put("id", "outfit-a")
                  .put("source", "sample")
                  .put("path", "art/sheep-red.png"));
      a.put("selectedOutfit", "outfit-a");
      a.getJSONArray("photos")
          .put(new JSONObject().put("id", "photo-a").put("outfitId", "outfit-a"));
      a.put("selectedPhoto", "photo-a");
      store.data.put("current", 1);
      store.save();
      LocalStore restored = new LocalStore(context);
      check(
          restored.current().optString("id").equals("002")
              && restored.person("001").optString("draft").contains("恐龙"),
          "switch and restart preserve ownership and open creativity");
      count++;
      check(
          restored.selectedPhoto(restored.person("002")) == null
              && restored
                  .selectedPhoto(restored.person("001"))
                  .optString("outfitId")
                  .equals("outfit-a"),
          "photo retains original outfit after participant switch");
      count++;
      check(
          restored
              .selectedOutfit(restored.person("001"))
              .optString("path")
              .equals("art/sheep-red.png"),
          "stage resolves the selected artwork by stable id");
      count++;
      try {
        store.media("../outside.jpg");
        throw new AssertionError("path traversal accepted");
      } catch (IOException expected) {
      }
      count++;
      JSONObject photoOwner = restored.person("001");
      photoOwner.getJSONArray("outfits").put(new JSONObject().put("id", "later-outfit"));
      photoOwner.put("selectedOutfit", "later-outfit");
      check(restored.photoOutfit(photoOwner, restored.selectedPhoto(photoOwner))
          .optString("id").equals("outfit-a"), "composition uses captured outfit, not later selection");
      photoOwner.put("selectedOutfit", "outfit-a");
      count++;
      ExpressionState state = new ExpressionState();
      for (int sensor : new int[] {0, 90, 180, 270}) {
        android.graphics.Matrix transform = CameraController.previewTransform(88, 118, 640, 480,
            sensor, 0);
        float[] points = {44, 59, 44, 0, 88, 59};
        transform.mapPoints(points);
        check(Math.abs(points[0] - 44) < .01f && Math.abs(points[1] - 59) < .01f,
            "preview crop preserves center for sensor " + sensor);
        check(Math.abs(points[2] - 44) < .01f && points[3] < 59
                && points[4] > 44 && Math.abs(points[5] - 59) < .01f,
            "portrait preview must not apply sensor rotation twice or mirror twice");
        float uprightW = sensor % 180 == 0 ? 640 : 480;
        float uprightH = sensor % 180 == 0 ? 480 : 640;
        float[] values = new float[9];
        transform.getValues(values);
        check(Math.abs(values[0] * 88 / uprightW - values[4] * 118 / uprightH) < .001f,
            "preview preserves proportions");
      }
      count++;
      state.update(Float.NaN, 2, -1, Float.POSITIVE_INFINITY);
      check(
          Float.isFinite(state.mouth)
              && state.smile <= 1
              && state.leftBlink == 0
              && state.rightBlink == 0,
          "invalid coefficients are clamped");
      state.reset();
      check(state.smile == 0 && state.mouth == 0, "lost-face state resets");
      count++;
      JSONObject completed = restored.person("001");
      String completedSnapshot = completed.toString();
      JSONObject next = restored.workForImport(completed);
      check(!next.optString("id").equals(completed.optString("id"))
          && completed.toString().equals(completedSnapshot)
          && restored.selectedOutfit(next) == null && restored.selectedPhoto(next) == null,
          "import after a confirmed smile creates a blank work and preserves completed work");
      check(restored.workForImport(next) == next && restored.people().length() == 3,
          "repeated import into unfinished work does not create more records");
      count++;
      for (int i = 4; i <= 35; i++) restored.people().put(LocalStore.emptyWork(String.format("%03d", i)));
      restored.selectWork(restored.people().getJSONObject(34));
      restored.save();
      check(new LocalStore(context).current().optString("id").equals("035"),
          "more than thirty works survive restart and remain selectable");
      count++;
      check(restored.photoDay(new JSONObject().put("captureDate", "2026-12-09")
          .put("createdAt", System.currentTimeMillis())).equals("2026-12-09"),
          "day grouping uses capture day, independently of idea date or current timezone");
      count++;
      File goodImage = new File(testRoot, "import-source.png");
      Bitmap sourceImage = Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888);
      sourceImage.eraseColor(android.graphics.Color.RED);
      try (FileOutputStream out = new FileOutputStream(goodImage)) {
        sourceImage.compress(Bitmap.CompressFormat.PNG, 100, out);
      }
      sourceImage.recycle();
      File brokenImage = new File(testRoot, "broken.png");
      try (FileOutputStream out = new FileOutputStream(brokenImage)) { out.write("not an image".getBytes()); }
      java.util.ArrayList<ArtworkImporter.Entry> entries = new java.util.ArrayList<>();
      entries.add(new ArtworkImporter.Entry(android.net.Uri.fromFile(goodImage), "red.png"));
      entries.add(new ArtworkImporter.Entry(android.net.Uri.fromFile(brokenImage), "broken.png"));
      entries.add(new ArtworkImporter.Entry(android.net.Uri.fromFile(goodImage), "same-red.png"));
      ArtworkImporter.Batch batch = ArtworkImporter.copy(context, restored, entries);
      check(batch.images.size() == 2 && batch.failed == 1 && goodImage.exists()
          && batch.images.get(0).hash.equals(batch.images.get(1).hash),
          "batch copies readable images, reports corrupt files, preserves sources and detects identical content");
      Bitmap imported = android.graphics.BitmapFactory.decodeFile(restored.media(batch.images.get(0).path).getPath());
      check(imported.getWidth() == 40 && imported.getHeight() == 60, "imported PNG dimensions preserved");
      imported.recycle();
      batch.discard(restored);
      check(!restored.media(batch.images.get(0).path).exists() && goodImage.exists(),
          "failed commit cleanup removes only copied files");
      count++;
      android.content.pm.PackageInfo info = getTargetContext().getPackageManager().getPackageInfo(
          getTargetContext().getPackageName(), android.content.pm.PackageManager.GET_PERMISSIONS);
      check(info.requestedPermissions == null || !java.util.Arrays.asList(info.requestedPermissions)
          .contains("android.permission.INTERNET"), "packaged application has no Internet permission");
      count++;
      try (FileOutputStream out =
          new FileOutputStream(new File(testRoot, "activity/activity.json"))) {
        out.write("corrupt".getBytes());
      }
      boolean rejected = false;
      try {
        new LocalStore(context);
      } catch (Exception expected) {
        rejected = true;
      }
      check(rejected, "corrupt state must not be silently replaced");
      count++;
      // A round decoration must stay round when a landscape backdrop fills a square scene.
      Bitmap backdropProbe = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888);
      backdropProbe.eraseColor(Color.WHITE);
      android.graphics.Paint probePaint = new android.graphics.Paint();
      probePaint.setColor(Color.RED);
      new android.graphics.Canvas(backdropProbe).drawCircle(80, 45, 15, probePaint);
      Bitmap emptyCharacter = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
      Bitmap probeScene = FacePortraitRenderer.scene(emptyCharacter, backdropProbe);
      int horizontal = 0, vertical = 0;
      for (int i = 0; i < 1200; i++) {
        if (Color.green(probeScene.getPixel(i, 600)) < 128) horizontal++;
        if (Color.green(probeScene.getPixel(600, i)) < 128) vertical++;
      }
      check(Math.abs(horizontal - vertical) <= 2,
          "background decorations retain their aspect ratio: " + horizontal + " x " + vertical);
      backdropProbe.recycle(); emptyCharacter.recycle(); probeScene.recycle(); count++;
      Bitmap base = StageView.asset(getTargetContext(), "art/sheep-white.png");
      Bitmap facePhoto = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888);
      facePhoto.eraseColor(android.graphics.Color.MAGENTA);
      Bitmap swapped = FacePortraitRenderer.blend(base, StageView.sampleRig(), facePhoto,
          new float[] {100, 130, 200, 130, 150, 230});
      check(swapped.getPixel(600, 415) != base.getPixel(600, 415), "person face replaces sheep features");
      for (int[] point : new int[][] {{600, 100}, {600, 250}, {200, 400}, {600, 800}, {400, 1250}, {0, 0}})
        check(swapped.getPixel(point[0], point[1]) == base.getPixel(point[0], point[1]),
            "face composition preserves wool, horns, ears, outfit, feet and transparent silhouette");
      check(facePhoto.getPixel(150, 200) == android.graphics.Color.MAGENTA
          && base.getPixel(600, 415) != android.graphics.Color.MAGENTA, "input bitmaps stay unchanged");
      Bitmap scene = FacePortraitRenderer.scene(swapped, null);
      Bitmap framed = FacePortraitRenderer.frame(scene, "测试作品", "2026-12-10");
      check(scene.getWidth() == 1200 && scene.getHeight() == 1200
          && framed.getWidth() == 1200 && framed.getHeight() == 1440,
          "clean scene and digital frame are standalone image outputs");
      check(Math.abs(android.graphics.Color.red(framed.getPixel(600, 638))
          - android.graphics.Color.red(scene.getPixel(600, 600))) < 20,
          "digital frame contains the same clean composite as Step2");
      int writingPaper = framed.getPixel(800, 1280);
      check(writingPaper != framed.getPixel(450, 1280), "message area has a distinct paper background");
      for (int y = 1218; y <= 1346; y += 8)
        for (int x = 502; x <= 1102; x += 8)
          check(framed.getPixel(x, y) == writingPaper,
              "message area stays blank for a child or teacher to write in");
      check(!FacePortraitRenderer.validRig(null)
          && !FacePortraitRenderer.validRig(new JSONObject().put("lx", "NaN")),
          "unmarked artwork cannot silently place the face at guessed coordinates");
      swapped.recycle(); facePhoto.recycle(); scene.recycle(); framed.recycle();
      count++;
      // Colored bands make clipping of the full forehead, brows and chin observable.
      Bitmap completeFace = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888);
      completeFace.eraseColor(Color.MAGENTA);
      android.graphics.Canvas bands = new android.graphics.Canvas(completeFace);
      android.graphics.Paint bandPaint = new android.graphics.Paint();
      bandPaint.setColor(Color.GREEN); bands.drawRect(60, 50, 240, 90, bandPaint);
      bandPaint.setColor(Color.YELLOW); bands.drawRect(60, 105, 240, 125, bandPaint);
      bandPaint.setColor(Color.BLUE); bands.drawRect(60, 315, 240, 350, bandPaint);
      android.graphics.Path fullOval = new android.graphics.Path();
      fullOval.addOval(new android.graphics.RectF(60, 50, 240, 350), android.graphics.Path.Direction.CW);
      for (int limit : new int[] {0, 256}) {
        try (FacePortraitRenderer.FaceLayer fitted = FacePortraitRenderer.faceLayer(base, StageView.sampleRig(),
            completeFace, new float[] {100, 130, 200, 130, 150, 230}, fullOval, limit)) {
          int forehead = 0, brows = 0, chin = 0;
          for (int y = 0; y < fitted.bitmap.getHeight(); y++)
            for (int x = 0; x < fitted.bitmap.getWidth(); x++) {
              int pixel = fitted.bitmap.getPixel(x, y);
              if (Color.alpha(pixel) < 180) continue;
              if (Color.green(pixel) > 240 && Color.red(pixel) < 15 && Color.blue(pixel) < 15) forehead++;
              if (Color.green(pixel) > 240 && Color.red(pixel) > 240 && Color.blue(pixel) < 15) brows++;
              if (Color.blue(pixel) > 240 && Color.green(pixel) < 15 && Color.red(pixel) < 15) chin++;
            }
          check(forehead > 100 && brows > 100 && chin > 100,
              "full forehead, eyebrows and chin must remain visible in photo and live patches");
        }
      }
      android.graphics.Path clippedOval = new android.graphics.Path();
      clippedOval.addOval(new android.graphics.RectF(60, 50, 240, 420), android.graphics.Path.Direction.CW);
      boolean incompleteRejected = false;
      try (FacePortraitRenderer.FaceLayer ignored = FacePortraitRenderer.faceLayer(base, StageView.sampleRig(),
          completeFace, new float[] {100, 130, 200, 130, 150, 230}, clippedOval, 256)) {
      } catch (IOException expected) { incompleteRejected = true; }
      check(incompleteRejected, "a chin outside the input image must request a complete face, not a cut-off result");
      completeFace.recycle();
      count++;
      check(FaceStyles.EARS.equals(LocalStore.emptyWork("style-test").optString("faceStyle"))
          && FaceStyles.CLASSIC.equals(FaceStyles.of(new JSONObject()))
          && FaceStyles.CLASSIC.equals(FaceStyles.normalize("future-style")),
          "new works default to light ears; old records and unknown ids keep the original face");
      Bitmap stylePhoto = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888);
      stylePhoto.eraseColor(Color.MAGENTA);
      String originalRig = StageView.sampleRig().toString();
      for (String style : new String[] {FaceStyles.EARS, FaceStyles.CURLS, FaceStyles.HOOD}) {
        JSONObject styleRig = FaceStyles.rig(StageView.sampleRig(), new JSONObject().put("source", "sample"), style);
        for (int limit : new int[] {0, 256}) {
          try (FacePortraitRenderer.FaceLayer layer = FacePortraitRenderer.faceLayer(base, styleRig, stylePhoto,
              new float[] {100, 130, 200, 130, 150, 230}, null, limit)) {
            check(layer.headCutY > 0, "known transparent templates replace the original head");
            if (limit > 0) check(layer.bitmap.getWidth() <= limit && layer.bitmap.getHeight() <= limit,
                "portrait-style live patches remain bounded");
            Bitmap styled = Bitmap.createBitmap(base.getWidth(), base.getHeight(), Bitmap.Config.ARGB_8888);
            layer.drawArtwork(new android.graphics.Canvas(styled), base, new android.graphics.Paint(3));
            check(Color.alpha(styled.getPixel(600, 415)) > 200, "portrait covers the old sheep features");
            for (int[] point : new int[][] {{600, 800}, {400, 1250}, {0, 0}})
              check(styled.getPixel(point[0], point[1]) == base.getPixel(point[0], point[1]),
                  "new head styles preserve the outfit, feet and transparent background");
            styled.recycle();
          }
        }
        JSONObject importedRig = FaceStyles.rig(StageView.sampleRig(), new JSONObject().put("source", "import"), style);
        try (FacePortraitRenderer.FaceLayer importedLayer = FacePortraitRenderer.faceLayer(base, importedRig,
            stylePhoto, new float[] {100, 130, 200, 130, 150, 230}, null, 256)) {
          check(importedLayer.headCutY == 0, "unknown imported art keeps its painted background");
        }
      }
      check(StageView.sampleRig().toString().equals(originalRig), "style snapshots do not mutate calibration");
      stylePhoto.recycle(); count++;
      String fixture = arguments == null ? null : arguments.getString("faceFixture");
      if (fixture != null) {
        Bitmap original = android.graphics.BitmapFactory.decodeFile(fixture);
        check(original != null, "optional face fixture is readable");
        String crop = arguments.getString("fixtureCrop");
        if (crop != null) {
          String[] values = crop.split(",");
          Bitmap cropped = Bitmap.createBitmap(original, Integer.parseInt(values[0]), Integer.parseInt(values[1]),
              Integer.parseInt(values[2]), Integer.parseInt(values[3]));
          if (cropped != original) original.recycle();
          original = cropped;
        }
        try (FacePortraitRenderer renderer = new FacePortraitRenderer(getTargetContext())) {
          try (FileOutputStream out = new FileOutputStream(new File(getTargetContext().getCacheDir(), "face-photo-verification.jpg"))) {
            original.compress(Bitmap.CompressFormat.JPEG, 95, out);
          }
          Bitmap realSwap = renderer.replace(base, StageView.sampleRig(), original);
          check(realSwap.getPixel(600, 415) != base.getPixel(600, 415), "actual face detector drives the replacement");
          Bitmap backdrop = StageView.asset(getTargetContext(), "art/newyear-stage.png");
          Bitmap realScene = FacePortraitRenderer.scene(realSwap, backdrop);
          Bitmap realFrame = FacePortraitRenderer.frame(realScene, "", "2026-12-10");
          try (FileOutputStream out = new FileOutputStream(new File(getTargetContext().getCacheDir(), "face-frame-verification.jpg"))) {
            realFrame.compress(Bitmap.CompressFormat.JPEG, 95, out);
          }
          Bitmap contact = Bitmap.createBitmap(1600, 970, Bitmap.Config.ARGB_8888);
          android.graphics.Canvas contactCanvas = new android.graphics.Canvas(contact); contactCanvas.drawColor(0xfff7f1e5);
          android.graphics.Paint contactPaint = new android.graphics.Paint(3);
          contactPaint.setTextAlign(android.graphics.Paint.Align.CENTER); contactPaint.setTextSize(25);
          for (int i = 0; i < FaceStyles.IDS.length; i++) {
            String style = FaceStyles.IDS[i];
            JSONObject styleRig = FaceStyles.rig(StageView.sampleRig(), new JSONObject().put("source", "sample"), style);
            Bitmap styled = renderer.replace(base, styleRig, original);
            if (FaceStyles.CURLS.equals(style)) {
              for (int x = 0; x < styled.getWidth(); x++)
                check(Color.alpha(styled.getPixel(x, 0)) == 0,
                    "large ram horn tips fit inside the saved character without top-edge clipping");
            }
            Bitmap styledScene = FacePortraitRenderer.scene(styled, backdrop);
            contactCanvas.drawBitmap(styledScene, null, new android.graphics.RectF(i * 400, 40, (i + 1) * 400, 440), contactPaint);
            // A larger head detail makes stretching, clipping and accessory placement visible.
            contactCanvas.drawBitmap(styled, new android.graphics.Rect(150, 0, 1050, 720),
                new android.graphics.RectF(i * 400, 465, (i + 1) * 400, 785), contactPaint);
            contactPaint.setColor(0xff382d28);
            contactCanvas.drawText(FaceStyles.NAMES[i], i * 400 + 200, 830, contactPaint);
            contactCanvas.drawText(FaceStyles.CLASSIC.equals(style) ? "原有融合方式" : "单人照片 · 自然比例", i * 400 + 200, 868, contactPaint);
            styled.recycle(); styledScene.recycle();
          }
          try (FileOutputStream out = new FileOutputStream(new File(getTargetContext().getCacheDir(), "portrait-styles-verification.png"))) {
            contact.compress(Bitmap.CompressFormat.PNG, 100, out);
          }
          contact.recycle();
          Bitmap blankFace = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888);
          boolean noFace = false;
          try { renderer.replace(base, StageView.sampleRig(), blankFace); }
          catch (IOException expected) { noFace = true; }
          check(noFace, "no-face input is rejected instead of exporting the raw photo");
          blankFace.recycle(); realSwap.recycle(); backdrop.recycle(); realScene.recycle(); realFrame.recycle();
        }
        // Run the actual per-frame inference and face-only renderer used by the front camera.
        FaceTracker liveTracker = new FaceTracker(getTargetContext());
        try {
          for (int i = 0; i < 3; i++) {
            LiveSample live = liveSample(liveTracker, original.copy(Bitmap.Config.ARGB_8888, false),
                base, StageView.sampleRig());
            check(live.error == null && live.faces == 1 && live.portrait != null,
                "live detector produces a face patch: " + live.error);
            check(live.portrait.bitmap.getWidth() <= 256 && live.portrait.bitmap.getHeight() <= 256,
                "live frames allocate a bounded patch, never a full artwork copy");
            Bitmap preview = base.copy(Bitmap.Config.ARGB_8888, true);
            live.portrait.draw(new android.graphics.Canvas(preview), new android.graphics.Paint(3));
            check(preview.getPixel(600, 415) != base.getPixel(600, 415), "live frame replaces the face");
            for (int[] point : new int[][] {{600, 100}, {600, 250}, {200, 400}, {600, 800}, {400, 1250}, {0, 0}})
              check(preview.getPixel(point[0], point[1]) == base.getPixel(point[0], point[1]),
                  "live preview preserves horns, ears, clothes, feet and alpha");
            if (i == 0) {
              Bitmap stageImage = Bitmap.createBitmap(1200, 1200, Bitmap.Config.ARGB_8888);
              runOnMainSync(() -> {
                StageView liveStage = new StageView(getTargetContext());
                liveStage.artwork(base, StageView.sampleRig());
                liveStage.expression(1, 1, 1, 1);
                liveStage.liveFace(live.portrait);
                check(liveStage.expression.mouth == 0, "live photo must not receive cartoon mouth deformation");
                liveStage.layout(0, 0, 1200, 1200);
                liveStage.draw(new android.graphics.Canvas(stageImage));
                liveStage.clearLiveFace();
              });
              check(live.portrait.bitmap.isRecycled(), "stage releases its previous live patch");
              try (FileOutputStream out = new FileOutputStream(new File(getTargetContext().getCacheDir(), "live-stage-verification.png"))) {
                stageImage.compress(Bitmap.CompressFormat.PNG, 100, out);
              }
              stageImage.recycle();
            } else live.portrait.close();
            preview.recycle();
          }
          for (String style : new String[] {FaceStyles.EARS, FaceStyles.CURLS, FaceStyles.HOOD}) {
            JSONObject styleRig = FaceStyles.rig(StageView.sampleRig(), new JSONObject().put("source", "sample"), style);
            LiveSample live = liveSample(liveTracker, original.copy(Bitmap.Config.ARGB_8888, false), base, styleRig);
            check(live.error == null && live.faces == 1 && live.portrait != null && live.portrait.headCutY > 0,
                "actual offline live detector renders style " + style);
            check(live.portrait.bitmap.getWidth() <= 256 && live.portrait.bitmap.getHeight() <= 256,
                "each live style keeps the bounded allocation");
            live.portrait.close();
          }
          LiveSample unmarked = liveSample(liveTracker, original.copy(Bitmap.Config.ARGB_8888, false), base, null);
          check(unmarked.error == null && unmarked.faces == 1 && unmarked.portrait == null,
              "unmarked outfits never receive a face at guessed coordinates");
          Bitmap twoPeople = Bitmap.createBitmap(original.getWidth() * 2, original.getHeight(), Bitmap.Config.ARGB_8888);
          android.graphics.Canvas pair = new android.graphics.Canvas(twoPeople);
          pair.drawBitmap(original, null, new android.graphics.Rect(0, 0, original.getWidth(), original.getHeight()), null);
          pair.drawBitmap(original, null, new android.graphics.Rect(original.getWidth(), 0,
              original.getWidth() * 2, original.getHeight()), null);
          LiveSample multiple = liveSample(liveTracker, twoPeople, base, StageView.sampleRig());
          if (multiple.portrait != null) multiple.portrait.close();
          check(multiple.error == null && multiple.faces == 2 && multiple.portrait == null,
              "two faces never produce a live portrait: count=" + multiple.faces + ", error=" + multiple.error);
          LiveSample empty = liveSample(liveTracker, Bitmap.createBitmap(384, 512, Bitmap.Config.ARGB_8888),
              base, StageView.sampleRig());
          check(empty.error == null && empty.faces == 0 && empty.portrait == null,
              "lost face clears the live portrait instead of reusing the previous child");
        } finally { liveTracker.close(); }
        count++;
        original.recycle();
        count++;
      }
      File exports = new File(getTargetContext().getCacheDir(), "exports");
      exports.mkdirs();
      File exported = new File(exports, "yang-card-" + System.nanoTime() + ".jpg");
      try {
        try (FileOutputStream out = new FileOutputStream(exported)) {
          base.compress(Bitmap.CompressFormat.JPEG, 90, out);
        }
        android.net.Uri uri = android.net.Uri.parse(
            "content://com.happyyangyear.exports/" + exported.getName());
        check("image/jpeg".equals(getTargetContext().getContentResolver().getType(uri)),
            "shared card reports JPEG MIME type");
        try (InputStream in = getTargetContext().getContentResolver().openInputStream(uri)) {
          check(in.read() == 0xff && in.read() == 0xd8, "shared card can be opened as JPEG");
        }
      } finally { exported.delete(); }
      count++;
      Bitmap pattern = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
      pattern.eraseColor(android.graphics.Color.MAGENTA);
      Bitmap wearMask =
          PatternOutfitRenderer.partAsset(getTargetContext(), "art/sheep-white.png", "-mask");
      Bitmap wearShade =
          PatternOutfitRenderer.partAsset(getTargetContext(), "art/sheep-white.png", "-shade");
      Bitmap outfit = PatternOutfitRenderer.render(base, pattern, true, wearMask, wearShade);
      check(
          outfit.getPixel(335, 990) != base.getPixel(335, 990),
          "body-side wool must receive the pattern; no approximate-path white gap");
      int faceX = base.getWidth() / 2,
          faceY = (int) (base.getHeight() * .30f),
          bodyY = (int) (base.getHeight() * .65f);
      check(
          outfit.getPixel(faceX, faceY) == base.getPixel(faceX, faceY)
              && outfit.getPixel(faceX, bodyY) != base.getPixel(faceX, bodyY)
              && outfit.getPixel(0, 0) == base.getPixel(0, 0),
          "reference updates body pattern, preserves face and transparent outline");
      count++;
      pattern.setPixel(0, 0, android.graphics.Color.BLUE);
      Bitmap single = PatternOutfitRenderer.render(base, pattern, false, wearMask, wearShade);
      check(
          pattern.getPixel(0, 0) == android.graphics.Color.BLUE
              && single.getPixel(faceX, faceY) == base.getPixel(faceX, faceY)
              && base.getPixel(faceX, bodyY) != android.graphics.Color.MAGENTA,
          "single-image mode preserves source reference and original base");
      count++;
      outfit.recycle();
      single.recycle();
      base.recycle();
      pattern.recycle();
      JSONObject maskManifest;
      try (InputStream input = getTargetContext().getAssets().open("art/masks/manifest.json")) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = input.read(buffer)) != -1) bytes.write(buffer, 0, n);
        maskManifest = new JSONObject(bytes.toString("UTF-8"));
      }
      Bitmap referenceArt = StageView.asset(getTargetContext(), "art/newyear-stage.png");
      for (String color : new String[] {"white", "red", "blue"}) {
        String asset = "art/sheep-" + color + ".png";
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        try (InputStream input = getTargetContext().getAssets().open(asset)) {
          byte[] buffer = new byte[8192];
          int n;
          while ((n = input.read(buffer)) != -1) digest.update(buffer, 0, n);
        }
        StringBuilder hash = new StringBuilder();
        for (byte value : digest.digest())
          hash.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
        check(
            hash.toString().equals(maskManifest.getJSONObject(color).getString("source_sha256")),
            "mask must match its exact source asset");
        Bitmap original = StageView.asset(getTargetContext(), asset);
        Bitmap mask = PatternOutfitRenderer.partAsset(getTargetContext(), asset, "-mask");
        Bitmap shade = PatternOutfitRenderer.partAsset(getTargetContext(), asset, "-shade");
        Bitmap dressed = PatternOutfitRenderer.render(original, referenceArt, true, mask, shade);
        for (int[] point : new int[][] {{600, 400}, {200, 880}, {990, 880}, {400, 1250}})
          check(
              dressed.getPixel(point[0], point[1]) == original.getPixel(point[0], point[1]),
              color + " face/hoof/foot must remain unchanged");
        if (color.equals("blue"))
          check(
              dressed.getPixel(240, 570) == original.getPixel(240, 570), "wings remain unchanged");
        try (FileOutputStream out =
            new FileOutputStream(
                new File(getTargetContext().getCacheDir(), "mask-preview-" + color + ".png"))) {
          dressed.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        original.recycle();
        mask.recycle();
        shade.recycle();
        dressed.recycle();
      }
      referenceArt.recycle();
      count++;
      java.util.ArrayList<JSONObject> templates = OutfitTemplates.load(getTargetContext());
      check(templates.size() == 8, "six children's themes and two existing samples are bundled");
      java.util.HashSet<String> templateIds = new java.util.HashSet<>();
      for (JSONObject template : templates) {
        check(templateIds.add(template.getString("id")), "template ids must be unique");
        Bitmap art = StageView.asset(getTargetContext(), template.getString("path"));
        check(art != null && art.hasAlpha() && Color.alpha(art.getPixel(0, 0)) == 0,
            "template artwork must decode and preserve real transparency");
        JSONObject rig = template.getJSONObject("rig");
        check(FacePortraitRenderer.validRig(rig), "template owns usable facial anchors");
        for (String eye : new String[] {"l", "r"}) {
          int pixel = art.getPixel((int)(art.getWidth() * rig.getDouble(eye + "x")),
              (int)(art.getHeight() * rig.getDouble(eye + "y")));
          check(Color.alpha(pixel) > 220 && Color.red(pixel) < 150,
              "facial anchors must land on the actual dark eyes");
        }
        art.recycle();
      }
      count++;
      restored.selectWork(completed);
      String finishedBeforeReset = completed.toString();
      restored.restoreOpening();
      check(completed.toString().equals(finishedBeforeReset)
          && restored.selectedOutfit(restored.current()) == null
          && restored.selectedPhoto(restored.current()) == null,
          "reset from a completed work preserves the whole original and opens a plain lamb");
      int openingCount = restored.people().length();
      restored.restoreOpening();
      check(restored.people().length() == openingCount, "repeated reset does not create empty works");
      JSONObject opening = restored.current();
      opening.getJSONArray("outfits").put(new JSONObject().put("id", "winter-test-outfit"));
      opening.put("selectedOutfit", "winter-test-outfit");
      restored.restoreOpening();
      LocalStore resetReloaded = new LocalStore(context);
      check(resetReloaded.selectedOutfit(resetReloaded.current()) == null
          && resetReloaded.current().getJSONArray("outfits").length() == 1,
          "reset from an unfinished work preserves its wardrobe and survives restart");
      count++;
      JSONObject reuseOwner = restored.current();
      reuseOwner.put("outfits", new JSONArray()
          .put(new JSONObject().put("id", "reuse-red").put("path", "reuse-art.png"))
          .put(new JSONObject().put("id", "reuse-blue").put("path", "reuse-art.png")));
      JSONObject reusedSource = new JSONObject().put("id", "reuse-face").put("path", "reuse-smile.jpg")
          .put("outfitId", "reuse-red").put("captureDate", "2026-12-10").put("faceStyle", FaceStyles.EARS);
      reuseOwner.getJSONArray("photos").put(reusedSource);
      reuseOwner.put("selectedPhoto", "reuse-face").put("selectedOutfit", "reuse-blue");
      String sourceSnapshot = reusedSource.toString();
      check(restored.matchSmileToSelectedOutfit(), "changed outfit reuses the selected smile immediately");
      JSONObject dressed = restored.current(), dressedPhoto = restored.selectedPhoto(dressed);
      check(restored.selectedOutfit(dressed).optString("id").equals("reuse-blue")
          && dressedPhoto.optString("outfitId").equals("reuse-blue")
          && dressedPhoto.optString("path").equals("reuse-smile.jpg")
          && !dressedPhoto.optString("id").equals("reuse-face")
          && dressedPhoto.optString("captureDate").equals("2026-12-10")
          && reusedSource.toString().equals(sourceSnapshot)
          && reuseOwner.optString("selectedOutfit").equals("reuse-red"),
          "new dressed work keeps the face, date and style while preserving the original card");
      check(!restored.matchSmileToSelectedOutfit()
          && new LocalStore(context).selectedPhoto(new LocalStore(context).current()).optString("outfitId").equals("reuse-blue"),
          "repeat opening is idempotent and reused-face selection survives restart");
      File sharedPhoto = restored.media("reuse-smile.jpg");
      try (FileOutputStream output = new FileOutputStream(sharedPhoto)) { output.write(1); }
      reuseOwner.put("photos", new JSONArray());
      restored.deleteMediaIfUnused("reuse-smile.jpg");
      check(sharedPhoto.exists(), "deleting the original does not delete the new work's shared smile");
      dressed.put("photos", new JSONArray());
      restored.deleteMediaIfUnused("reuse-smile.jpg");
      check(!sharedPhoto.exists(), "shared smile is deleted after its last record is removed");
      count++;
      Bitmap ivory = StageView.asset(getTargetContext(), "art/sheep-white.png");
      Bitmap winterLamb = StageView.winterLamb(getTargetContext());
      int oldWool = ivory.getPixel(600, 800), newWool = winterLamb.getPixel(600, 800);
      check(Color.blue(newWool) > Color.blue(oldWool)
          && Color.red(newWool) - Color.blue(newWool) < Color.red(oldWool) - Color.blue(oldWool),
          "opening wool is visibly whiter and less yellow");
      check(winterLamb.getPixel(0, 0) == ivory.getPixel(0, 0)
          && winterLamb.getPixel(600, 415) == ivory.getPixel(600, 415),
          "whitening preserves transparent edges and the peach face");
      Bitmap winterStage = Bitmap.createBitmap(400, 480, Bitmap.Config.ARGB_8888);
      Bitmap festiveStage = Bitmap.createBitmap(400, 480, Bitmap.Config.ARGB_8888);
      runOnMainSync(() -> {
        StageView previewStage = new StageView(getTargetContext());
        previewStage.layout(0, 0, 400, 480);
        previewStage.draw(new android.graphics.Canvas(winterStage));
        previewStage.artwork(ivory, StageView.sampleRig());
        previewStage.draw(new android.graphics.Canvas(festiveStage));
      });
      int snowSky = winterStage.getPixel(200, 10), newYearSky = festiveStage.getPixel(200, 10);
      check(Color.blue(snowSky) > Color.red(snowSky)
          && Color.red(newYearSky) > Color.blue(newYearSky),
          "opening uses cold snow; selecting artwork restores the warm new year background");
      ivory.recycle(); winterLamb.recycle(); winterStage.recycle(); festiveStage.recycle();
      count++;
      CountDownLatch done = new CountDownLatch(1);
      String[] error = {"inference did not complete"};
      int[] faces = {-1};
      FaceTracker tracker = new FaceTracker(getTargetContext());
      Bitmap blank = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888);
      tracker.submit(
          blank,
          (n, j, s, l, r, ms, portrait, e) -> {
            error[0] = e;
            faces[0] = n;
            done.countDown();
          });
      check(done.await(60, TimeUnit.SECONDS), "offline model timeout");
      tracker.close();
      check(error[0] == null && faces[0] == 0, "packaged offline native model: " + error[0]);
      count++;
      result.putString(
          "stream",
          "\nOK ("
              + count
              + " checks): persistence, participant/outfit ownership, media paths, corrupt-data"
              + " protection, coefficients, offline MediaPipe CPU inference.\n");
      result.putInt("passed", count);
      finish(Activity.RESULT_OK, result);
    } catch (Throwable e) {
      result.putString("stream", "\nFAILED after " + count + " checks: " + e + "\n");
      result.putString("failure", e.toString());
      finish(Activity.RESULT_CANCELED, result);
    } finally {
      delete(testRoot);
    }
  }

  private static final class LiveSample {
    int faces;
    String error;
    FacePortraitRenderer.FaceLayer portrait;
  }

  private static LiveSample liveSample(FaceTracker tracker, Bitmap input, Bitmap art, JSONObject rig)
      throws Exception {
    long deadline = android.os.SystemClock.uptimeMillis() + 10000;
    while (!tracker.available() && android.os.SystemClock.uptimeMillis() < deadline) Thread.sleep(5);
    check(tracker.available(), "live inference worker must become available");
    CountDownLatch done = new CountDownLatch(1);
    LiveSample sample = new LiveSample();
    tracker.submit(input, art, rig, (n, j, s, l, r, ms, portrait, error) -> {
      sample.faces = n; sample.error = error; sample.portrait = portrait; done.countDown();
    });
    check(done.await(30, TimeUnit.SECONDS), "live inference timeout");
    return sample;
  }

  private static void check(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  private static void delete(File f) {
    if (f.isDirectory()) {
      File[] children = f.listFiles();
      if (children != null) for (File child : children) delete(child);
    }
    f.delete();
  }
}
