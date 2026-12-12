package com.happyyangyear;

import android.content.Context;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;

/** Copies one image at a time, without retaining folder access or changing its source. */
final class ArtworkImporter {
  static final class Entry {
    final Uri uri;
    final String name;
    Entry(Uri uri, String name) { this.uri = uri; this.name = name; }
  }
  static final class Copied {
    final String path, name, hash;
    Copied(String path, String name, String hash) { this.path = path; this.name = name; this.hash = hash; }
  }
  static final class Batch {
    final ArrayList<Copied> images = new ArrayList<>();
    int failed;
    void discard(LocalStore store) {
      for (Copied image : images) try { store.media(image.path).delete(); } catch (IOException ignored) { }
    }
  }

  static Entry entry(Context context, Uri uri) {
    String name = "本地新衣";
    try (Cursor cursor = context.getContentResolver().query(uri,
        new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
    } catch (RuntimeException ignored) { }
    return new Entry(uri, name == null ? "本地新衣" : name);
  }

  static ArrayList<Entry> folder(Context context, Uri tree) throws IOException {
    ArrayList<Entry> entries = new ArrayList<>();
    Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
    String[] projection = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE};
    try (Cursor cursor = context.getContentResolver().query(children, projection, null, null, null)) {
      if (cursor == null) throw new IOException("无法读取文件夹，请重新选择");
      while (cursor.moveToNext()) {
        String name = cursor.getString(1), mime = cursor.getString(2);
        if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) continue;
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if ((mime != null && mime.startsWith("image/"))
            || lower.matches(".*\\.(png|jpe?g|webp|bmp)$"))
          entries.add(new Entry(DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)),
              name == null ? "本地新衣" : name));
      }
    }
    entries.sort(Comparator.comparing(e -> e.name));
    return entries;
  }

  static Batch copy(Context context, LocalStore store, List<Entry> entries) {
    Batch batch = new Batch();
    for (Entry entry : entries) {
      File output = null;
      Bitmap bitmap = null;
      try {
        bitmap = decode(context, entry.uri);
        if (bitmap == null) throw new IOException("无法解码图片");
        String path = "outfit-" + LocalStore.uid() + ".png";
        output = store.media(path);
        try (FileOutputStream out = new FileOutputStream(output)) {
          if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("图片保存失败");
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(output)) {
          byte[] buffer = new byte[8192]; int n;
          while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
        }
        StringBuilder hash = new StringBuilder();
        for (byte value : digest.digest()) hash.append(String.format(Locale.ROOT, "%02x", value & 255));
        batch.images.add(new Copied(path, entry.name, hash.toString()));
      } catch (Exception error) {
        if (output != null) output.delete();
        batch.failed++;
      } finally { if (bitmap != null) bitmap.recycle(); }
    }
    return batch;
  }

  static Bitmap decode(Context context, Uri uri) throws IOException {
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inJustDecodeBounds = true;
    try (InputStream in = context.getContentResolver().openInputStream(uri)) {
      BitmapFactory.decodeStream(in, null, options);
    }
    if (options.outWidth <= 0 || options.outHeight <= 0) return null;
    options.inSampleSize = 1;
    while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 2048)
      options.inSampleSize *= 2;
    options.inJustDecodeBounds = false;
    Bitmap bitmap;
    try (InputStream in = context.getContentResolver().openInputStream(uri)) {
      bitmap = BitmapFactory.decodeStream(in, null, options);
    }
    if (bitmap == null) return null;
    try (InputStream in = context.getContentResolver().openInputStream(uri)) {
      int orientation = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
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
}
