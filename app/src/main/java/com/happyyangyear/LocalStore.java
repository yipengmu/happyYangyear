package com.happyyangyear;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** One adult-managed, private local activity. All writes happen on the UI thread. */
final class LocalStore {
  final File root;
  final JSONObject data;
  private final AtomicFile file;
  private final FestiveBackgrounds backgrounds;

  LocalStore(Context context) throws Exception {
    backgrounds = new FestiveBackgrounds(context);
    root = new File(context.getFilesDir(), "activity");
    if (!root.exists() && !root.mkdirs()) throw new IOException("无法建立活动目录");
    file = new AtomicFile(new File(root, "activity.json"));
    if (file.getBaseFile().exists() || new File(root, "activity.json.bak").exists()) {
      try (InputStream in = file.openRead()) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int length;
        while ((length = in.read(buffer)) != -1) bytes.write(buffer, 0, length);
        data = new JSONObject(bytes.toString(StandardCharsets.UTF_8.name()));
        if (data.getInt("schema") != 1 || data.getJSONArray("participants").length() == 0)
          throw new IOException("活动文件格式不兼容，请保留数据并联系开发者");
      }
    } else {
      data = new JSONObject();
      data.put("schema", 1)
          .put("id", "yang-" + System.currentTimeMillis())
          .put("title", "小羊的新年衣橱")
          .put("current", 0);
      JSONArray people = new JSONArray();
      people.put(emptyWork("001"));
      data.put("participants", people);
      save();
    }
  }

  static JSONObject emptyWork(String id) throws Exception {
    return new JSONObject().put("id", id).put("nickname", "").put("creationDate", "")
        .put("faceStyle", FaceStyles.EARS).put("draft", "").put("ideas", new JSONArray()).put("outfits", new JSONArray())
        .put("photos", new JSONArray()).put("selectedOutfit", "").put("selectedPhoto", "");
  }

  JSONObject workForImport(JSONObject original) throws Exception {
    if (selectedPhoto(original) == null) return original;
    int maximum = 0;
    for (int i = 0; i < people().length(); i++) {
      try { maximum = Math.max(maximum, Integer.parseInt(people().getJSONObject(i).getString("id"))); }
      catch (NumberFormatException ignored) { }
    }
    JSONObject next = emptyWork(String.format(Locale.ROOT, "%03d", maximum + 1));
    people().put(next);
    data.put("current", people().length() - 1);
    return next;
  }

  JSONObject workForDressing(JSONObject original) throws Exception {
    JSONObject photo = selectedPhoto(original);
    if (photo == null) return original;
    JSONObject next = workForImport(original);
    next.put("outfits", new JSONArray(original.getJSONArray("outfits").toString()));
    next.put("selectedOutfit", original.optString("selectedOutfit"))
        .put("nickname", original.optString("nickname")).put("faceStyle", FaceStyles.of(photo))
        .put("backgroundId", FestiveBackgrounds.of(original));
    JSONObject reused = new JSONObject(photo.toString()).put("id", uid())
        .put("reusedFromPhoto", photo.optString("id"));
    next.getJSONArray("photos").put(reused);
    next.put("selectedPhoto", reused.getString("id"));
    return next;
  }

  void bindSelectedSmileToOutfit(JSONObject person) throws Exception {
    JSONObject photo = selectedPhoto(person);
    if (photo != null) photo.put("outfitId", person.optString("selectedOutfit"))
        .put("backgroundId", FestiveBackgrounds.of(person));
  }

  /** Only explicit wear confirmation draws a background; browsing never changes it. */
  void wearOutfit(JSONObject work, JSONObject outfit) throws Exception {
    work.put("selectedOutfit", outfit.getString("id"));
    work.put("backgroundId", backgrounds.choose(FestiveBackgrounds.of(work)));
  }

  /** Repair legacy selections as they enter the interaction page. New selections fork before editing. */
  boolean matchSmileToSelectedOutfit() throws Exception {
    JSONObject original = current(), photo = selectedPhoto(original), outfit = selectedOutfit(original);
    if (photo == null || outfit == null) return false;
    JSONObject captured = photoOutfit(original, photo);
    if (captured == null || (captured.optString("id").equals(outfit.optString("id"))
        && FestiveBackgrounds.captured(photo).equals(FestiveBackgrounds.of(original)))) return false;
    int oldCurrent = data.optInt("current"), oldCount = people().length();
    String selected = original.optString("selectedOutfit");
    Object previousBackground = original.opt("backgroundId");
    try {
      JSONObject next = workForDressing(original);
      // Keep the wardrobe available. Files are immutable and shared until their last reference is removed.
      bindSelectedSmileToOutfit(next);
      original.put("selectedOutfit", captured.optString("id"));
      original.put("backgroundId", FestiveBackgrounds.captured(photo));
      save();
      return true;
    } catch (Exception error) {
      original.put("selectedOutfit", selected);
      original.put("backgroundId", previousBackground);
      while (people().length() > oldCount) people().remove(people().length() - 1);
      data.put("current", oldCurrent);
      throw error;
    }
  }

  void deleteMediaIfUnused(String path) throws IOException {
    if (!path.isEmpty() && !references(data, path)) media(path).delete();
  }

  private static boolean references(Object value, String path) {
    if (value instanceof JSONObject) {
      JSONObject object = (JSONObject)value;
      java.util.Iterator<String> keys = object.keys();
      while (keys.hasNext()) {
        String key = keys.next(); Object item = object.opt(key);
        if (("path".equals(key) || "referencePath".equals(key) || "resultPath".equals(key)) && path.equals(item)) return true;
        if ((item instanceof JSONObject || item instanceof JSONArray) && references(item, path)) return true;
      }
    } else if (value instanceof JSONArray) {
      JSONArray array = (JSONArray)value;
      for (int i = 0; i < array.length(); i++) if (references(array.opt(i), path)) return true;
    }
    return false;
  }

  void selectWork(JSONObject work) throws Exception {
    for (int i = 0; i < people().length(); i++)
      if (work.optString("id").equals(people().getJSONObject(i).optString("id"))) {
        data.put("current", i); return;
      }
    throw new IllegalArgumentException("作品不存在");
  }

  /** Keep completed works intact; unfinished works retain their wardrobe and creative history. */
  void restoreOpening() throws Exception {
    JSONObject original = current();
    int previousCurrent = data.optInt("current"), previousCount = people().length();
    String previousOutfit = original.optString("selectedOutfit");
    Object previousBackground = original.opt("backgroundId");
    try {
      JSONObject opening = workForImport(original);
      opening.put("selectedOutfit", "");
      opening.remove("backgroundId");
      save();
    } catch (Exception error) {
      original.put("selectedOutfit", previousOutfit);
      original.put("backgroundId", previousBackground);
      while (people().length() > previousCount) people().remove(people().length() - 1);
      data.put("current", previousCurrent);
      throw error;
    }
  }

  String photoDay(JSONObject photo) {
    if (!photo.optString("captureDate").isEmpty()) return photo.optString("captureDate");
    long time = photo.optLong("createdAt");
    return time > 0 ? new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(time)) : "日期未知";
  }

  boolean confirmIdea(JSONObject person, String words, long now) throws Exception {
    JSONArray ideas = person.getJSONArray("ideas");
    if (ideas.length() > 0
        && ideas.getJSONObject(ideas.length() - 1).optString("text").equals(words)) return false;
    ideas.put(
        new JSONObject()
            .put("id", uid())
            .put("text", words)
            .put("lastTranscript", person.optString("lastTranscript"))
            .put("prompt", CreativePrompt.from(words))
            .put("createdAt", now));
    ensureCreationDate(person);
    return true;
  }

  void ensureCreationDate(JSONObject person) throws Exception {
    if (!person.optString("creationDate").isEmpty()) return;
    JSONArray ideas = person.getJSONArray("ideas");
    if (ideas.length() == 0) return;
    long first = ideas.getJSONObject(0).optLong("createdAt");
    if (first <= 0) return;
    person.put(
        "creationDate", new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(first)));
    person.put("creationTimezone", java.util.TimeZone.getDefault().getID());
    person.put("creationDateSource", "first_confirmed_idea");
  }

  void save() throws IOException {
    FileOutputStream out = null;
    try {
      out = file.startWrite();
      out.write(data.toString().getBytes(StandardCharsets.UTF_8));
      file.finishWrite(out);
    } catch (Exception e) {
      if (out != null) file.failWrite(out);
      throw new IOException("保存失败，请勿退出：" + e.getMessage(), e);
    }
  }

  JSONArray people() {
    return data.optJSONArray("participants");
  }

  JSONObject current() {
    return people().optJSONObject(Math.max(0, Math.min(people().length() - 1, data.optInt("current"))));
  }

  JSONObject person(String id) {
    for (int i = 0; i < people().length(); i++) {
      JSONObject p = people().optJSONObject(i);
      if (p.optString("id").equals(id)) return p;
    }
    throw new IllegalArgumentException("参与者已不存在");
  }

  static String uid() {
    return UUID.randomUUID().toString();
  }

  static String name(JSONObject p) {
    return p.optString("nickname").trim().isEmpty()
        ? "小羊新衣作品"
        : p.optString("nickname");
  }

  JSONObject selectedOutfit(JSONObject p) {
    JSONArray list = p.optJSONArray("outfits");
    for (int i = 0; i < list.length(); i++) {
      JSONObject item = list.optJSONObject(i);
      if (item.optString("id").equals(p.optString("selectedOutfit"))) return item;
    }
    return null;
  }

  JSONObject selectedPhoto(JSONObject p) {
    JSONArray list = p.optJSONArray("photos");
    for (int i = 0; i < list.length(); i++) {
      JSONObject item = list.optJSONObject(i);
      if (item.optString("id").equals(p.optString("selectedPhoto"))) return item;
    }
    return null;
  }

  // A smile belongs to the outfit worn when it was captured, even after selecting another outfit.
  JSONObject photoOutfit(JSONObject p, JSONObject photo) {
    String id = photo.optString("outfitId");
    if (id.isEmpty()) return selectedOutfit(p); // Compatibility with early local captures.
    JSONArray outfits = p.optJSONArray("outfits");
    for (int i = 0; i < outfits.length(); i++)
      if (id.equals(outfits.optJSONObject(i).optString("id"))) return outfits.optJSONObject(i);
    return null;
  }

  int count(String array) {
    int count = 0;
    for (int i = 0; i < people().length(); i++)
      if (people().optJSONObject(i).optJSONArray(array).length() > 0) count++;
    return count;
  }

  File media(String relative) throws IOException {
    File f = new File(root, relative).getCanonicalFile();
    if (!f.toPath().startsWith(root.getCanonicalFile().toPath())
        || f.equals(root.getCanonicalFile())) throw new IOException("无效的素材路径");
    return f;
  }
}
