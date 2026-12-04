#pragma once

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#include <mmsystem.h>

#include <cstdint>
#include <vector>

namespace nyv {

class SoundEngine {
public:
    SoundEngine() = default;
    ~SoundEngine();

    SoundEngine(const SoundEngine&) = delete;
    SoundEngine& operator=(const SoundEngine&) = delete;

    // Updates active sound state (stops bells when paused or volume == 0, updates volume).
    void update(bool paused, int volumePercent);

    // Triggers a one-shot festive sleigh bells jingle at the given volume (0..100).
    void playSleighBells(int volumePercent);

    // Polls one-shot playback handles and frees them when finished.
    void poll();

    // Stops all audio and releases Win32 waveOut handles.
    void shutdown();

private:
    void ensureBellsSynthesized();
    void stopBells();

    static DWORD toWaveOutVolume(int volumePercent);

    std::vector<int16_t> bellsPcm_;

    HWAVEOUT bellsOut_ = nullptr;
    WAVEHDR bellsHdr_ = {};
    bool bellsPrepared_ = false;
};

} // namespace nyv
