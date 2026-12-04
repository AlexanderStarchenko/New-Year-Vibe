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

    // Updates continuous fireplace loop state (plays only when fireplaceEnabled && !paused && volumePercent > 0).
    void update(bool fireplaceEnabled, bool paused, int volumePercent);

    // Triggers a one-shot festive sleigh bells jingle at the given volume (0..100).
    void playSleighBells(int volumePercent);

    // Polls one-shot playback handles and frees them when finished.
    void poll();

    // Stops all audio and releases Win32 waveOut handles.
    void shutdown();

private:
    void ensureFireplaceLoaded();
    void ensureBellsSynthesized();
    void stopFireplace();
    void stopBells();

    static DWORD toWaveOutVolume(int volumePercent);

    const uint8_t* fireplaceData_ = nullptr;
    DWORD fireplaceDataBytes_ = 0;
    std::vector<int16_t> bellsPcm_;

    HWAVEOUT fireplaceOut_ = nullptr;
    WAVEHDR fireplaceHdr_ = {};
    bool fireplacePrepared_ = false;
    bool fireplacePlaying_ = false;
    int lastFireplaceVol_ = -1;

    HWAVEOUT bellsOut_ = nullptr;
    WAVEHDR bellsHdr_ = {};
    bool bellsPrepared_ = false;
};

} // namespace nyv
