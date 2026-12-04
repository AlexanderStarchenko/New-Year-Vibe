#include "sound_win32.hpp"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace nyv {

namespace {

constexpr DWORD kSampleRate = 22050;
constexpr WORD kChannels = 1;
constexpr WORD kBitsPerSample = 16;

WAVEFORMATEX makePcmFormat() {
    WAVEFORMATEX wfx = {};
    wfx.wFormatTag = WAVE_FORMAT_PCM;
    wfx.nChannels = kChannels;
    wfx.nSamplesPerSec = kSampleRate;
    wfx.wBitsPerSample = kBitsPerSample;
    wfx.nBlockAlign = static_cast<WORD>((kChannels * kBitsPerSample) / 8);
    wfx.nAvgBytesPerSec = kSampleRate * wfx.nBlockAlign;
    wfx.cbSize = 0;
    return wfx;
}

} // namespace

SoundEngine::~SoundEngine() {
    shutdown();
}

DWORD SoundEngine::toWaveOutVolume(int volumePercent) {
    int clamped = std::clamp(volumePercent, 0, 100);
    if (clamped == 0) return 0u;
    double curved = std::pow(static_cast<double>(clamped) / 100.0, 0.65);
    DWORD v16 = static_cast<DWORD>(std::clamp(curved, 0.0, 1.0) * 65535.0);
    return (v16 & 0xFFFFu) | ((v16 & 0xFFFFu) << 16);
}

void SoundEngine::ensureFireplaceLoaded() {
    if (!fireplacePcm_.empty()) return;
    HMODULE hMod = GetModuleHandleW(nullptr);
    HRSRC res = FindResourceW(hMod, MAKEINTRESOURCEW(201), RT_RCDATA);
    if (!res) return;
    HGLOBAL mem = LoadResource(hMod, res);
    if (!mem) return;
    DWORD totalSize = SizeofResource(hMod, res);
    const uint8_t* bytes = static_cast<const uint8_t*>(LockResource(mem));
    if (!bytes || totalSize <= 44) return;

    fireplaceFmt_ = makePcmFormat();
    DWORD dataOffset = 0;
    DWORD dataSize = 0;
    DWORD pos = 12;
    while (pos + 8 <= totalSize) {
        DWORD chunkSize = static_cast<DWORD>(bytes[pos + 4])
                        | (static_cast<DWORD>(bytes[pos + 5]) << 8)
                        | (static_cast<DWORD>(bytes[pos + 6]) << 16)
                        | (static_cast<DWORD>(bytes[pos + 7]) << 24);
        DWORD avail = totalSize - (pos + 8);
        DWORD safeSize = std::min(chunkSize, avail);
        if (bytes[pos] == 'f' && bytes[pos + 1] == 'm'
                && bytes[pos + 2] == 't' && bytes[pos + 3] == ' ' && safeSize >= 16) {
            const uint8_t* fmt = bytes + pos + 8;
            WORD tag = static_cast<WORD>(fmt[0] | (fmt[1] << 8));
            WORD ch = static_cast<WORD>(fmt[2] | (fmt[3] << 8));
            DWORD sr = static_cast<DWORD>(fmt[4])
                     | (static_cast<DWORD>(fmt[5]) << 8)
                     | (static_cast<DWORD>(fmt[6]) << 16)
                     | (static_cast<DWORD>(fmt[7]) << 24);
            WORD bps = static_cast<WORD>(fmt[14] | (fmt[15] << 8));
            if (tag == WAVE_FORMAT_PCM && (ch == 1 || ch == 2)
                    && sr >= 8000u && sr <= 48000u && (bps == 8 || bps == 16)) {
                fireplaceFmt_ = {};
                fireplaceFmt_.wFormatTag = WAVE_FORMAT_PCM;
                fireplaceFmt_.nChannels = ch;
                fireplaceFmt_.nSamplesPerSec = sr;
                fireplaceFmt_.wBitsPerSample = bps;
                fireplaceFmt_.nBlockAlign = static_cast<WORD>((ch * bps) / 8);
                fireplaceFmt_.nAvgBytesPerSec = sr * fireplaceFmt_.nBlockAlign;
                fireplaceFmt_.cbSize = 0;
            }
        } else if (bytes[pos] == 'd' && bytes[pos + 1] == 'a'
                && bytes[pos + 2] == 't' && bytes[pos + 3] == 'a') {
            dataOffset = pos + 8;
            dataSize = safeSize;
        }
        DWORD padded = chunkSize + (chunkSize & 1u);
        if (padded > avail || 8u + padded <= 8u) break;
        pos += 8u + padded;
    }
    if (dataOffset == 0 || dataSize < 2) return;

    const size_t sampleCount = dataSize / sizeof(int16_t);
    fireplacePcm_.resize(sampleCount);
    std::memcpy(fireplacePcm_.data(), bytes + dataOffset, sampleCount * sizeof(int16_t));
}

void SoundEngine::stopFireplace() {
    if (fireplaceOut_) {
        waveOutReset(fireplaceOut_);
        if (fireplacePrepared_) {
            waveOutUnprepareHeader(fireplaceOut_, &fireplaceHdr_, sizeof(WAVEHDR));
            fireplacePrepared_ = false;
        }
        waveOutClose(fireplaceOut_);
        fireplaceOut_ = nullptr;
    }
    std::memset(&fireplaceHdr_, 0, sizeof(fireplaceHdr_));
    fireplacePlaying_ = false;
    lastFireplaceVol_ = -1;
}

void SoundEngine::update(bool fireplaceEnabled, bool paused, int volumePercent) {
    int clampedVol = std::clamp(volumePercent, 0, 100);

    bool shouldPlay = fireplaceEnabled && !paused && clampedVol > 0;
    if (!shouldPlay) {
        if (fireplacePlaying_ || fireplaceOut_) {
            stopFireplace();
        }
        return;
    }

    if (fireplacePlaying_ && fireplaceOut_) {
        if (clampedVol != lastFireplaceVol_) {
            waveOutSetVolume(fireplaceOut_, toWaveOutVolume(clampedVol));
            lastFireplaceVol_ = clampedVol;
        }
        return;
    }

    ensureFireplaceLoaded();
    if (fireplacePcm_.empty()) return;

    if (waveOutOpen(&fireplaceOut_, WAVE_MAPPER, &fireplaceFmt_, 0, 0, CALLBACK_NULL) != MMSYSERR_NOERROR) {
        fireplaceOut_ = nullptr;
        return;
    }

    std::memset(&fireplaceHdr_, 0, sizeof(fireplaceHdr_));
    fireplaceHdr_.lpData = reinterpret_cast<LPSTR>(fireplacePcm_.data());
    fireplaceHdr_.dwBufferLength = static_cast<DWORD>(fireplacePcm_.size() * sizeof(int16_t));
    fireplaceHdr_.dwFlags = WHDR_BEGINLOOP | WHDR_ENDLOOP;
    fireplaceHdr_.dwLoops = 0xFFFFFFFFu;

    if (waveOutPrepareHeader(fireplaceOut_, &fireplaceHdr_, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) {
        stopFireplace();
        return;
    }
    fireplacePrepared_ = true;

    waveOutSetVolume(fireplaceOut_, toWaveOutVolume(clampedVol));
    lastFireplaceVol_ = clampedVol;

    if (waveOutWrite(fireplaceOut_, &fireplaceHdr_, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) {
        stopFireplace();
        return;
    }
    fireplacePlaying_ = true;
}

void SoundEngine::shutdown() {
    stopFireplace();
}

} // namespace nyv
