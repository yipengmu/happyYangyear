package com.happyyangyear;

import android.content.Context;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bundled, offline templates. Each artwork owns its facial anchors. */
final class OutfitTemplates {
  static ArrayList<JSONObject> load(Context context) throws Exception {
    JSONArray catalog;
    try (InputStream in = context.getAssets().open("art/outfits/catalog.json")) {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      byte[] buffer = new byte[8192]; int size;
      while ((size = in.read(buffer)) != -1) bytes.write(buffer, 0, size);
      catalog = new JSONArray(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
    }
    ArrayList<JSONObject> result = new ArrayList<>();
    for (int i = 0; i < catalog.length(); i++) {
      JSONObject item = catalog.getJSONObject(i);
      // Do not advertise a template whose artwork is missing from this build.
      try (InputStream ignored = context.getAssets().open(item.getString("path"))) {
        result.add(item);
      }
    }
    return result;
  }
}
