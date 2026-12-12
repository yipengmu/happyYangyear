package com.happyyangyear;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.*;
import android.util.Size;
import android.view.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

/** Native Camera2 preview + full JPEG capture; callbacks retain the initiating participant. */
final class CameraController implements AutoCloseable {
  interface Callback {
    void complete(File file, String error);
  }

  interface Status {
    void update(String message);
  }

  private final Activity activity;
  private final TextureView texture;
  private final Status status;
  private final HandlerThread thread = new HandlerThread("sheep-camera");
  private final Handler handler;
  private CameraDevice device;
  private CameraCaptureSession session;
  private ImageReader jpeg;
  private Size previewSize;
  private int sensorOrientation;
  private volatile boolean front, closed;
  private boolean opening, switching, closing;
  private int generation;
  private Surface previewSurface;
  private File captureFile;
  private Callback pending;
  private volatile boolean ready;

  CameraController(Activity activity, TextureView texture, boolean preferFront, Status status) {
    this.activity = activity;
    this.texture = texture;
    this.front = preferFront;
    this.status = status;
    thread.start();
    handler = new Handler(thread.getLooper());
    texture.setSurfaceTextureListener(
        new TextureView.SurfaceTextureListener() {
          public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
            open();
          }

          public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {
            transform();
          }

          public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
            close();
            return true;
          }

          public void onSurfaceTextureUpdated(SurfaceTexture t) {}
        });
    if (texture.isAvailable()) open();
  }

  boolean ready() {
    return ready && !closed;
  }

  boolean frontFacing() { return front; }

  /** Keep the TextureView and worker alive; serialize reopen after the old device closes. */
  void switchFacing(boolean preferFront) {
    ready = false;
    handler.post(() -> {
      if (closed) return;
      front = preferFront;
      generation++;
      switching = true;
      releaseSession();
      if (device != null) {
        CameraDevice previous = device;
        device = null;
        closing = true;
        previous.close();
      } else if (!opening && !closing) {
        switching = false;
        open();
      }
    });
  }

  private void say(String message) {
    activity.runOnUiThread(
        () -> {
          if (!closed) status.update(message);
        });
  }

  private void open() {
    if (closed
        || device != null || opening
        || activity.checkSelfPermission(Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED) return;
    try {
      CameraManager manager = (CameraManager) activity.getSystemService(Context.CAMERA_SERVICE);
      String chosen = null;
      for (String id : manager.getCameraIdList()) {
        CameraCharacteristics c = manager.getCameraCharacteristics(id);
        Integer facing = c.get(CameraCharacteristics.LENS_FACING);
        if (chosen == null) chosen = id;
        if (facing != null
            && facing
                == (front
                    ? CameraCharacteristics.LENS_FACING_FRONT
                    : CameraCharacteristics.LENS_FACING_BACK)) {
          chosen = id;
          break;
        }
      }
      if (chosen == null) {
        say("未找到相机，请检查设备");
        return;
      }
      CameraCharacteristics characteristics = manager.getCameraCharacteristics(chosen);
      front =
          Objects.equals(
              characteristics.get(CameraCharacteristics.LENS_FACING),
              CameraCharacteristics.LENS_FACING_FRONT);
      Integer rotation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION);
      sensorOrientation = rotation == null ? 90 : rotation;
      StreamConfigurationMap map =
          characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
      if (map == null) throw new IOException("相机不支持预览");
      Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
      previewSize =
          Arrays.stream(sizes)
              .filter(s -> s.getWidth() <= 1280 && s.getHeight() <= 960)
              .min(
                  Comparator.comparingLong(
                      s -> Math.abs((long) s.getWidth() * s.getHeight() - 640L * 480)))
              .orElse(sizes[0]);
      Size[] photoSizes = map.getOutputSizes(ImageFormat.JPEG);
      Size photo =
          Arrays.stream(photoSizes)
              .filter(s -> (long) s.getWidth() * s.getHeight() <= 8_000_000)
              .max(Comparator.comparingLong(s -> (long) s.getWidth() * s.getHeight()))
              .orElse(photoSizes[photoSizes.length - 1]);
      jpeg = ImageReader.newInstance(photo.getWidth(), photo.getHeight(), ImageFormat.JPEG, 2);
      jpeg.setOnImageAvailableListener(
          reader -> {
            try (Image image = reader.acquireNextImage()) {
              if (image == null || pending == null) return;
              ByteBuffer buffer = image.getPlanes()[0].getBuffer();
              byte[] bytes = new byte[buffer.remaining()];
              buffer.get(bytes);
              File saved = captureFile;
              try (FileOutputStream out = new FileOutputStream(saved)) {
                out.write(bytes);
                out.getFD().sync();
              }
              finish(saved, null);
            } catch (Exception e) {
              finish(null, "照片保存失败，请重拍");
            }
          },
          handler);
      final int requestGeneration = generation;
      opening = true;
      manager.openCamera(
          chosen,
          new CameraDevice.StateCallback() {
            public void onOpened(CameraDevice camera) {
              opening = false;
              if (closed || requestGeneration != generation) {
                closing = true;
                camera.close();
                return;
              }
              device = camera;
              createSession();
            }

            public void onClosed(CameraDevice camera) {
              closing = false;
              if (!closed && switching) {
                switching = false;
                open();
              }
            }

            public void onDisconnected(CameraDevice camera) {
              opening = false;
              camera.close();
              device = null;
              ready = false;
              say("相机已断开，请重新打开互动页");
              finish(null, "相机已断开，请重拍");
            }

            public void onError(CameraDevice camera, int error) {
              opening = false;
              camera.close();
              device = null;
              ready = false;
              say("相机不可用，请检查权限或其他相机应用");
              finish(null, "相机暂不可用");
            }
          },
          handler);
    } catch (Exception e) {
      opening = false;
      say("相机打开失败，请重新开启相机");
    }
  }

  private void createSession() {
    try {
      SurfaceTexture surfaceTexture = texture.getSurfaceTexture();
      if (surfaceTexture == null || closed) return;
      surfaceTexture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
      Surface surface = new Surface(surfaceTexture);
      previewSurface = surface;
      final int sessionGeneration = generation;
      CaptureRequest.Builder request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
      request.addTarget(surface);
      request.set(
          CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
      device.createCaptureSession(
          Arrays.asList(surface, jpeg.getSurface()),
          new CameraCaptureSession.StateCallback() {
            public void onConfigured(CameraCaptureSession s) {
              if (closed || device == null || sessionGeneration != generation) {
                s.close();
                return;
              }
              session = s;
              try {
                session.setRepeatingRequest(request.build(), null, handler);
                ready = true;
                activity.runOnUiThread(() -> {
                  if (closed) return;
                  transform();
                  texture.setContentDescription(front ? "前置相机取景" : "后置相机取景");
                });
                say(front ? "前置相机已开启，等待笑脸" : "后置相机已开启，等待笑脸");
              } catch (Exception e) {
                say("预览启动失败，请重新打开互动页");
              }
            }

            public void onConfigureFailed(CameraCaptureSession s) {
              if (closed || sessionGeneration != generation) return;
              say("相机配置失败，可尝试切换摄像头");
            }
          },
          handler);
    } catch (Exception e) {
      say("相机预览暂不可用");
    }
  }

  private void transform() {
    if (previewSize == null) return;
    int width = texture.getWidth(), height = texture.getHeight();
    if (width == 0 || height == 0) return;
    int display = activity.getWindowManager().getDefaultDisplay().getRotation() * 90;
    int relative =
        front ? (sensorOrientation + display) % 360 : (sensorOrientation - display + 360) % 360;
    texture.setTransform(previewTransform(width, height, previewSize.getWidth(),
        previewSize.getHeight(), relative, display));
  }

  static Matrix previewTransform(int width, int height, int bufferWidth, int bufferHeight,
      int relative, int display) {
    // TextureView already applies sensor orientation and front-camera mirroring. Rotating by
    // the sensor angle again turns portrait faces sideways. Only undo display rotation here.
    float uprightW = (relative % 180 == 0) ? bufferWidth : bufferHeight;
    float uprightH = (relative % 180 == 0) ? bufferHeight : bufferWidth;
    float scale = Math.max(width / uprightW, height / uprightH);
    Matrix matrix = new Matrix();
    // Compensate the stretch to the view bounds, preserving an upright center crop.
    boolean swap = display % 180 != 0;
    matrix.setScale((swap ? uprightH : uprightW) * scale / width,
        (swap ? uprightW : uprightH) * scale / height,
        width / 2f, height / 2f);
    matrix.postRotate(-display, width / 2f, height / 2f);
    return matrix;
  }

  void capture(File file, Callback callback) {
    handler.post(
        () -> {
          if (!ready() || pending != null) {
            activity.runOnUiThread(() -> callback.complete(null, "相机尚未就绪，请稍后再拍"));
            return;
          }
          captureFile = file;
          pending = callback;
          try {
            CaptureRequest.Builder request =
                device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            request.addTarget(jpeg.getSurface());
            request.set(
                CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            int display = activity.getWindowManager().getDefaultDisplay().getRotation() * 90;
            request.set(
                CaptureRequest.JPEG_ORIENTATION,
                (sensorOrientation + (front ? display : -display) + 360) % 360);
            session.capture(
                request.build(),
                new CameraCaptureSession.CaptureCallback() {
                  @Override
                  public void onCaptureFailed(
                      CameraCaptureSession s, CaptureRequest r, CaptureFailure f) {
                    if (pending == callback) finish(null, "拍摄失败，请重拍");
                  }
                },
                handler);
            handler.postDelayed(
                () -> {
                  if (pending == callback) finish(null, "拍摄超时，请重拍");
                },
                5000);
          } catch (Exception e) {
            finish(null, "拍摄失败，请重拍");
          }
        });
  }

  private void finish(File file, String error) {
    Callback callback = pending;
    pending = null;
    if (error != null && captureFile != null) captureFile.delete();
    captureFile = null;
    if (callback != null) activity.runOnUiThread(() -> callback.complete(file, error));
  }

  @Override
  public void close() {
    if (closed) return;
    closed = true;
    ready = false;
    handler.post(
        () -> {
          finish(null, "拍摄中断，请重拍");
          releaseSession();
          if (device != null) device.close();
          session = null;
          device = null;
          jpeg = null;
          thread.quitSafely();
        });
  }

  private void releaseSession() {
    if (session != null) session.close();
    if (jpeg != null) jpeg.close();
    if (previewSurface != null) previewSurface.release();
    session = null; jpeg = null; previewSurface = null;
  }
}
