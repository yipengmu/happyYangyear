package com.happyyangyear;

import android.content.Context;
import android.graphics.Bitmap;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import org.json.JSONArray;
import org.json.JSONObject;

/** Offline plates: a work owns its random choice, and each photo snapshots it. */
final class FestiveBackgrounds {
  static final String DEFAULT = "lanterns";
  static final String VERSION = "spring-v1";
  private static final String DIRECTORY = "art/backgrounds/";
  private final ArrayList<JSONObject> entries = new ArrayList<>();

  FestiveBackgrounds(Context context) throws Exception {
    try (InputStream in = context.getAssets().open(DIRECTORY + "catalog.json")) {
      // InputStream.readAllBytes is unavailable on some supported Android runtimes.
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      byte[] buffer = new byte[4096];
      int count;
      while ((count = in.read(buffer)) != -1) bytes.write(buffer, 0, count);
      JSONArray catalog = new JSONArray(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
      for (int i = 0; i < catalog.length(); i++) entries.add(catalog.getJSONObject(i));
    }
    if (entries.isEmpty()) throw new IllegalStateException("春节背景库为空");
  }

  int size() { return entries.size(); }

  String choose(String previous) {
    ArrayList<String> choices = new ArrayList<>();
    for (JSONObject entry : entries) {
      String id = entry.optString("id");
      if (!id.equals(previous)) choices.add(id);
    }
    return choices.isEmpty() ? entries.get(0).optString("id")
        : choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
  }

  static String of(JSONObject work) {
    return work == null ? DEFAULT : work.optString("backgroundId", DEFAULT);
  }

  // Legacy photos retain the lantern theme after another outfit has been selected.
  static String captured(JSONObject photo) { return of(photo); }

  static Bitmap load(Context context, String id) {
    String safeId = id != null && id.matches("[a-z-]+") ? id : DEFAULT;
    Bitmap image = StageView.asset(context, DIRECTORY + safeId + ".png");
    if (image == null && !DEFAULT.equals(safeId)) image = StageView.asset(context, DIRECTORY + DEFAULT + ".png");
    return image != null ? image : StageView.asset(context, "art/newyear-stage.png");
  }
}
