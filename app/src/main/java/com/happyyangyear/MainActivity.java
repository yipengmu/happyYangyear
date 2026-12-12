package com.happyyangyear;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import org.json.*;

public final class MainActivity extends Activity {
  private static final int PAPER = 0xfff7f1e5,
      INK = 0xff382d28,
      RED = 0xffa8342b,
      MUTED = 0xff807362,
      LINE = 0xffe5d9c5;
  private static final int IMPORT_ART = 41,
      CAMERA_PERMISSION = 42,
      REFERENCE_ART = 44,
      IMPORT_FOLDER = 45;
  private LocalStore store;
  private SavedArtwork savedArtwork;
  private NewYearArtwork newYearArtwork;
  private OutfitLibrary outfitLibrary;
  private FrameLayout root;
  private LinearLayout content;
  private StageView stage;
  private TextView cameraStatus;
  private Button shutter;
  private String retakeOwner, animatePhotoId;
  private int portraitGeneration;
  private TextureView texture;
  private CameraController camera;
  private FaceTracker tracker;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService files = Executors.newSingleThreadExecutor();
  private int tab, cameraGeneration;
  private boolean cameraWanted,
      front = true,
      resumed,
      capturing,
      importing,
      exporting;
  private String importOwner;
  private long lastFaceSeen;
  private final ArrayDeque<Long> inferenceTimes = new ArrayDeque<>();
  private final Runnable frames =
      new Runnable() {
        @Override
        public void run() {
          if (!resumed || tab != 1) return;
          if (camera != null
              && camera.ready()
              && texture != null
              && texture.isAvailable()
              && tracker != null
              && tracker.available()) {
            Bitmap frame =
                texture.getBitmap(
                    384, Math.max(128, 384 * texture.getHeight() / Math.max(1, texture.getWidth())));
            if (frame != null) {
              final int generation = cameraGeneration;
              final long frameTime = SystemClock.uptimeMillis();
              tracker.submit(
                  frame,
                  stage.portraitArtwork(),
                  stage.portraitRig(),
                  (faces, jaw, smile, left, right, ms, portrait, error) ->
                      main.post(
                          () -> {
                            if (!resumed
                                || generation != cameraGeneration
                                || stage == null
                                || SystemClock.uptimeMillis() - frameTime > 800) {
                              if (portrait != null) portrait.close();
                              return;
                            }
                            stage.liveFace(portrait);
                            if (error != null) {
                              stage.neutral();
                              status("笑脸跟随暂不可用，仍可拍照");
                              return;
                            }
                            if (faces == 1) {
                              lastFaceSeen = SystemClock.uptimeMillis();
                              // The live photo already contains the real expression; do not warp
                              // its eyes or draw the cartoon mouth over the child's face.
                              inferenceTimes.add(ms);
                              if (inferenceTimes.size() > 120) inferenceTimes.removeFirst();
                              status(portrait != null ? "你变成小羊啦！动动嘴巴，笑一笑" :
                                  (stage.portraitRig() == null ? "在更多中对齐小羊脸部，再试试" : "请看向镜头，露出完整的脸"));
                            } else {
                              stage.neutral();
                              status(faces > 1 ? "画面里有多张脸，请每次一人入镜" : "让一张笑脸进入画面，小羊在等你");
                            }
                          }));
            }
          }
          if (SystemClock.uptimeMillis() - lastFaceSeen > 800 && stage != null) {
            stage.clearLiveFace();
            stage.neutral();
          }
          main.postDelayed(this, 100);
        }
      };

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    try {
      store = new LocalStore(this);
    } catch (Exception e) {
      new AlertDialog.Builder(this)
          .setTitle("活动数据需要检查")
          .setMessage("已有记录不会被覆盖。" + e.getMessage())
          .setPositiveButton("关闭", (d, w) -> finish())
          .setCancelable(false)
          .show();
      return;
    }
    savedArtwork = new SavedArtwork(this, store, () -> render(), () -> save());
    newYearArtwork = new NewYearArtwork(this, store);
    importOwner = getPreferences(0).getString("importOwner", null);
    try {
      for (int i = 0; i < store.people().length(); i++)
        store.ensureCreationDate(store.people().optJSONObject(i));
    } catch (Exception e) {
      error(e);
    }
    if (state != null) {
      tab = state.getInt("tab");
      cameraWanted = state.getBoolean("cameraWanted");
      front = state.getBoolean("front", true);
      retakeOwner = state.getString("retakeOwner");
    }
    tracker = new FaceTracker(getApplicationContext());
    render();
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putInt("tab", tab);
    state.putBoolean("front", front);
    state.putBoolean("cameraWanted", cameraWanted);
    state.putString("retakeOwner", retakeOwner);
  }

  @Override
  protected void onResume() {
    super.onResume();
    resumed = true;
    if (store != null) {
      if (savedArtwork != null) savedArtwork.resume();
      if (tab == 1) startCameraIfWanted();
      main.removeCallbacks(frames);
      main.post(frames);
    }
  }

  @Override
  protected void onPause() {
    resumed = false;
    if (savedArtwork != null) savedArtwork.pause();
    main.removeCallbacks(frames);
    if (store != null) save();
    closeCamera();
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    if (outfitLibrary != null) outfitLibrary.close();
    if (savedArtwork != null) savedArtwork.close();
    if (newYearArtwork != null) newYearArtwork.close();
    if (tracker != null) tracker.close();
    files.shutdown();
    main.removeCallbacksAndMessages(null);
    super.onDestroy();
  }

  @Override
  public void onConfigurationChanged(Configuration c) {
    super.onConfigurationChanged(c);
    if (store != null) render();
  }

  private int dp(float n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  private TextView text(String value, int size, int color) {
    TextView t = new TextView(this);
    t.setText(value);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setLineSpacing(dp(3), 1);
    return t;
  }

  private TextView title(String value, int size) {
    TextView t = text(value, size, INK);
    t.setTypeface(Typeface.create("serif", Typeface.NORMAL));
    return t;
  }

  private GradientDrawable bg(int color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    return d;
  }

  private LinearLayout column() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  private LinearLayout row() {
    LinearLayout l = new LinearLayout(this);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  private void space(LinearLayout parent, int size) {
    View v = new View(this);
    parent.addView(v, new LinearLayout.LayoutParams(1, dp(size)));
  }

  private void add(LinearLayout parent, View child, int height) {
    parent.addView(child, new LinearLayout.LayoutParams(-1, height < 0 ? height : dp(height)));
  }

  private Button button(String value, boolean primary, Runnable action) {
    Button b = new Button(this);
    b.setText(value);
    b.setTextSize(14);
    b.setAllCaps(false);
    b.setTextColor(primary ? 0xfffffbf3 : RED);
    b.setMinHeight(dp(48));
    b.setMinimumHeight(dp(48));
    b.setPadding(dp(12), dp(4), dp(12), dp(4));
    GradientDrawable drawable = bg(primary ? RED : 0xfff0e6d5, 12);
    if (!primary) drawable.setStroke(dp(1), LINE);
    b.setBackground(drawable);
    b.setOnClickListener(v -> action.run());
    return b;
  }

  private void label(LinearLayout parent, String small, String heading) {
    space(parent, 18);
    if (!small.isEmpty()) {
      add(parent, text(small, 11, RED), -2);
      space(parent, 4);
    }
    add(parent, title(heading, 23), -2);
    space(parent, 10);
  }

  private void render() {
    portraitGeneration++;
    closeCamera();
    texture = null;
    cameraStatus = null;
    shutter = null;
    if (!store.current().optString("id").equals(retakeOwner)) retakeOwner = null;
    main.removeCallbacks(frames);
    root = new FrameLayout(this);
    root.setBackgroundColor(PAPER);
    setContentView(root);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
              insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
          return insets;
        });
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    LinearLayout page = column();
    root.addView(page, new FrameLayout.LayoutParams(-1, -1));
    LinearLayout header = column();
    header.setPadding(dp(22), dp(8), dp(22), dp(8));
    LinearLayout brand = row();
    TextView mark = text("羊", 19, 0xfffff5e2);
    mark.setGravity(Gravity.CENTER);
    mark.setBackground(bg(RED, 10));
    brand.addView(mark, new LinearLayout.LayoutParams(dp(38), dp(38)));
    TextView appName = title("  小羊新衣", 26);
    brand.addView(appName, new LinearLayout.LayoutParams(0, -2, 1));
    TextView edition = text("2027\n新年特别篇", 10, RED);
    edition.setGravity(Gravity.END);
    brand.addView(edition);
    add(header, brand, -2);
    add(page, header, -2);
    ScrollView scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setClipToPadding(false);
    int sidePadding = dp(22);
    scroll.setPadding(sidePadding, 0, sidePadding, dp(8));
    content = column();
    scroll.addView(content);
    page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    if (tab == 0) renderWorkshop(scroll);
    else if (tab == 1) renderInteraction(scroll);
    else renderAlbum(scroll);
    LinearLayout nav = row();
    nav.setPadding(dp(14), dp(4), dp(14), dp(4));
    nav.setBackgroundColor(0xfffffaf0);
    String[] tabs = {"01  想象工坊", "02  一起大笑", "03  作品收集"};
    for (int i = 0; i < 3; i++) {
      final int next = i;
      TextView item = text(tabs[i], 13, tab == i ? RED : MUTED);
      item.setGravity(Gravity.CENTER);
      item.setPadding(0, dp(12), 0, dp(12));
      if (tab == i) item.setTypeface(null, Typeface.BOLD);
      item.setContentDescription(tabs[i]);
      item.setOnClickListener(
          v -> {
            save();
            tab = next;
            render();
          });
      nav.addView(item, new LinearLayout.LayoutParams(0, dp(50), 1));
    }
    add(page, nav, -2);
    if (tab == 1) {
      cameraWanted = true;
      startCameraIfWanted();
      main.post(frames);
    }
  }

  private LinearLayout previewHeading(String heading) {
    LinearLayout line = row();
    line.addView(title(heading, 22), new LinearLayout.LayoutParams(0, -2, 1));
    return line;
  }

  /** All tabs share one preview rectangle and the live page's control-height budget. */
  private void addMainPreview(ScrollView viewport, View preview) {
    FrameLayout board = new FrameLayout(this);
    board.setContentDescription("主预览看板");
    board.setBackground(bg(PAPER, 16));
    board.setClipToOutline(true);
    board.addView(preview, new FrameLayout.LayoutParams(-1, -1));
    add(content, board, 300);
    TextView statusMeasure = text("预览状态", 13, MUTED);
    statusMeasure.setLines(2);
    statusMeasure.measure(View.MeasureSpec.makeMeasureSpec(dp(160), View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    final int reserved = dp(48 + 8 + 8 + 44 + 6 + 6 + 52) + statusMeasure.getMeasuredHeight();
    viewport.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      int availableWidth = viewport.getWidth() - viewport.getPaddingLeft() - viewport.getPaddingRight();
      int availableHeight = viewport.getHeight() - viewport.getPaddingTop() - viewport.getPaddingBottom();
      int width = Math.min(availableWidth, Math.max(dp(160), (int) ((availableHeight - reserved) / 1.2f)));
      if (width <= 0) return;
      LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) board.getLayoutParams();
      int height = Math.round(width * 1.2f);
      if (lp.width != width || lp.height != height) {
        lp.width = width; lp.height = height; lp.gravity = Gravity.CENTER_HORIZONTAL;
        board.setLayoutParams(lp);
      }
    });
  }

  private void renderWorkshop(ScrollView viewport) {
    LinearLayout heading = previewHeading("给小羊做件新衣");
    LinearLayout reset = row();
    reset.setGravity(Gravity.CENTER);
    reset.setPadding(dp(6), dp(3), dp(6), dp(3));
    reset.setBackground(bg(0xffe5eef2, 12));
    ImageView lamb = new ImageView(this);
    lamb.setImageResource(R.drawable.ic_poor_lamb);
    lamb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    reset.addView(lamb, new LinearLayout.LayoutParams(dp(26), dp(30)));
    TextView resetLabel = text("可怜小羊羔\n恢复初始", 10, 0xff516e7e);
    resetLabel.setGravity(Gravity.CENTER);
    reset.addView(resetLabel);
    reset.setContentDescription("可怜小羊羔，恢复初始雪景，保留新衣和笑脸作品");
    reset.setTooltipText("恢复白毛小羊和雪景，作品会保留");
    reset.setEnabled(!importing);
    reset.setAlpha(importing ? .5f : 1f);
    reset.setOnClickListener(v -> restoreOpening());
    heading.addView(reset, new LinearLayout.LayoutParams(dp(102), dp(48)));
    add(content, heading, 48);
    space(content, 8);
    stage = new StageView(this);
    applyArtwork(stage, store.current());
    stage.setBackground(bg(PAPER, 20));
    stage.setClipToOutline(true);
    addMainPreview(viewport, stage);
    space(content, 8);
    LinearLayout choices = row();
    Button reference = button(importing ? "正在准备…" : "相册选花纹", false, this::pickReference);
    reference.setEnabled(!importing);
    choices.addView(reference, new LinearLayout.LayoutParams(0, dp(48), 1));
    View gap = new View(this);
    choices.addView(gap, new LinearLayout.LayoutParams(dp(10), 1));
    Button outfit = button("挑一件新衣", false, this::outfitPicker);
    outfit.setEnabled(!importing);
    choices.addView(outfit, new LinearLayout.LayoutParams(0, dp(48), 1));
    add(content, choices, -2);
  }

  private String sourceName(JSONObject outfit) {
    if ("sample".equals(outfit.optString("source"))) return "预置样衣";
    if ("album_pattern".equals(outfit.optString("source"))) return "相册花纹 · 本地试穿";
    if ("seedream".equals(outfit.optString("source")))
      return "AI 生成 · " + outfit.optString("model");
    return "导入作品";
  }

  private void restoreOpening() {
    if (importing || capturing) return;
    try {
      store.restoreOpening();
      retakeOwner = null;
      tab = 0;
      render();
      toast("小羊回到雪地啦，新衣和笑脸作品都保留着");
    } catch (Exception e) { error(e); }
  }

  private void pickReference() {
    if (importing) return;
    JSONObject p = store.current(), selected = store.selectedOutfit(p);
    JSONArray ideas = p.optJSONArray("ideas");
    String ideaId =
        ideas.length() == 0 ? "" : ideas.optJSONObject(ideas.length() - 1).optString("id");
    String base = "art/sheep-white.png";
    if (selected != null && "sample".equals(selected.optString("source"))
        && assetExists("art/masks/" + selected.optString("path").substring(
            selected.optString("path").lastIndexOf('/') + 1).replace(".png", "-mask.png")))
      base = selected.optString("path");
    else if (selected != null && "album_pattern".equals(selected.optString("source")))
      base = selected.optString("baseAsset", "art/sheep-white.png");
    getPreferences(0)
        .edit()
        .putString("referenceOwner", p.optString("id"))
        .putString("referenceIdea", ideaId)
        .putString("referenceBase", base)
        .apply();
    if (Build.VERSION.SDK_INT >= 33) {
      try {
        startActivityForResult(
            new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"), REFERENCE_ART);
        return;
      } catch (ActivityNotFoundException ignored) {
      }
    }
    try {
      startActivityForResult(
          new Intent(Intent.ACTION_PICK)
              .setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*"),
          REFERENCE_ART);
    } catch (ActivityNotFoundException missingGallery) {
      try {
        Intent fallback =
            new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .setType("image/*")
                .addCategory(Intent.CATEGORY_OPENABLE);
        fallback.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        startActivityForResult(fallback, REFERENCE_ART);
      } catch (ActivityNotFoundException unavailable) {
        clearReferenceRequest();
        toast("这台设备没有可用的相册或图片选择器");
      }
    }
  }

  private void clearReferenceRequest() {
    getPreferences(0)
        .edit()
        .remove("referenceOwner")
        .remove("referenceIdea")
        .remove("referenceBase")
        .apply();
  }

  private void retryPattern(JSONObject outfit) {
    if (importing) return;
    try {
      getPreferences(0)
          .edit()
          .putString("referenceOwner", store.current().optString("id"))
          .putString("referenceIdea", outfit.optString("ideaId"))
          .putString("referenceBase", outfit.optString("baseAsset", "art/sheep-white.png"))
          .apply();
      referenceResult(
          RESULT_OK,
          new Intent().setData(Uri.fromFile(store.media(outfit.getString("referencePath")))));
    } catch (Exception e) {
      clearReferenceRequest();
      error(e);
    }
  }

  private void referenceResult(int result, Intent intent) {
    String owner = getPreferences(0).getString("referenceOwner", null);
    String ideaId = getPreferences(0).getString("referenceIdea", "");
    String baseAsset = getPreferences(0).getString("referenceBase", "art/sheep-white.png");
    clearReferenceRequest();
    if (result != RESULT_OK || intent == null || intent.getData() == null || owner == null) return;
    importing = true;
    Uri uri = intent.getData();
    files.execute(
        () -> {
          File copied = null;
          try {
            Bitmap reference = decodeUri(uri, 2048);
            if (reference == null) throw new IOException("无法读取这张照片，请重新选择图片");
            String path = "reference-" + LocalStore.uid() + ".png";
            copied = store.media(path);
            try (FileOutputStream out = new FileOutputStream(copied)) {
              if (!reference.compress(Bitmap.CompressFormat.PNG, 100, out))
                throw new IOException("参考图保存失败");
            }
            main.post(
                () -> {
                  if (isFinishing() || isDestroyed()) {
                    importing = false;
                    return;
                  }
                  previewReference(owner, ideaId, baseAsset, path, reference);
                });
          } catch (Exception e) {
            if (copied != null) copied.delete();
            main.post(
                () -> {
                  importing = false;
                  error(e);
                });
          }
        });
  }

  private void previewReference(
      String owner, String ideaId, String baseAsset, String referencePath, Bitmap reference) {
    Bitmap base = StageView.asset(this, baseAsset);
    if (base == null) {
      importing = false;
      try {
        store.media(referencePath).delete();
      } catch (Exception ignored) {
      }
      toast("基础小羊素材读取失败，请重新选图");
      return;
    }
    Bitmap wearMask = PatternOutfitRenderer.partAsset(this, baseAsset, "-mask");
    Bitmap wearShade = PatternOutfitRenderer.partAsset(this, baseAsset, "-shade");
    if (wearMask == null || wearShade == null) {
      importing = false;
      try {
        store.media(referencePath).delete();
      } catch (Exception ignored) {
      }
      toast("这件新衣暂时无法试穿，请换一件试试");
      return;
    }
    Bitmap[] preview = {PatternOutfitRenderer.render(base, reference, true, wearMask, wearShade)};
    StageView view = new StageView(this);
    view.artwork(preview[0], StageView.sampleRig());
    LinearLayout box = column();
    box.setPadding(dp(16), dp(8), dp(16), dp(8));
    add(box, view, 280);
    Switch repeat = new Switch(this);
    repeat.setText("重复作为花纹");
    repeat.setChecked(true);
    add(box, repeat, 48);
    repeat.setOnCheckedChangeListener(
        (b, checked) -> {
          preview[0] = PatternOutfitRenderer.render(base, reference, checked, wearMask, wearShade);
          view.artwork(preview[0], StageView.sampleRig());
        });
    boolean[] committed = {false};
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle(owner + " · 先看看新衣合不合心意")
            .setView(box)
            .setNegativeButton("取消，不换衣", null)
            .setPositiveButton("就穿这件新衣", null)
            .create();
    dialog.setOnDismissListener(
        d -> {
          importing = false;
          if (!committed[0])
            try {
              store.media(referencePath).delete();
            } catch (Exception ignored) {
            }
        });
    dialog.setOnShowListener(
        d ->
            dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(
                    v -> {
                      referenceSaving(dialog, repeat, true);
                      // Freeze preview settings and ownership before background persistence.
                      Bitmap chosen = preview[0];
                      boolean tile = repeat.isChecked();
                      files.execute(
                          () -> {
                            File output = null;
                            try {
                              String path = "outfit-" + LocalStore.uid() + ".png";
                              output = store.media(path);
                              try (FileOutputStream out = new FileOutputStream(output)) {
                                if (!chosen.compress(Bitmap.CompressFormat.PNG, 100, out))
                                  throw new IOException("新衣保存失败");
                              }
                              main.post(
                                  () -> {
                                    try {
                                      int previousCurrent = store.data.optInt("current"), previousCount = store.people().length();
                                      JSONObject original = store.person(owner);
                                      JSONObject person = store.workForDressing(original);
                                      JSONObject outfit =
                                          newOutfit(person, "相册花纹新衣", "album_pattern", path)
                                              .put("ideaId", ideaId)
                                              .put("referencePath", referencePath)
                                              .put("baseAsset", baseAsset)
                                              .put("repeatPattern", tile)
                                              .put("renderMethod", "local_pattern")
                                              .put("maskVersion", 1)
                                              .put("rig", StageView.sampleRig());
                                      JSONArray versions = person.getJSONArray("outfits");
                                      String previous = person.optString("selectedOutfit");
                                      Object previousBackground = person.opt("backgroundId");
                                      versions.put(outfit);
                                      store.wearOutfit(person, outfit);
                                      if (person != original) store.bindSelectedSmileToOutfit(person);
                                      if (!save()) {
                                        versions.remove(versions.length() - 1);
                                        person.put("selectedOutfit", previous);
                                        person.put("backgroundId", previousBackground);
                                        while (store.people().length() > previousCount) store.people().remove(store.people().length() - 1);
                                        store.data.put("current", previousCurrent);
                                        try {
                                          store.media(path).delete();
                                        } catch (Exception ignored) {
                                        }
                                        referenceSaving(dialog, repeat, false);
                                        return;
                                      }
                                      committed[0] = true;
                                      importing = false;
                                      dialog.dismiss();
                                      render();
                                      toast("新衣穿好了！");
                                    } catch (Exception e) {
                                      referenceSaving(dialog, repeat, false);
                                      error(e);
                                    }
                                  });
                            } catch (Exception e) {
                              if (output != null) output.delete();
                              main.post(
                                  () -> {
                                    referenceSaving(dialog, repeat, false);
                                    error(e);
                                  });
                            }
                          });
                    }));
    dialog.show();
  }

  private void referenceSaving(AlertDialog dialog, Switch repeat, boolean saving) {
    dialog.setCancelable(!saving);
    dialog.setCanceledOnTouchOutside(!saving);
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!saving);
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(saving ? "正在保存新衣…" : "就穿这件新衣");
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!saving);
    repeat.setEnabled(!saving);
  }

  private void outfitPicker() { openOutfitLibrary(false); }

  private void samplePicker() { openOutfitLibrary(false); }

  private void openOutfitLibrary(boolean saved) {
    if (importing) return;
    try {
      if (outfitLibrary != null) outfitLibrary.close();
      outfitLibrary = new OutfitLibrary(this, store, saved, this::wearLibraryOutfit,
          this::importFolder, this::importArtwork);
      outfitLibrary.show();
    } catch (Exception e) { error(e); }
  }

  private boolean wearLibraryOutfit(JSONObject chosen, boolean template) {
    int previousCurrent = store.data.optInt("current"), previousCount = store.people().length();
    JSONObject person = store.current();
    JSONArray outfits = person.optJSONArray("outfits");
    String previousOutfit = person.optString("selectedOutfit");
    Object previousBackground = person.opt("backgroundId");
    boolean added = false;
    try {
      JSONObject original = person;
      person = store.workForDressing(original);
      outfits = person.getJSONArray("outfits");
      previousOutfit = person.optString("selectedOutfit");
      JSONObject outfit = chosen;
      if (template) {
        outfits = person.getJSONArray("outfits");
        previousOutfit = person.optString("selectedOutfit");
        outfit = null;
        for (int i = 0; i < outfits.length(); i++) {
          JSONObject existing = outfits.getJSONObject(i);
          if ("sample".equals(existing.optString("source"))
              && chosen.getString("path").equals(existing.optString("path"))) { outfit = existing; break; }
        }
        if (outfit == null) {
          outfit = newOutfit(person, chosen.getString("name"), "sample", chosen.getString("path"))
              .put("templateId", chosen.getString("id"));
          if (chosen.has("rig")) outfit.put("rig", new JSONObject(chosen.getJSONObject("rig").toString()));
          outfits.put(outfit); added = true;
        }
      }
      store.wearOutfit(person, outfit);
      if (person != original) store.bindSelectedSmileToOutfit(person);
      if (save()) { render(); toast("新衣穿好了！"); return true; }
    } catch (Exception e) { error(e); }
    try {
      if (added) outfits.remove(outfits.length() - 1);
      person.put("selectedOutfit", previousOutfit);
      person.put("backgroundId", previousBackground);
      while (store.people().length() > previousCount) store.people().remove(store.people().length() - 1);
      store.data.put("current", previousCurrent);
    } catch (Exception e) { error(e); }
    return false;
  }

  private JSONObject newOutfit(JSONObject p, String name, String source, String path)
      throws Exception {
    JSONArray ideas = p.getJSONArray("ideas");
    String ideaId =
        ideas.length() == 0 ? "" : ideas.getJSONObject(ideas.length() - 1).optString("id");
    return new JSONObject()
        .put("id", LocalStore.uid())
        .put("name", name)
        .put("source", source)
        .put("path", path)
        .put("ideaId", ideaId)
        .put("createdAt", System.currentTimeMillis());
  }

  private boolean assetExists(String path) {
    try (InputStream in = getAssets().open(path)) {
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  private void chooseOutfit() { openOutfitLibrary(true); }

  private void prepareImport() {
    importOwner = store.current().optString("id");
    getPreferences(0).edit().putString("importOwner", importOwner).apply();
  }

  private void importFolder() {
    if (importing) return;
    prepareImport();
    try {
      Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
      intent.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
      startActivityForResult(intent, IMPORT_FOLDER);
    } catch (ActivityNotFoundException missing) {
      toast("这台设备不支持选择文件夹，请从本地多选图片");
      importArtwork();
    }
  }

  private void importArtwork() {
    if (importing) return;
    prepareImport();
    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    intent.addCategory(Intent.CATEGORY_OPENABLE);
    intent.setType("image/*");
    intent.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    try { startActivityForResult(intent, IMPORT_ART); }
    catch (ActivityNotFoundException missing) { toast("这台设备没有可用的文件选择器"); }
  }

  private void confirmImport(String ownerId, ArrayList<ArtworkImporter.Entry> entries) {
    importing = false;
    render();
    if (entries.isEmpty()) { toast("没有找到可导入的图片，请选择含 PNG、JPEG 或 WebP 的文件夹"); return; }
    new AlertDialog.Builder(this).setTitle("导入 " + entries.size() + " 张新衣图片？")
        .setMessage("未完成的作品继续添加新衣；已有选定笑脸时自动开始下一份作品。导入后再挑选，原图保留，不包含子文件夹。")
        .setNegativeButton("取消", null)
        .setPositiveButton("开始导入", (d, w) -> copyArtwork(ownerId, entries)).show();
  }

  private void copyArtwork(String ownerId, ArrayList<ArtworkImporter.Entry> entries) {
    if (importing) return;
    importing = true;
    final String ideaId;
    try {
      JSONArray ideas = store.person(ownerId).getJSONArray("ideas");
      ideaId = ideas.length() == 0 ? "" : ideas.getJSONObject(ideas.length() - 1).optString("id");
    } catch (Exception e) { importing = false; error(e); return; }
    render();
    files.execute(() -> {
      ArtworkImporter.Batch batch = ArtworkImporter.copy(this, store, entries);
      main.post(() -> {
        importing = false;
        try {
          if (batch.images.isEmpty()) {
            render(); toast("没有成功导入图片，原作品仍保留"); return;
          }
          int previousCurrent = store.data.optInt("current"), previousCount = store.people().length();
          JSONObject person = store.workForImport(store.person(ownerId));
          final String importedOwner = person.optString("id");
          JSONArray outfits = person.getJSONArray("outfits");
          int before = outfits.length(), duplicates = 0;
          for (ArtworkImporter.Copied image : batch.images) {
            boolean exists = false;
            for (int i = 0; i < outfits.length(); i++)
              if (image.hash.equals(outfits.getJSONObject(i).optString("contentHash"))) { exists = true; break; }
            if (exists) { store.media(image.path).delete(); duplicates++; continue; }
            outfits.put(newOutfit(person, image.name, "import", image.path)
                .put("ideaId", importedOwner.equals(ownerId) ? ideaId : "").put("contentHash", image.hash));
          }
          int added = outfits.length() - before;
          if (!save()) {
            while (outfits.length() > before) outfits.remove(outfits.length() - 1);
            while (store.people().length() > previousCount) store.people().remove(store.people().length() - 1);
            store.data.put("current", previousCurrent);
            batch.discard(store);
            render();
            return;
          }
          render();
          new AlertDialog.Builder(this).setTitle("导入完成")
              .setMessage("新增 " + added + " 张，重复 " + duplicates + " 张，无法读取 " + batch.failed + " 张。")
              .setNegativeButton("稍后挑选", null)
              .setPositiveButton("挑选新衣", (d, w) -> {
                if (importedOwner.equals(store.current().optString("id"))) chooseOutfit();
              }).show();
        } catch (Exception e) { batch.discard(store); error(e); render(); }
      });
    });
  }

  @Override
  protected void onActivityResult(int request, int result, Intent intent) {
    super.onActivityResult(request, result, intent);
    if (request == REFERENCE_ART) {
      referenceResult(result, intent);
      return;
    }
    if (request != IMPORT_ART && request != IMPORT_FOLDER) return;
    final String ownerId = importOwner;
    importOwner = null;
    getPreferences(0).edit().remove("importOwner").apply();
    if (result != RESULT_OK || intent == null || ownerId == null) return;
    importing = true;
    render();
    files.execute(() -> {
      try {
        ArrayList<ArtworkImporter.Entry> entries = new ArrayList<>();
        if (request == IMPORT_FOLDER && intent.getData() != null)
          entries = ArtworkImporter.folder(this, intent.getData());
        else if (intent.getClipData() != null) {
          for (int i = 0; i < intent.getClipData().getItemCount(); i++)
            entries.add(ArtworkImporter.entry(this, intent.getClipData().getItemAt(i).getUri()));
        } else if (intent.getData() != null) entries.add(ArtworkImporter.entry(this, intent.getData()));
        final ArrayList<ArtworkImporter.Entry> found = entries;
        main.post(() -> confirmImport(ownerId, found));
      } catch (Exception e) {
        main.post(() -> { importing = false; render(); error(e); });
      }
    });
  }

  private Bitmap decodeUri(Uri uri, int max) throws Exception {
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inJustDecodeBounds = true;
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      BitmapFactory.decodeStream(in, null, options);
    }
    options.inSampleSize = 1;
    while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > max)
      options.inSampleSize *= 2;
    options.inJustDecodeBounds = false;
    Bitmap bitmap;
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      bitmap = BitmapFactory.decodeStream(in, null, options);
    }
    if (bitmap == null) return null;
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      int orientation = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
      Matrix matrix = new Matrix();
      switch (orientation) {
        case 2:
          matrix.setScale(-1, 1);
          break;
        case 3:
          matrix.setRotate(180);
          break;
        case 4:
          matrix.setScale(1, -1);
          break;
        case 5:
          matrix.setRotate(90);
          matrix.postScale(-1, 1);
          break;
        case 6:
          matrix.setRotate(90);
          break;
        case 7:
          matrix.setRotate(270);
          matrix.postScale(-1, 1);
          break;
        case 8:
          matrix.setRotate(270);
          break;
        default:
          break;
      }
      if (!matrix.isIdentity()) {
        Bitmap upright =
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        if (upright != bitmap) bitmap.recycle();
        bitmap = upright;
      }
    } catch (IOException ignored) {
    }
    return bitmap;
  }

  private Bitmap outfitBitmap(JSONObject outfit) {
    if (outfit == null) return StageView.winterLamb(this);
    if ("sample".equals(outfit.optString("source")))
      return StageView.asset(this, outfit.optString("path"));
    try {
      return BitmapFactory.decodeFile(store.media(outfit.optString("path")).getPath());
    } catch (Exception e) {
      return null;
    }
  }

  private void applyArtwork(StageView target, JSONObject p) {
    JSONObject outfit = store.selectedOutfit(p);
    Bitmap bitmap = outfitBitmap(outfit);
    target.artwork(bitmap, outfit == null ? StageView.sampleRig() : outfit.optJSONObject("rig"));
    target.winter(outfit == null);
    target.background(FestiveBackgrounds.of(p));
    target.caption("和小羊一起，留下新年笑脸");
  }

  private void renderInteraction(ScrollView viewport) {
    try {
      if (store.matchSmileToSelectedOutfit()) retakeOwner = null;
    } catch (Exception e) { error(e); }
    JSONObject person = store.current(), selected = store.selectedPhoto(person);
    boolean showingPhoto = selected != null && retakeOwner == null;
    JSONObject worn = showingPhoto ? store.photoOutfit(person, selected) : store.selectedOutfit(person);
    LinearLayout heading = previewHeading("小羊，跟着我笑");
    boolean needsAlignment = worn != null && !FacePortraitRenderer.validRig(worn.optJSONObject("rig"));
    if (selected != null || needsAlignment) {
      Button more = button("更多", false, () -> {});
      more.setEnabled(!capturing);
      more.setOnClickListener(v -> {
        if (capturing) return;
        PopupMenu menu = new PopupMenu(this, more);
        if (needsAlignment) menu.getMenu().add("对齐小羊脸部").setOnMenuItemClickListener(item -> {
          calibrate(worn); return true;
        });
        if (selected != null) {
          menu.getMenu().add("查看笑脸").setOnMenuItemClickListener(item -> {
            photoReview(person.optString("id"), selected); return true;
          });
          if (!showingPhoto) menu.getMenu().add("保留原照片").setOnMenuItemClickListener(item -> {
            retakeOwner = null; render(); return true;
          });
        }
        menu.show();
      });
      heading.addView(more, new LinearLayout.LayoutParams(dp(64), dp(48)));
    }
    add(content, heading, 48);
    space(content, 8);
    stage = new StageView(this);
    String faceStyle = FaceStyles.of(showingPhoto ? selected : person);
    stage.artwork(outfitBitmap(worn), FaceStyles.rig(worn == null ? null : worn.optJSONObject("rig"), worn, faceStyle));
    stage.winter(worn == null);
    stage.background(showingPhoto ? FestiveBackgrounds.captured(selected) : FestiveBackgrounds.of(person));
    stage.setClipToOutline(true);
    stage.setBackground(bg(PAPER, 16));
    FrameLayout scene = new FrameLayout(this);
    scene.setBackground(bg(PAPER, 16));
    scene.setClipToOutline(true);
    scene.addView(stage, new FrameLayout.LayoutParams(-1, -1));
    StageView liveStage = stage;
    ImageView composite = new ImageView(this);
    composite.setScaleType(ImageView.ScaleType.FIT_CENTER);
    composite.setContentDescription("换好笑脸的小羊");
    composite.setVisibility(View.GONE);
    scene.addView(composite, new FrameLayout.LayoutParams(-1, -1));
    FrameLayout pip = new FrameLayout(this);
    pip.setBackground(bg(0xffddcbb1, 12));
    pip.setClipToOutline(true);
    if (showingPhoto) {
      try {
        ImageView photo = new ImageView(this);
        Bitmap bitmap = decodeUri(Uri.fromFile(store.media(selected.optString("path"))), 600);
        if (bitmap == null) throw new IOException("笑脸照片无法读取");
        photo.setImageBitmap(bitmap);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        // Match the front-camera mirror used by the live preview.
        photo.setScaleX(selected.optBoolean("front", false) ? -1f : 1f);
        pip.addView(photo, new FrameLayout.LayoutParams(-1, -1));
      } catch (Exception e) {
        TextView unavailable = text("照片暂时无法显示\n点击重新拍摄", 12, INK);
        unavailable.setGravity(Gravity.CENTER);
        pip.addView(unavailable, new FrameLayout.LayoutParams(-1, -1));
      }
      TextView hint = text("点击换照片", 9, Color.WHITE);
      hint.setSingleLine(true);
      hint.setGravity(Gravity.CENTER);
      hint.setBackgroundColor(0x88000000);
      pip.addView(hint, new FrameLayout.LayoutParams(-1, dp(24), Gravity.BOTTOM));
      pip.setContentDescription("笑脸照片，点击更换");
      pip.setOnClickListener(v -> confirmRetake());
    } else {
      texture = new TextureView(this);
      texture.setContentDescription(front ? "前置相机取景" : "后置相机取景");
      pip.addView(texture, new FrameLayout.LayoutParams(-1, -1));
    }
    FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(dp(88), dp(118), Gravity.END | Gravity.BOTTOM);
    pp.setMargins(0, 0, dp(10), dp(10));
    scene.addView(pip, pp);
    scene.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      int width = Math.min(dp(88), Math.max(dp(48), Math.round((r - l) * .25f)));
      FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) pip.getLayoutParams();
      if (lp.width != width) {
        lp.width = width; lp.height = Math.round(width * 118f / 88f);
        pip.setLayoutParams(lp);
      }
    });
    if (showingPhoto && selected.optString("id").equals(animatePhotoId)) {
      animatePhotoId = null;
      View flash = new View(this);
      flash.setBackgroundColor(Color.WHITE);
      scene.addView(flash, new FrameLayout.LayoutParams(-1, -1));
      flash.setAlpha(.8f);
      flash.animate().alpha(0).setDuration(220).withEndAction(() -> scene.removeView(flash)).start();
      pip.setAlpha(0);
      pip.setScaleX(.88f);
      pip.setScaleY(.88f);
      pip.animate().alpha(1).scaleX(1).scaleY(1).setStartDelay(100).setDuration(320).start();
    }
    scene.setContentDescription("小羊互动预览");
    addMainPreview(viewport, scene);
    space(content, 8);
    LinearLayout styles = row();
    for (int i = 0; i < FaceStyles.IDS.length; i++) {
      final String id = FaceStyles.IDS[i];
      Button choice = button(FaceStyles.NAMES[i], id.equals(faceStyle), () -> {
        if (capturing) return;
        JSONObject record = showingPhoto ? selected : person;
        try {
          String previous = record.optString("faceStyle"), previousLive = person.optString("faceStyle");
          record.put("faceStyle", id); person.put("faceStyle", id);
          if (!save()) { record.put("faceStyle", previous); person.put("faceStyle", previousLive); return; }
          cameraGeneration++;
          liveStage.portraitRig(FaceStyles.rig(worn == null ? null : worn.optJSONObject("rig"), worn, id));
          for (int index = 0; index < styles.getChildCount(); index++) {
            Button option = (Button) styles.getChildAt(index);
            boolean active = FaceStyles.IDS[index].equals(id);
            option.setSelected(active);
            option.setTextColor(active ? 0xfffffbf3 : RED);
            GradientDrawable fill = bg(active ? RED : 0xfff0e6d5, 12);
            if (!active) fill.setStroke(dp(1), LINE);
            option.setBackground(fill);
            option.setContentDescription(FaceStyles.NAMES[index] + (active ? "，已选中" : "，点按试试"));
          }
          if (showingPhoto) loadInteractionPortrait(person, selected, composite, liveStage);
        } catch (Exception e) { error(e); }
      });
      choice.setTextSize(12); choice.setPadding(dp(3), dp(4), dp(3), dp(4));
      choice.setSingleLine(true); choice.setSelected(id.equals(faceStyle)); choice.setEnabled(!capturing);
      choice.setContentDescription(FaceStyles.NAMES[i] + (id.equals(faceStyle) ? "，已选中" : "，点按试试"));
      LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(44), 1);
      if (i > 0) sp.leftMargin = dp(5);
      styles.addView(choice, sp);
    }
    add(content, styles, 44);
    space(content, 6);
    cameraStatus = text(showingPhoto ? "正在把笑脸合到小羊脸上…" :
        (front ? "看向前置镜头，试试变成小羊" : "看向后置镜头，试试变成小羊"), 13, MUTED);
    cameraStatus.setMinLines(2);
    cameraStatus.setMaxLines(2);
    add(content, cameraStatus, -2);
    if (showingPhoto) loadInteractionPortrait(person, selected, composite, liveStage);
    space(content, 6);
    boolean allowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    LinearLayout actions = row();
    Button primary;
    if (showingPhoto) {
      primary = button("去看我的作品 →", true, () -> { tab = 2; render(); });
    } else if (!allowed) {
      primary = button("开启相机", true, this::requestCamera);
    } else if (store.selectedOutfit(store.current()) == null) {
      primary = button("先给小羊选件新衣", true, () -> { tab = 0; render(); });
    } else {
      shutter = button(capturing ? "正在拍摄…" : "拍下笑脸", true, this::capture);
      shutter.setEnabled(!capturing);
      primary = shutter;
    }
    actions.addView(primary, new LinearLayout.LayoutParams(0, dp(52), 1));
    Button secondary = null;
    if (showingPhoto) secondary = button("再拍一张", false, this::confirmRetake);
    if (!showingPhoto && allowed) {
      secondary = button("切换镜头", false, () -> {
        if (capturing) return;
        front = !front;
        cameraGeneration++;
        lastFaceSeen = SystemClock.uptimeMillis();
        secondaryCameraDescription(actions);
        status("正在切换镜头…");
        if (camera != null) camera.switchFacing(front);
        else startCameraIfWanted();
      });
      secondary.setContentDescription(front ? "切换后置摄像头" : "切换前置摄像头");
    }
    if (secondary != null) {
      secondary.setEnabled(!capturing);
      LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(104), dp(52));
      sp.leftMargin = dp(8);
      actions.addView(secondary, sp);
    }
    add(content, actions, 52);
  }

  private void secondaryCameraDescription(LinearLayout actions) {
    if (actions.getChildCount() > 1)
      actions.getChildAt(1).setContentDescription(front ? "切换后置摄像头" : "切换前置摄像头");
  }

  private void loadInteractionPortrait(JSONObject person, JSONObject photo, ImageView composite, StageView preview) {
    final int request = ++portraitGeneration;
    final FrameLayout pageRoot = root;
    final TextView status = cameraStatus;
    status.setText("正在把笑脸合到小羊脸上…");
    newYearArtwork.load(person, photo, (clean, frame, failure) -> {
      if (root != pageRoot || request != portraitGeneration) return;
      if (failure != null) { status.setText(failure); return; }
      files.execute(() -> {
        Bitmap image = NewYearArtwork.preview(clean, 1200);
        main.post(() -> {
          if (root != pageRoot || request != portraitGeneration || isDestroyed()) {
            if (image != null) image.recycle();
            return;
          }
          if (image == null) { status.setText("笑脸暂时无法显示，请重试"); return; }
          composite.setImageBitmap(image);
          composite.setVisibility(View.VISIBLE);
          preview.setVisibility(View.INVISIBLE);
          status.setText("笑脸已合好，点击小照片可以更换");
        });
      });
    });
  }

  private void confirmRetake() {
    final String owner = store.current().optString("id");
    new AlertDialog.Builder(this)
        .setTitle("要更换这张笑脸照片吗？")
        .setMessage("重新打开相机，拍好后再替换。原照片会保留在作品里。")
        .setNegativeButton("保留照片", null)
        .setPositiveButton("重新拍照", (d, w) -> {
          if (!store.current().optString("id").equals(owner) || tab != 1) return;
          retakeOwner = owner;
          front = true;
          render();
        })
        .show();
  }

  private void calibrate(JSONObject outfit) {
    StageView preview = new StageView(this);
    preview.artwork(outfitBitmap(outfit), null);
    AlertDialog dialog = new AlertDialog.Builder(this).setTitle("点一点小羊的眼睛和嘴巴")
        .setView(preview).setNegativeButton("取消", null).create();
    dialog.setOnShowListener(d -> {
      preview.getLayoutParams().height = dp(450);
      preview.requestLayout();
      preview.calibrate(rig -> {
        try {
          outfit.put("rig", rig);
          save();
          dialog.dismiss();
          render();
        } catch (Exception e) { error(e); }
      });
    });
    dialog.show();
  }

  private void requestCamera() {
    cameraWanted = true;
    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
      closeCamera();
      startCameraIfWanted();
    } else requestPermissions(new String[] {Manifest.permission.CAMERA}, CAMERA_PERMISSION);
  }

  @Override
  public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
    super.onRequestPermissionsResult(request, permissions, grants);
    if (request != CAMERA_PERMISSION) return;
    if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
      cameraWanted = true;
      render();
    } else {
      cameraWanted = false;
      status("允许使用相机后，就能拍笑脸了");
      if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA))
        new AlertDialog.Builder(this)
            .setTitle("需要相机权限才能拍笑脸")
            .setMessage("请在系统设置中允许使用相机。")
            .setPositiveButton(
                "打开设置",
                (d, w) ->
                    startActivity(
                        new Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName()))))
            .setNegativeButton("稍后再说", null)
            .show();
    }
  }

  private void startCameraIfWanted() {
    if (!resumed || tab != 1 || !cameraWanted || texture == null || camera != null)
      return;
    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
      status("需要允许相机权限");
      return;
    }
    camera = new CameraController(this, texture, front, this::status);
  }

  private void closeCamera() {
    cameraGeneration++;
    if (camera != null) {
      camera.close();
      camera = null;
    }
    lastFaceSeen = 0;
    if (stage != null) { stage.clearLiveFace(); stage.neutral(); }
  }

  private void status(String message) {
    if (cameraStatus != null) {
      if (message.equals(cameraStatus.getText().toString())) return;
      cameraStatus.setText(message);
      cameraStatus.setOnClickListener(texture == null ? null : v -> requestCamera());
    }
  }

  private void setCapturing(boolean value) {
    capturing = value;
    if (shutter != null) {
      shutter.setEnabled(!value);
      shutter.setText(value ? "正在拍摄…" : "拍下笑脸");
    }
  }

  private void capture() {
    captureSeries(1);
  }

  private void captureSeries(int count) {
    if (capturing) return;
    if (camera == null || !camera.ready()) {
      toast("请先在互动页开启相机并等待预览");
      return;
    }
    if (store.selectedOutfit(store.current()) == null) {
      toast("先给小羊挑一件新衣，再拍照");
      samplePicker();
      return;
    }
    final String owner = store.current().optString("id");
    final String outfitId = store.current().optString("selectedOutfit");
    setCapturing(true);
    captureNext(owner, outfitId, count, new ArrayList<>(), cameraGeneration);
  }

  private void captureNext(
      String owner, String outfitId, int remaining, ArrayList<JSONObject> shots, int generation) {
    if (generation != cameraGeneration || camera == null || !camera.ready() || !resumed) {
      setCapturing(false);
      return;
    }
    final String id = LocalStore.uid();
    final boolean capturedFront = camera.frontFacing();
    final String capturedStyle = FaceStyles.of(store.person(owner));
    final String capturedBackground = FestiveBackgrounds.of(store.person(owner));
    try {
      File target = store.media("smile-" + id + ".jpg");
      camera.capture(
          target,
          (file, error) -> {
            if (error != null) {
              toast(error);
              if (generation == cameraGeneration) finishShots(owner, shots);
              else setCapturing(false);
              return;
            }
            try {
              JSONObject p = store.person(owner);
              JSONObject photo =
                  new JSONObject()
                      .put("id", id)
                      .put("path", file.getName())
                      .put("outfitId", outfitId)
                      .put("backgroundId", capturedBackground)
                      .put("front", capturedFront)
                      .put("faceStyle", capturedStyle)
                      .put("createdAt", System.currentTimeMillis())
                      .put("captureDate", new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()))
                      .put("captureTimezone", TimeZone.getDefault().getID());
              p.getJSONArray("photos").put(photo);
              if (!save()) {
                setCapturing(false);
                return;
              }
              shots.add(photo);
              if (remaining > 1) {
                status("已拍 " + shots.size() + " 张，再笑一个！");
                main.postDelayed(
                    () -> captureNext(owner, outfitId, remaining - 1, shots, generation), 900);
              } else if (generation == cameraGeneration) finishShots(owner, shots);
              else setCapturing(false);
            } catch (Exception e) {
              setCapturing(false);
              error(e);
            }
          });
    } catch (Exception e) {
      setCapturing(false);
      error(e);
    }
  }

  private void finishShots(String owner, ArrayList<JSONObject> shots) {
    setCapturing(false);
    if (shots.isEmpty() || !resumed || tab != 1 || !store.current().optString("id").equals(owner))
      return;
    if (shots.size() == 1) {
      selectSmile(owner, shots.get(0), true);
      return;
    }
    String[] names = new String[shots.size()];
    for (int i = 0; i < names.length; i++) names[i] = "看看第 " + (i + 1) + " 张笑脸";
    new AlertDialog.Builder(this)
        .setTitle("连拍完成，选最开心的一张")
        .setItems(names, (d, n) -> photoReview(owner, shots.get(n)))
        .setNegativeButton("先保留全部，稍后选片", null)
        .show();
  }

  private void selectSmile(String owner, JSONObject photo) {
    selectSmile(owner, photo, false);
  }

  private void selectSmile(String owner, JSONObject photo, boolean openCollection) {
    JSONObject person = store.person(owner);
    String previous = person.optString("selectedPhoto");
    String previousOutfit = person.optString("selectedOutfit");
    int previousCurrent = store.data.optInt("current");
    try {
      store.selectWork(person);
      person.put("selectedPhoto", photo.getString("id"));
      JSONObject capturedOutfit = store.photoOutfit(person, photo);
      if (capturedOutfit != null) person.put("selectedOutfit", capturedOutfit.optString("id"));
      if (!save()) {
        person.put("selectedPhoto", previous);
        person.put("selectedOutfit", previousOutfit);
        store.data.put("current", previousCurrent);
        return;
      }
      retakeOwner = null;
      animatePhotoId = openCollection ? null : photo.optString("id");
      tab = openCollection ? 2 : 1;
      render();
    } catch (Exception e) { error(e); }
  }

  private void photoReview(String owner, JSONObject photo) {
    try {
      ImageView image = new ImageView(this);
      image.setAdjustViewBounds(true);
      image.setScaleType(ImageView.ScaleType.FIT_CENTER);
      Bitmap bitmap = decodeUri(Uri.fromFile(store.media(photo.optString("path"))), 1200);
      image.setImageBitmap(bitmap);
      LinearLayout box = column();
      box.setPadding(dp(20), dp(8), dp(20), dp(8));
      add(box, image, 330);
      space(box, 8);

      new AlertDialog.Builder(this)
          .setTitle("喜欢这张笑脸吗？")
          .setView(box)
          .setPositiveButton(
              "就选这张",
              (d, w) -> {
                selectSmile(owner, photo);
              })
          .setNegativeButton("再拍一张", (d, w) -> {
            tab = 1;
            retakeOwner = owner;
            render();
          })
          .setNeutralButton("删除这张", (d, w) -> deletePhoto(owner, photo))
          .show();
    } catch (Exception e) {
      error(e);
    }
  }

  private void deletePhoto(String owner, JSONObject photo) {
    try {
      JSONObject p = store.person(owner);
      JSONArray list = p.getJSONArray("photos");
      for (int i = list.length() - 1; i >= 0; i--)
        if (list.getJSONObject(i).optString("id").equals(photo.optString("id"))) list.remove(i);
      if (p.optString("selectedPhoto").equals(photo.optString("id"))) p.put("selectedPhoto", "");
      if (save()) {
        store.deleteMediaIfUnused(photo.optString("path"));
        newYearArtwork.clearCache();
      }
      render();
    } catch (Exception e) {
      error(e);
    }
  }

  private void renderAlbum(ScrollView viewport) {
    add(content, previewHeading("我的新年作品"), 48);
    space(content, 8);
    JSONObject current = store.current();
    JSONObject photo = store.selectedPhoto(current);
    if (photo != null) {
      ImageView preview = new ImageView(this);
      preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
      preview.setContentDescription("我的新年数字相框");
      addMainPreview(viewport, preview);
      TextView status = text("正在装裱我的新年作品…", 13, MUTED);
      add(content, status, -2);
      File[] ready = {null};
      space(content, 8);
      Button share = button("保存 / 分享相框图片", true, () -> shareFrame(ready[0]));
      share.setEnabled(false);
      add(content, share, 48);
      FrameLayout pageRoot = root;
      newYearArtwork.load(current, photo, (clean, frame, error) -> {
        if (root != pageRoot) return;
        if (error != null) { status.setText(error); return; }
        preview.setImageBitmap(NewYearArtwork.preview(frame, 1600));
        ready[0] = frame;
        share.setEnabled(true);
        status.setVisibility(View.GONE);
      });
      JSONObject worn = store.photoOutfit(current, photo);
      if (worn != null && !FacePortraitRenderer.validRig(worn.optJSONObject("rig"))) {
        space(content, 10);
        add(content, button("对齐小羊脸部", false, () -> calibrate(worn)), 44);
      }
      space(content, 4);
      LinearLayout actions = row();
      Button select = button("查看笑脸 / 选片", false, () -> photoReview(current.optString("id"), photo));
      Button next = button("继续做一件 →", false, () -> { tab = 0; render(); });
      for (Button action : new Button[] {select, next}) {
        action.setBackgroundColor(Color.TRANSPARENT);
        action.setElevation(0);
        action.setTextSize(13);
        actions.addView(action, new LinearLayout.LayoutParams(0, dp(48), 1));
      }
      add(content, actions, -2);
      if (savedArtwork.hasPortraits()) {
        space(content, 10);
        add(content, button("查看以往纪念照", false, () -> {
          LinearLayout legacy = column();
          legacy.setPadding(dp(16), dp(12), dp(16), dp(12));
          savedArtwork.album(legacy);
          ScrollView scroll = new ScrollView(this);
          scroll.addView(legacy);
          new AlertDialog.Builder(this).setTitle("以往的纪念照").setView(scroll)
              .setNegativeButton("返回", null).show();
        }), 44);
      }
    } else {
      stage = new StageView(this);
      applyArtwork(stage, current);
      addMainPreview(viewport, stage);
      space(content, 12);
      add(content, text("和小羊拍张笑脸，留下新年作品吧", 14, MUTED), -2);
      space(content, 12);
      add(content, button("去拍笑脸", true, () -> { tab = 1; render(); }), 52);
      space(content, 12);
      add(content, button("继续做一件 →", false, () -> { tab = 0; render(); }), 48);
    }
    space(content, 20);
    TreeMap<String, ArrayList<JSONObject>> days = new TreeMap<>(Collections.reverseOrder());
    for (int i = 0; i < store.people().length(); i++) {
      JSONObject work = store.people().optJSONObject(i);
      JSONObject selected = store.selectedPhoto(work);
      if (selected == null) continue;
      days.computeIfAbsent(store.photoDay(selected), key -> new ArrayList<>()).add(work);
    }
    for (Map.Entry<String, ArrayList<JSONObject>> day : days.entrySet()) {
      add(content, text(day.getKey() + " · " + day.getValue().size() + " 份作品", 17, INK), -2);
      space(content, 10);
      ArrayList<JSONObject> works = day.getValue();
      works.sort((a, b) -> Long.compare(store.selectedPhoto(b).optLong("createdAt"),
          store.selectedPhoto(a).optLong("createdAt")));
      for (JSONObject work : works) {
        final JSONObject selected = store.selectedPhoto(work);
        LinearLayout card = row();
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setBackground(bg(0xfffffbf3, 12));
        ImageView thumbnail = new ImageView(this);
        thumbnail.setContentDescription("新年相框作品缩略图");
        thumbnail.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout pageRoot = root;
        newYearArtwork.load(work, selected, (clean, frame, error) -> {
          if (root == pageRoot && error == null) thumbnail.setImageBitmap(NewYearArtwork.preview(frame, 240));
        });
        card.addView(thumbnail, new LinearLayout.LayoutParams(dp(64), dp(76)));
        LinearLayout details = column();
        add(details, text(work.optString("nickname").isEmpty() ? "新年小羊" : work.optString("nickname"), 15, INK), -2);
        long captured = selected.optLong("createdAt");
        add(details, text(captured > 0 ? new java.text.SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(captured)) : "笑脸已拍好", 12, MUTED), -2);
        card.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(text("查看 ›", 13, RED));
        card.setOnClickListener(v -> {
          try { store.selectWork(work); if (save()) render(); }
          catch (Exception e) { error(e); }
        });
        card.setOnLongClickListener(v -> { personActions(work); return true; });
        add(content, card, -2);
        space(content, 8);
      }
    }
    if (days.isEmpty()) add(content, text("拍好并选中笑脸后，作品会按天出现在这里。", 13, MUTED), -2);
    else { space(content, 12); add(content, button("导出作品素材", false, this::confirmExport), 48); }
    ArrayList<JSONObject> unfinished = new ArrayList<>();
    for (int i = 0; i < store.people().length(); i++) {
      JSONObject work = store.people().optJSONObject(i);
      if (store.selectedPhoto(work) == null && (work.optJSONArray("outfits").length() > 0
          || work.optJSONArray("photos").length() > 0 || !work.optString("draft").isEmpty())) unfinished.add(work);
    }
    if (!unfinished.isEmpty()) {
      space(content, 10);
      add(content, button("待完成的作品 · " + unfinished.size(), false, () -> {
        String[] names = new String[unfinished.size()];
        for (int i = 0; i < names.length; i++) {
          JSONObject work = unfinished.get(i), outfit = store.selectedOutfit(work);
          names[i] = !work.optString("draft").trim().isEmpty() ? work.optString("draft")
              : outfit == null ? "已导入的新衣" : outfit.optString("name", "待拍笑脸");
        }
        new AlertDialog.Builder(this).setTitle("继续完成作品").setItems(names, (d, n) -> {
          try { store.selectWork(unfinished.get(n)); if (save()) { tab = 0; render(); } }
          catch (Exception e) { error(e); }
        }).setNegativeButton("返回", null).show();
      }), 48);
    }
  }

  private void shareFrame(File frame) {
    if (frame == null || exporting) return;
    exporting = true;
    files.execute(() -> {
      try {
        File dir = new File(getCacheDir(), "exports");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法保存相框图片");
        File output = new File(dir, "yang-card-" + System.currentTimeMillis() + ".jpg");
        java.nio.file.Files.copy(frame.toPath(), output.toPath());
        main.post(() -> {
          exporting = false;
          if (!resumed || isFinishing() || isDestroyed()) return;
          Uri uri = Uri.parse("content://com.happyyangyear.exports/" + output.getName());
          Intent send = new Intent(Intent.ACTION_SEND).setType("image/jpeg")
              .putExtra(Intent.EXTRA_STREAM, uri)
              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
          send.setClipData(ClipData.newRawUri("新年数字相框", uri));
          startActivity(Intent.createChooser(send, "保存或分享新年相框"));
        });
      } catch (Exception e) {
        main.post(() -> { exporting = false; error(e); });
      }
    });
  }

  private void personActions(JSONObject p) {
    String[] actions = {"打开这份作品", "填写纪念署名", "查看笑脸 / 选片", "修正创作日期", "删除这份作品"};
    new AlertDialog.Builder(this)
        .setTitle("作品选项")
        .setItems(
            actions,
            (d, n) -> {
              if (n == 0) {
                try {
                  store.selectWork(p);
                  save();
                  tab = 0;
                  render();
                } catch (Exception e) {
                  error(e);
                }
              } else if (n == 1) {
                EditText input = new EditText(this);
                input.setSingleLine(true);
                input.setText(p.optString("nickname"));
                input.setHint("可留空，不需要真实姓名");
                new AlertDialog.Builder(this)
                    .setTitle("作品署名（可用昵称）")
                    .setView(input)
                    .setPositiveButton(
                        "保存",
                        (a, b) -> {
                          try {
                            p.put("nickname", input.getText().toString().trim());
                            save();
                            render();
                          } catch (Exception e) {
                            error(e);
                          }
                        })
                    .setNegativeButton("返回", null)
                    .show();
              } else if (n == 2) {
                JSONArray list = p.optJSONArray("photos");
                if (list.length() == 0) {
                  toast("还没有拍笑脸");
                  return;
                }
                String[] choices = new String[list.length()];
                for (int i = 0; i < choices.length; i++)
                  choices[i] =
                      "笑脸 "
                          + (i + 1)
                          + (list.optJSONObject(i)
                                  .optString("id")
                                  .equals(p.optString("selectedPhoto"))
                              ? " · 已选"
                              : "");
                new AlertDialog.Builder(this)
                    .setTitle("选择要查看的笑脸")
                    .setItems(
                        choices, (a, b) -> photoReview(p.optString("id"), list.optJSONObject(b)))
                    .setNegativeButton("返回", null)
                    .show();
              } else if (n == 3) editCreationDate(p);
              else deletePerson(p);
            })
        .setNegativeButton("返回", null)
        .show();
  }

  private void editCreationDate(JSONObject person) {
    java.util.Calendar date = java.util.Calendar.getInstance();
    String saved = person.optString("creationDate");
    if (saved.matches("\\d{4}-\\d{2}-\\d{2}")) {
      String[] parts = saved.split("-");
      date.set(
          Integer.parseInt(parts[0]), Integer.parseInt(parts[1]) - 1, Integer.parseInt(parts[2]));
    }
    new DatePickerDialog(
            this,
            (view, year, month, day) -> {
              try {
                person.put(
                    "creationDate",
                    String.format(java.util.Locale.ROOT, "%04d-%02d-%02d", year, month + 1, day));
                person.put("creationDateSource", "teacher_corrected");
                save();
                render();
              } catch (Exception e) {
                error(e);
              }
            },
            date.get(java.util.Calendar.YEAR),
            date.get(java.util.Calendar.MONTH),
            date.get(java.util.Calendar.DAY_OF_MONTH))
        .show();
  }

  private void deletePerson(JSONObject p) {
    new AlertDialog.Builder(this)
        .setTitle("删除这份作品的本机记录？")
        .setMessage("将删除这份作品的本机创意、新衣和原始笑脸。文件夹中的原图与已导出文件仍保留。此操作无法撤回。")
        .setNegativeButton("保留", null)
        .setPositiveButton(
            "删除",
            (d, w) -> {
              if (importing || capturing || exporting || savedArtwork.busy()) {
                toast("请等待当前保存或导出完成后再删除");
                return;
              }
              try {
                ArrayList<String> paths = new ArrayList<>();
                savedArtwork.clearPerson(p, paths);
                for (String group : new String[] {"outfits", "photos"}) {
                  JSONArray list = p.getJSONArray(group);
                  for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.getJSONObject(i);
                    if (!"sample".equals(item.optString("source")))
                      paths.add(item.optString("path"));
                    if (!item.optString("referencePath").isEmpty())
                      paths.add(item.optString("referencePath"));
                  }
                  p.put(group, new JSONArray());
                }
                p.put("ideas", new JSONArray())
                    .put("draft", "")
                    .put("lastTranscript", "")
                    .put("selectedOutfit", "")
                    .put("selectedPhoto", "")
                    .put("creationDate", "")
                    .put("creationDateSource", "")
                    .put("creationTimezone", "")
                    .put("nickname", "");
                if (save()) {
                  for (String path : paths) store.deleteMediaIfUnused(path);
                  newYearArtwork.clearCache();
                  render();
                }
              } catch (Exception e) {
                error(e);
              }
            })
        .show();
  }

  private void confirmExport() {
    if (exporting) return;
    int selected = 0;
    StringBuilder missing = new StringBuilder();
    for (int i = 0; i < store.people().length(); i++) {
      JSONObject p = store.people().optJSONObject(i);
      if (store.selectedPhoto(p) == null) {
        if (missing.length() > 0) missing.append("、");
        missing.append(p.optString("id"));
      } else selected++;
    }
    if (selected == 0) {
      toast("先拍摄并选中至少一张笑脸，再导出素材");
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("导出 " + selected + " 份作品素材")
        .setMessage(
            "ZIP 包含选中的原始笑脸、新衣、参考图及完整索引，可用于外部制作纪念照。请妥善保管原始照片。")
        .setNegativeButton("返回补齐", null)
        .setPositiveButton("导出已有素材", (d, w) -> export())
        .show();
  }

  private void export() {
    exporting = true;
    final JSONObject snapshot;
    try {
      snapshot = new JSONObject(store.data.toString());
    } catch (Exception e) {
      exporting = false;
      error(e);
      return;
    }
    files.execute(
        () -> {
          try {
            File dir = new File(getCacheDir(), "exports");
            if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法建立导出目录");
            File zipFile = new File(dir, "yang-materials-" + System.currentTimeMillis() + ".zip");
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(zipFile))) {
              StringBuilder csv =
                  new StringBuilder(
                      "\ufeffparticipant_id,nickname,confirmed_ideas,selected_outfit,selected_smile,creation_date,gift_caption,final_portrait_status\n");
              JSONArray people = snapshot.getJSONArray("participants");
              for (int i = 0; i < people.length(); i++) {
                JSONObject p = people.getJSONObject(i);
                JSONObject photo = find(p.getJSONArray("photos"), p.optString("selectedPhoto"));
                JSONObject outfit = find(p.getJSONArray("outfits"), p.optString("selectedOutfit"));
                String prefix = "participants/" + p.optString("id") + "/";
                String smilePath =
                    photo == null ? "" : prefix + "smile-" + photo.getString("id") + ".jpg";
                String outfitPath =
                    outfit == null ? "" : prefix + "outfit-" + outfit.getString("id") + ".png";
                if (photo != null)
                  try (InputStream in = new FileInputStream(store.media(photo.getString("path")))) {
                    zip(zip, smilePath, in);
                  }
                if (outfit != null)
                  try (InputStream in =
                      "sample".equals(outfit.optString("source"))
                          ? getAssets().open(outfit.getString("path"))
                          : new FileInputStream(store.media(outfit.getString("path")))) {
                    zip(zip, outfitPath, in);
                  }
                if (outfit != null && !outfit.optString("referencePath").isEmpty())
                  try (InputStream in =
                      new FileInputStream(store.media(outfit.getString("referencePath")))) {
                    zip(zip, prefix + "reference-" + outfit.getString("id") + ".png", in);
                  }
                csv.append(csv(p.optString("id")))
                    .append(',')
                    .append(csv(p.optString("nickname")))
                    .append(',')
                    .append(p.getJSONArray("ideas").length())
                    .append(',')
                    .append(csv(outfitPath))
                    .append(',')
                    .append(csv(smilePath))
                    .append(',')
                    .append(csv(p.optString("creationDate")))
                    .append(',')
                    .append(csv("我的第一次AI小羊创作"))
                    .append(",external_workflow\n");
              }
              zip(
                  zip,
                  "index.csv",
                  new ByteArrayInputStream(csv.toString().getBytes(StandardCharsets.UTF_8)));
              zip(
                  zip,
                  "activity.json",
                  new ByteArrayInputStream(snapshot.toString(2).getBytes(StandardCharsets.UTF_8)));
              zip(
                  zip,
                  "说明.txt",
                  new ByteArrayInputStream(
                      "此包包含选中的原始笑脸、新衣和完整编号索引，可用于外部制作纪念照。本版本不在线生图、不上传素材。索引中的 external_workflow 表示后续在外部制作；未选片参与者仍列在索引中。请妥善保管；从 App 删除不会撤回已导出的文件。"
                          .getBytes(StandardCharsets.UTF_8)));
            }
            main.post(
                () -> {
                  exporting = false;
                  Intent send = new Intent(Intent.ACTION_SEND);
                  send.setType("application/zip");
                  Uri uri = Uri.parse("content://com.happyyangyear.exports/" + zipFile.getName());
                  send.putExtra(Intent.EXTRA_STREAM, uri);
                  send.setClipData(ClipData.newRawUri("采集素材", uri));
                  send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                  startActivity(Intent.createChooser(send, "保存或发送本地采集素材"));
                });
          } catch (Exception e) {
            main.post(
                () -> {
                  exporting = false;
                  error(e);
                });
          }
        });
  }

  private static JSONObject find(JSONArray list, String id) {
    for (int i = 0; i < list.length(); i++)
      if (list.optJSONObject(i).optString("id").equals(id)) return list.optJSONObject(i);
    return null;
  }

  private static String csv(String value) {
    if (!value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0) value = "'" + value;
    return "\"" + value.replace("\"", "\"\"") + "\"";
  }

  private static void zip(ZipOutputStream zip, String path, InputStream in) throws IOException {
    zip.putNextEntry(new ZipEntry(path));
    byte[] buffer = new byte[16384];
    int length;
    while ((length = in.read(buffer)) != -1) zip.write(buffer, 0, length);
    zip.closeEntry();
  }

  private boolean save() {
    try {
      store.save();
      return true;
    } catch (Exception e) {
      error(e);
      return false;
    }
  }

  private void error(Exception e) {
    if (isFinishing() || isDestroyed()) return;
    new AlertDialog.Builder(this)
        .setTitle("这一步未完成")
        .setMessage(e.getMessage() == null ? "请返回重试，已有记录仍保留。" : e.getMessage())
        .setPositiveButton("知道了", null)
        .show();
  }

  private void toast(String s) {
    Toast.makeText(this, s, Toast.LENGTH_LONG).show();
  }
}
