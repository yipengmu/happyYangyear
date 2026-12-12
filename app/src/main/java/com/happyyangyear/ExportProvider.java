package com.happyyangyear;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** Grants read-only access to explicit image and ZIP exports, never private activity media. */
public final class ExportProvider extends ContentProvider {
  @Override
  public boolean onCreate() {
    return true;
  }

  private File file(Uri uri) throws FileNotFoundException {
    String name = uri.getLastPathSegment();
    if (name == null || !name.matches("(?:yang-materials-[0-9]+\\.zip|yang-card-[0-9]+\\.jpg)"))
      throw new FileNotFoundException("无效的导出文件");
    File dir = new File(getContext().getCacheDir(), "exports");
    File f = new File(dir, name);
    try {
      if (!f.getCanonicalFile().getParentFile().equals(dir.getCanonicalFile()) || !f.isFile())
        throw new FileNotFoundException();
    } catch (IOException e) {
      throw new FileNotFoundException();
    }
    return f;
  }

  @Override
  public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
    if (!"r".equals(mode)) throw new FileNotFoundException("只允许读取");
    return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
  }

  @Override
  public String getType(Uri uri) {
    return uri.getLastPathSegment() != null && uri.getLastPathSegment().endsWith(".jpg")
        ? "image/jpeg" : "application/zip";
  }

  @Override
  public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
    try {
      File f = file(uri);
      String[] columns =
          projection == null
              ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}
              : projection;
      MatrixCursor cursor = new MatrixCursor(columns);
      Object[] row = new Object[columns.length];
      for (int i = 0; i < columns.length; i++)
        row[i] =
            OpenableColumns.DISPLAY_NAME.equals(columns[i])
                ? f.getName()
                : OpenableColumns.SIZE.equals(columns[i]) ? f.length() : null;
      cursor.addRow(row);
      return cursor;
    } catch (FileNotFoundException e) {
      return null;
    }
  }

  @Override
  public Uri insert(Uri uri, ContentValues v) {
    throw new UnsupportedOperationException();
  }

  @Override
  public int update(Uri uri, ContentValues v, String s, String[] a) {
    throw new UnsupportedOperationException();
  }

  @Override
  public int delete(Uri uri, String s, String[] a) {
    throw new UnsupportedOperationException();
  }
}
