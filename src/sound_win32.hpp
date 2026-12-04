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

    // Stops all audio and releases Win32 waveOut handles.
    void shutdown();

private:
    void ensureFireplaceLoaded();
    void stopFireplace();

    static DWORD toWaveOutVolume(int volumePercent);

    std::vector<int16_t> fireplacePcm_;
    WAVEFORMATEX fireplaceFmt_ = {};

    HWAVEOUT fireplaceOut_ = nullptr;
    WAVEHDR fireplaceHdr_ = {};
    bool fireplacePrepared_ = false;
    bool fireplacePlaying_ = false;
    int lastFireplaceVol_ = -1;
};

} // namespace nyv
