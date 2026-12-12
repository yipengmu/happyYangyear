package com.happyyangyear;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.concurrent.*;
import org.json.JSONObject;

/** A virtualized, image-first wardrobe. Browsing and previewing never change stored selection. */
final class OutfitLibrary {
  interface Selection { boolean wear(JSONObject outfit, boolean template); }
  private static final int PAPER = 0xfff7f1e5, INK = 0xff382d28, RED = 0xffa8342b;
  private final Activity activity;
  private final LocalStore store;
  private final Selection selection;
  private final Dialog dialog;
  private final ExecutorService images = Executors.newSingleThreadExecutor();
  private final Handler main = new Handler(Looper.getMainLooper());
  private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
    @Override protected int sizeOf(String key, Bitmap image) { return image.getByteCount(); }
  };
  private final ArrayList<JSONObject> templates;
  private final ArrayList<JSONObject> saved = new ArrayList<>();
  private final GridView grid;
  private final TextView count;
  private final Button templateTab, savedTab;
  private ArrayList<JSONObject> displayed;
  private boolean templateMode, closed;
  private AlertDialog preview;

  OutfitLibrary(Activity activity, LocalStore store, boolean showSaved, Selection selection,
      Runnable importFolder, Runnable importImages) throws Exception {
    this.activity = activity; this.store = store; this.selection = selection;
    templates = OutfitTemplates.load(activity);
    org.json.JSONArray list = store.current().getJSONArray("outfits");
    for (int i = list.length() - 1; i >= 0; i--) saved.add(list.getJSONObject(i));
    dialog = new Dialog(activity);
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    LinearLayout page = column(); page.setPadding(dp(18), dp(12), dp(18), dp(16));
    page.setBackground(background(PAPER, 22, 0));
    LinearLayout heading = new LinearLayout(activity); heading.setGravity(Gravity.CENTER_VERTICAL);
    TextView title = text("小羊的新衣橱", 24, INK);
    title.setTypeface(Typeface.create("serif", Typeface.NORMAL));
    heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
    Button close = button("返回", false); close.setOnClickListener(v -> dialog.dismiss());
    heading.addView(close, new LinearLayout.LayoutParams(dp(64), dp(48))); page.addView(heading);
    TextView hint = text("挑一件喜欢的，穿上新的想象", 13, 0xff807362);
    hint.setPadding(0, dp(4), 0, dp(16)); page.addView(hint);
    LinearLayout tabs = new LinearLayout(activity);
    templateTab = button("主题模板", true); savedTab = button("我的新衣", false);
    tabs.addView(templateTab, new LinearLayout.LayoutParams(0, dp(48), 1));
    LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, dp(48), 1); second.leftMargin = dp(8);
    tabs.addView(savedTab, second); page.addView(tabs);
    count = text("", 12, 0xff807362); count.setPadding(0, dp(12), 0, dp(10)); page.addView(count);
    FrameLayout body = new FrameLayout(activity);
    grid = new GridView(activity);
    grid.setNumColumns(activity.getResources().getConfiguration().screenWidthDp >= 600 ? 3 : 2);
    grid.setHorizontalSpacing(dp(10)); grid.setVerticalSpacing(dp(12));
    grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH); grid.setClipToPadding(false);
    grid.setPadding(0, 0, 0, dp(10));
    body.addView(grid, new FrameLayout.LayoutParams(-1, -1));
    TextView empty = text("还没有保存的新衣\n可以先挑主题模板，或导入喜欢的小羊图片", 15, 0xff807362);
    empty.setGravity(Gravity.CENTER); empty.setPadding(dp(16), 0, dp(16), 0);
    body.addView(empty, new FrameLayout.LayoutParams(-1, -1)); grid.setEmptyView(empty);
    page.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
    TextView imports = text("把喜欢的新衣放进衣橱", 12, 0xff807362);
    imports.setPadding(0, dp(10), 0, dp(8)); page.addView(imports);
    LinearLayout actions = new LinearLayout(activity);
    Button folder = button("从文件夹导入新衣", false), local = button("本地多选图片", false);
    actions.addView(folder, new LinearLayout.LayoutParams(0, dp(48), 1));
    LinearLayout.LayoutParams localParams = new LinearLayout.LayoutParams(0, dp(48), 1); localParams.leftMargin = dp(8);
    actions.addView(local, localParams); page.addView(actions);
    folder.setOnClickListener(v -> { dialog.dismiss(); importFolder.run(); });
    local.setOnClickListener(v -> { dialog.dismiss(); importImages.run(); });
    templateTab.setOnClickListener(v -> display(true)); savedTab.setOnClickListener(v -> display(false));
    dialog.setContentView(page);
    dialog.setOnDismissListener(d -> {
      closed = true; if (preview != null) preview.dismiss(); images.shutdownNow(); cache.evictAll();
    });
    dialog.setOwnerActivity(activity);
    display(!showSaved);
  }

  void show() {
    dialog.show();
    Window window = dialog.getWindow();
    if (window != null) {
      window.setBackgroundDrawableResource(android.R.color.transparent);
      window.setLayout((int)(activity.getResources().getDisplayMetrics().widthPixels * .94f),
          (int)(activity.getResources().getDisplayMetrics().heightPixels * .86f));
    }
  }

  void close() { dialog.dismiss(); }

  private void display(boolean templates) {
    templateMode = templates; displayed = templates ? this.templates : saved;
    templateTab.setBackground(background(templates ? RED : 0xffefe5d4, 12, 0));
    templateTab.setTextColor(templates ? Color.WHITE : RED);
    savedTab.setBackground(background(templates ? 0xffefe5d4 : RED, 12, 0));
    savedTab.setTextColor(templates ? RED : Color.WHITE);
    templateTab.setSelected(templates); savedTab.setSelected(!templates);
    count.setText(activity.getString(templates ? R.string.outfit_template_count : R.string.outfit_saved_count, displayed.size()));
    grid.setAdapter(new Cards());
  }

  private final class Cards extends BaseAdapter {
    public int getCount() { return displayed.size(); }
    public JSONObject getItem(int index) { return displayed.get(index); }
    public long getItemId(int index) { return index; }
    public View getView(int index, View reused, ViewGroup parent) {
      JSONObject outfit = getItem(index); boolean template = templateMode;
      LinearLayout card = reused instanceof LinearLayout ? (LinearLayout)reused : column();
      if (card.getChildCount() == 0) {
        card.setPadding(dp(8), dp(8), dp(8), dp(8));
        ImageView image = new ImageView(activity); image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(image, new LinearLayout.LayoutParams(-1, dp(150)));
        TextView name = text("", 15, INK); name.setGravity(Gravity.CENTER); name.setMaxLines(2);
        card.addView(name, new LinearLayout.LayoutParams(-1, dp(44)));
        TextView tag = text("", 11, RED); tag.setGravity(Gravity.CENTER);
        card.addView(tag, new LinearLayout.LayoutParams(-1, dp(22)));
      }
      JSONObject worn = store.selectedOutfit(store.current());
      boolean selected = worn != null && (template ? "sample".equals(worn.optString("source"))
          && outfit.optString("path").equals(worn.optString("path"))
          : outfit.optString("id").equals(worn.optString("id")));
      card.setBackground(background(selected ? 0xfffff0df : 0xfffffcf5, 16, selected ? RED : 0xffe5d9c5));
      ((TextView)card.getChildAt(1)).setText(outfit.optString("name"));
      ((TextView)card.getChildAt(2)).setText(selected ? "✓ 正在穿" : template ? outfit.optString("theme", "主题模板") : "已保存");
      card.setContentDescription(outfit.optString("name") + (selected ? "，正在穿" : "，点按预览"));
      card.setFocusable(true); card.setSelected(selected);
      ImageView image = (ImageView)card.getChildAt(0);
      String key = (template ? "asset:" : outfit.optString("source") + ":") + outfit.optString("path");
      image.setTag(key); image.setImageBitmap(cache.get(key));
      if (cache.get(key) == null) images.execute(() -> {
        Bitmap bitmap = decode(outfit, template, 400);
        if (bitmap != null && !closed) cache.put(key, bitmap);
        main.post(() -> { if (!closed && key.equals(image.getTag())) image.setImageBitmap(bitmap); });
      });
      card.setOnClickListener(v -> showPreview(outfit, template));
      return card;
    }
  }

  private Bitmap decode(JSONObject outfit, boolean template, int maximum) {
    try {
      BitmapFactory.Options options = new BitmapFactory.Options(); options.inJustDecodeBounds = true;
      boolean asset = template || "sample".equals(outfit.optString("source"));
      String path = outfit.getString("path");
      if (asset) { try (InputStream in = activity.getAssets().open(path)) { BitmapFactory.decodeStream(in, null, options); } }
      else BitmapFactory.decodeFile(store.media(path).getPath(), options);
      options.inSampleSize = 1;
      while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > maximum) options.inSampleSize *= 2;
      options.inJustDecodeBounds = false;
      if (asset) { try (InputStream in = activity.getAssets().open(path)) { return BitmapFactory.decodeStream(in, null, options); } }
      return BitmapFactory.decodeFile(store.media(path).getPath(), options);
    } catch (Exception e) { return null; }
  }

  private void showPreview(JSONObject outfit, boolean template) {
    LinearLayout box = column(); box.setPadding(dp(16), dp(8), dp(16), 0);
    ImageView image = new ImageView(activity); image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    image.setBackground(background(0xfffffaf0, 16, 0));
    image.setContentDescription(outfit.optString("name") + "完整穿衣预览");
    box.addView(image, new LinearLayout.LayoutParams(-1, dp(280)));
    preview = new AlertDialog.Builder(activity).setTitle(outfit.optString("name"))
        .setView(box).setNegativeButton("再看看", null).setPositiveButton("就穿这件新衣", null).create();
    AlertDialog currentPreview = preview;
    preview.setOnShowListener(d -> {
      Button confirm = currentPreview.getButton(AlertDialog.BUTTON_POSITIVE); confirm.setEnabled(false);
      images.execute(() -> {
        Bitmap bitmap = decode(outfit, template, 1200);
        main.post(() -> {
          if (closed || !currentPreview.isShowing()) return;
          image.setImageBitmap(bitmap); confirm.setEnabled(bitmap != null);
          if (bitmap == null) Toast.makeText(activity, "这张新衣图片无法读取，请重新导入", Toast.LENGTH_LONG).show();
        });
      });
      confirm.setOnClickListener(v -> {
        if (selection.wear(outfit, template)) { currentPreview.dismiss(); dialog.dismiss(); }
      });
    });
    preview.show();
  }

  private int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
  private LinearLayout column() { LinearLayout view = new LinearLayout(activity); view.setOrientation(LinearLayout.VERTICAL); return view; }
  private TextView text(String value, int size, int color) { TextView view = new TextView(activity); view.setText(value); view.setTextSize(size); view.setTextColor(color); return view; }
  private GradientDrawable background(int color, int radius, int border) {
    GradientDrawable drawable = new GradientDrawable(); drawable.setColor(color); drawable.setCornerRadius(dp(radius));
    if (border != 0) drawable.setStroke(dp(1), border); return drawable;
  }
  private Button button(String value, boolean primary) {
    Button view = new Button(activity); view.setText(value); view.setTextSize(13); view.setAllCaps(false);
    view.setPadding(dp(6), 0, dp(6), 0); view.setMinWidth(0); view.setMinimumWidth(0);
    view.setTextColor(primary ? Color.WHITE : RED); view.setBackground(background(primary ? RED : 0xffefe5d4, 12, 0)); return view;
  }
}
