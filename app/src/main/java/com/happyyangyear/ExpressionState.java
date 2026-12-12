package com.happyyangyear;

/**
 * Platform-independent expression contract shared by live camera and explicit rehearsal controls.
 */
final class ExpressionState {
  float mouth, smile, leftBlink, rightBlink;

  void update(float jaw, float grin, float left, float right) {
    mouth += (clamp(jaw) - mouth) * .55f;
    smile += (clamp(grin) - smile) * .55f;
    leftBlink += (clamp(left) - leftBlink) * .7f;
    rightBlink += (clamp(right) - rightBlink) * .7f;
  }

  void reset() {
    mouth = smile = leftBlink = rightBlink = 0;
  }

  static float clamp(float value) {
    return Float.isFinite(value) ? Math.max(0, Math.min(1, value)) : 0;
  }
}
