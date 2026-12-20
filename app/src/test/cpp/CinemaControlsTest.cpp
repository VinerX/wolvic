#include "../../main/cpp/CinemaControls.h"
#include <cassert>
#include <cstdio>

int main() {
  using crow::CinemaControls;
  assert(CinemaControls::Density(0, 4, 200, 90) == 0);
  assert(CinemaControls::Density(4680, 4, 200, 0) == 4680);
  for (float width : {2.f, 4.f, 6.f, 24.f}) {
    for (float angle : {5.f, 60.f, 90.f, 120.f, 180.f}) {
      float density = CinemaControls::Density(4680, width, 200, angle);
      assert(std::abs(360.f * width * 200.f / density - angle) < .001f);
    }
  }
  for (int fps : {60, 72, 90, 120}) {
    CinemaControls state;
    using Stick = CinemaControls::Stick;
    double now = 0;
    auto tick = [&](Stick l, Stick r) {
      now += 1.0 / fps;
      return state.Update(l, r, now);
    };
    assert(!tick({}, {false, 1, 1}).layout);
    assert(!tick({}, {true, .15f, -.15f}).distance);
    float travel = 0;
    for (int i = 0; i < fps; i++) travel += tick({}, {true, .2f, 1}).distance;
    assert(std::abs(travel - .9f) < .001f && state.scale == 1);
    for (int i = 0; i < fps; i++) assert(!tick({}, {true, 1, .2f}).distance);
    assert(std::abs(state.scale - 2) < .001f);
    for (int i = 0; i < fps * 2; i++) tick({}, {true, 1, 0});
    assert(state.scale == 6);
    for (int i = 0; i < fps * 5; i++) tick({}, {true, -1, 0});
    assert(state.scale == .5f);
    for (int i = 0; i < fps * 2; i++) tick({true, 1, -1}, {false, 1, 0});
    assert(state.yaw == 75 && state.pitch == 75 && std::abs(state.roll + 100) < .01f);
    for (int i = 0; i < fps / 2; i++) assert(!tick({true}, {true}).reset);
    tick({}, {});
    int resets = 0;
    for (int i = 0; i < fps * 3; i++) resets += tick({true}, {true}).reset;
    assert(resets == 1 && state.scale == 1 && !state.yaw && !state.pitch && !state.roll);
    std::printf("%d Hz OK\n", fps);
  }
}
