package com.happyyangyear;

import java.util.Random;

/** Foreground-only choreography. One action at a time; snow, pose and particles share a clock. */
final class WinterBehavior {
  enum Action { IDLE, SHIVER, SNEEZE, SHAKE }
  private final Random random;
  private long lastFrame = -1;
  private double seconds, actionStarted, nextShiver, nextSneeze, restUntil;
  private float snowAtShake, shakeThreshold;
  private double shedAt = -100;
  private float shedAmount;
  Action action = Action.IDLE;
  float snow, breath, shiver, anticipation, sneeze, recovery, shake, blink;
  float burstAge = -1;
  float sneezeMistAge = -1;

  WinterBehavior() { this(new Random()); }
  WinterBehavior(long seed) { this(new Random(seed)); }
  private WinterBehavior(Random random) {
    this.random = random;
    nextShiver = between(3, 5);
    nextSneeze = between(12, 18);
    shakeThreshold = between(.78f, .94f);
  }

  void pause() { lastFrame = -1; }

  void update(long uptime, boolean active) {
    breath = shiver = anticipation = sneeze = recovery = shake = blink = 0;
    burstAge = -1;
    sneezeMistAge = -1;
    if (!active) { pause(); return; }
    double dt = lastFrame < 0 ? 0 : Math.max(0, (uptime - lastFrame) / 1000d);
    lastFrame = uptime;
    // A blocked UI frame must not fast-forward through a whole animal action.
    dt = Math.min(dt, .1);
    seconds += dt;
    if (action != Action.SHAKE) snow = Math.min(1, snow + (float) dt / 36f);
    if (action != Action.IDLE && seconds - actionStarted >= duration(action)) {
      if (action == Action.SHIVER) nextShiver = seconds + between(7, 13);
      if (action == Action.SNEEZE) nextSneeze = seconds + between(22, 38);
      if (action == Action.SHAKE) {
        nextShiver = seconds + between(6, 11);
        shakeThreshold = between(.78f, .94f);
      }
      action = Action.IDLE;
      restUntil = seconds + between(5, 8);
    }
    if (action == Action.IDLE && seconds >= restUntil) {
      if (snow >= shakeThreshold) start(Action.SHAKE);
      else if (seconds >= nextSneeze) start(Action.SNEEZE);
      else if (seconds >= nextShiver) start(Action.SHIVER);
    }
    float age = (float) (seconds - actionStarted);
    breath = (float) Math.sin(seconds * Math.PI * 2 / 4.8);
    // Short irregularly spaced blinks, never a repeating stare/squeeze cycle.
    double blinkTime = seconds % 6.7;
    blink = pulse((float) ((blinkTime - 4.9) / .22));
    if (action == Action.SHIVER) {
      shiver = (float) Math.sin(age * 2 * Math.PI * 8) * pulse(age / duration(action));
    } else if (action == Action.SNEEZE) {
      anticipation = smooth(age / .72f) * (1 - smooth((age - .72f) / .2f));
      sneeze = pulse((age - .76f) / .3f);
      recovery = pulse((age - 1.06f) / .62f);
      if (age >= .88f && age < 1.73f) sneezeMistAge = age - .88f;
      blink = Math.max(blink, Math.max(anticipation * .65f, sneeze));
    } else if (action == Action.SHAKE) {
      float release = smooth((age - .22f) / .65f);
      snow = snowAtShake * (1 - release) + .035f * release;
      shake = (float) Math.sin(age * 2 * Math.PI * 6.5) * pulse(age / duration(action));
      blink = Math.max(blink, pulse(age / duration(action)) * .85f);
      if (age >= .26f && shedAt < actionStarted) {
        shedAt = seconds;
        shedAmount = snowAtShake;
      }
    }
    if (seconds - shedAt < 1.5) burstAge = (float) (seconds - shedAt);
  }

  private void start(Action next) {
    action = next;
    actionStarted = seconds;
    if (next == Action.SHAKE) snowAtShake = snow;
  }

  static float duration(Action action) {
    if (action == Action.SHIVER) return 1.65f;
    if (action == Action.SNEEZE) return 1.8f;
    if (action == Action.SHAKE) return 1.65f;
    return 0;
  }

  private float between(float a, float b) { return a + random.nextFloat() * (b - a); }
  static float smooth(float p) { p = Math.max(0, Math.min(1, p)); return p * p * (3 - 2 * p); }
  static float pulse(float p) { return p <= 0 || p >= 1 ? 0 : (float) Math.pow(Math.sin(p * Math.PI), 2); }
  float time() { return (float) seconds; }
  float shedAmount() { return shedAmount; }

  // Pin the hooves; propagate body motion to head and let the ears lag a little.
  float offsetX(float x, float y) {
    float mobile = 1 - smooth((y - .76f) / .17f);
    float head = 1 - smooth((y - .37f) / .18f);
    float ears = Math.max(0, Math.abs(x - .5f) - .23f) / .27f * head;
    return mobile * (shiver * (.0025f + .0016f * head)
        + shake * (.009f + .012f * head) + anticipation * .003f
        + sneeze * .008f + (x - .5f) * breath * .006f)
        + ears * (shake * -.013f + shiver * .003f);
  }

  float offsetY(float x, float y) {
    float mobile = 1 - smooth((y - .76f) / .17f);
    float head = 1 - smooth((y - .37f) / .18f);
    return mobile * (-breath * .0018f - anticipation * .012f * head
        + sneeze * (.009f + head * .02f) - recovery * .004f * head
        + shake * (x - .5f) * .035f * head);
  }
}
