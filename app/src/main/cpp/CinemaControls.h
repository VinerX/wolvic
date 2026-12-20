#pragma once

#include <algorithm>
#include <cmath>

namespace crow {

struct CinemaControls {
  struct Stick {
    bool grip = false;
    float x = 0, y = 0;
  };
  struct Action {
    float distance = 0;
    bool layout = false;
    bool reset = false;
  };

  float scale = 1, yaw = 0, pitch = 0, roll = 0;
  bool active = false;

  static float ClampScale(float value) {
    return std::clamp(value, 0.5f, 6.f);
  }

  static float Density(float base, float width, float pixelsPerMeter, float degrees) {
    if (base <= 0 || degrees <= 0 || width <= 0) return base;
    return width * pixelsPerMeter * 360.f / std::clamp(degrees, 1.f, 180.f);
  }

  static float Axis(float v) {
    constexpr float deadZone = 0.18f;
    const float magnitude = std::max(0.f, (std::abs(v) - deadZone) / (1 - deadZone));
    return std::copysign(magnitude * magnitude, v);
  }

  Action Update(Stick left, Stick right, double now) {
    Action action;
    const float dt = active ? std::clamp(float(now - previous), 0.f, 0.05f) : 0;
    previous = now;
    active = left.grip || right.grip;
    if (left.grip && right.grip) {
      if (hold < 1.f && (hold += dt) >= 1.f) {
        scale = 1;
        pitch = yaw = roll = 0;
        action.reset = action.layout = true;
      }
      return action;
    }
    hold = 0;
    if (!active) return action;

    constexpr float degreesPerSecond = 50;
    const float step = degreesPerSecond * dt;
    if (left.grip) {
      const float oldPitch = pitch, oldYaw = yaw, oldRoll = roll;
      yaw = std::clamp(yaw + Axis(left.x) * step, -75.f, 75.f);
      pitch = std::clamp(pitch - Axis(left.y) * step, -75.f, 75.f);
      roll = std::remainder(roll - Axis(right.x) * step, 360.f);
      action.layout = pitch != oldPitch || yaw != oldYaw || roll != oldRoll;
    } else if (std::abs(right.y) >= std::abs(right.x)) {
      action.distance = Axis(right.y) * 0.9f * dt;
    } else {
      const float oldScale = scale;
      scale = ClampScale(scale * std::exp2(Axis(right.x) * dt));
      action.layout = oldScale != scale;
    }
    return action;
  }

private:
  double previous = 0;
  float hold = 0;
};

} // namespace crow
