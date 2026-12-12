package com.happyyangyear;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.components.containers.Category;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.core.Delegate;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** CPU inference with a bundled offline model; no Play Services or cloud calls. */
final class FaceTracker implements AutoCloseable {
  interface Listener {
    void result(
        int faces,
        float jaw,
        float smile,
        float leftBlink,
        float rightBlink,
        long ms,
        FacePortraitRenderer.FaceLayer portrait,
        String error);
  }

  private final ExecutorService executor = Executors.newSingleThreadExecutor();
  private final AtomicBoolean busy = new AtomicBoolean();
  private volatile boolean closed;
  private FaceLandmarker landmarker;
  private String initError;

  FaceTracker(Context context) {
    executor.execute(
        () -> {
          FaceStyles.ramDecoration();
          try {
            landmarker =
                FaceLandmarker.createFromOptions(
                    context,
                    FaceLandmarker.FaceLandmarkerOptions.builder()
                        .setBaseOptions(
                            BaseOptions.builder()
                                .setModelAssetPath("face_landmarker.task")
                                .setDelegate(Delegate.CPU)
                                .build())
                        // Re-detect every submitted frame. Cached VIDEO tracking retained one face
                        // across our single-to-pair fixture transition; this gate needs fresh detection.
                        .setRunningMode(RunningMode.IMAGE)
                        .setNumFaces(2)
                        .setOutputFaceBlendshapes(true)
                        .build());
          } catch (Throwable e) {
            initError = "表情模型加载失败，仍可拍照；请检查设备兼容性";
          }
        });
  }

  boolean available() {
    return !closed && !busy.get();
  }

  void submit(Bitmap bitmap, Listener listener) {
    submit(bitmap, null, null, listener);
  }

  void submit(Bitmap bitmap, Bitmap artwork, org.json.JSONObject rig, Listener listener) {
    if (closed || !busy.compareAndSet(false, true)) {
      bitmap.recycle();
      return;
    }
    executor.execute(
        () -> {
          long start = SystemClock.uptimeMillis();
          try {
            if (landmarker == null) {
              listener.result(0, 0, 0, 0, 0, 0, null, initError);
              return;
            }
            try (MPImage image = new BitmapImageBuilder(bitmap).build()) {
              FaceLandmarkerResult result = landmarker.detect(image);
              int count = result.faceLandmarks().size();
              Map<String, Float> values = new HashMap<>();
              if (count == 1 && result.faceBlendshapes().isPresent()) {
                for (Category c : result.faceBlendshapes().get().get(0))
                  values.put(c.categoryName(), c.score());
              }
              FacePortraitRenderer.FaceLayer portrait = null;
              if (count == 1 && artwork != null && FacePortraitRenderer.validRig(rig)) {
                try {
                  portrait = FacePortraitRenderer.faceLayer(artwork, rig, bitmap,
                      result.faceLandmarks().get(0), 256);
                } catch (java.io.IOException unsuitable) {
                  // An extreme angle is an ordinary no-preview frame, not a model failure.
                }
              }
              listener.result(
                  count,
                  get(values, "jawOpen"),
                  (get(values, "mouthSmileLeft") + get(values, "mouthSmileRight")) / 2,
                  get(values, "eyeBlinkLeft"),
                  get(values, "eyeBlinkRight"),
                  SystemClock.uptimeMillis() - start,
                  portrait,
                  null);
            }
          } catch (Throwable e) {
            listener.result(0, 0, 0, 0, 0, 0, null, "表情识别暂不可用，可重开相机后再试");
          } finally {
            bitmap.recycle();
            busy.set(false);
          }
        });
  }

  private static float get(Map<String, Float> map, String key) {
    Float v = map.get(key);
    return v == null ? 0 : v;
  }

  @Override
  public void close() {
    closed = true;
    executor.execute(
        () -> {
          if (landmarker != null) landmarker.close();
        });
    executor.shutdown();
  }
}
