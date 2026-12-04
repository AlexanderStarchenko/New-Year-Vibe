#include "sound_win32.hpp"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace nyv {

namespace {

constexpr DWORD kSampleRate = 22050;
constexpr WORD kChannels = 1;
constexpr WORD kBitsPerSample = 16;
constexpr double kTwoPi = 6.28318530717958647692;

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

// Deterministic fast PRNG for reproducible cozy procedural audio
struct FastRng {
    uint32_t state = 0x12345678u;

    uint32_t nextU32() {
        uint32_t x = state;
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        state = x;
        return x;
    }

    float nextFloat01() {
        return static_cast<float>(nextU32() & 0x00FFFFFFu) / static_cast<float>(0x01000000u);
    }

    float nextSigned() {
        return nextFloat01() * 2.0f - 1.0f;
    }
};

int16_t floatToPcm16(float v) {
    float clamped = std::clamp(v, -1.0f, 1.0f);
    return static_cast<int16_t>(clamped * 32767.0f);
}

} // namespace

SoundEngine::~SoundEngine() {
    shutdown();
}

DWORD SoundEngine::toWaveOutVolume(int volumePercent) {
    int clamped = std::clamp(volumePercent, 0, 100);
    if (clamped == 0) return 0u;
    double curved = std::pow(static_cast<double>(clamped) / 100.0, 0.75);
    DWORD v16 = static_cast<DWORD>(std::clamp(curved, 0.0, 1.0) * 65535.0);
    return (v16 & 0xFFFFu) | ((v16 & 0xFFFFu) << 16);
}

void SoundEngine::ensureBellsSynthesized() {
    if (!bellsPcm_.empty()) return;

    // 1.45 seconds cheerful sleigh bell jingle
    const size_t totalSamples = static_cast<size_t>(kSampleRate * 1.45);
    std::vector<float> buf(totalSamples, 0.0f);

    struct BellHit {
        float timeSec;
        float baseFreq;
        float gain;
        float durationSec;
    };

    const BellHit hits[] = {
        {0.00f, 2637.0f, 0.24f, 0.22f}, // E7
        {0.03f, 3136.0f, 0.20f, 0.20f}, // G7
        {0.18f, 2793.8f, 0.23f, 0.22f}, // F7
        {0.21f, 3322.4f, 0.19f, 0.20f}, // G#7
        {0.37f, 2637.0f, 0.26f, 0.28f}, // E7
        {0.40f, 3520.0f, 0.22f, 0.28f}, // A7
        {0.66f, 2960.0f, 0.22f, 0.22f}, // F#7
        {0.69f, 3520.0f, 0.18f, 0.22f}, // A7
        {0.85f, 2637.0f, 0.25f, 0.35f}, // E7
        {0.88f, 3136.0f, 0.22f, 0.36f}, // G7
        {0.91f, 3951.1f, 0.18f, 0.38f}, // B7
    };

    // Metallic jingle bell partial ratios
    const float partialRatio[] = {1.0f, 1.47f, 2.09f, 2.56f, 3.12f};
    const float partialAmp[]   = {1.0f, 0.55f, 0.38f, 0.22f, 0.14f};
    const float partialDecay[] = {1.0f, 1.35f, 1.75f, 2.20f, 2.80f};

    FastRng rng{0xA5A55A5Au};

    for (const auto& hit : hits) {
        size_t startIdx = static_cast<size_t>(hit.timeSec * static_cast<float>(kSampleRate));
        size_t durSamples = static_cast<size_t>(hit.durationSec * 2.2f * static_cast<float>(kSampleRate));

        for (size_t j = 0; j < durSamples && (startIdx + j) < totalSamples; ++j) {
            float t = static_cast<float>(j) / static_cast<float>(kSampleRate);
            float attack = std::min(1.0f, t / 0.0025f);
            float sum = 0.0f;

            for (int p = 0; p < 5; ++p) {
                float f = hit.baseFreq * partialRatio[p];
                if (f >= static_cast<float>(kSampleRate) * 0.45f) continue;
                float env = std::exp(-t / (hit.durationSec / partialDecay[p]));
                sum += std::sin(static_cast<float>(kTwoPi) * f * t) * partialAmp[p] * env;
            }

            // Tiny metallic shimmer noise in the first 15ms
            float shimmerEnv = std::exp(-t / 0.012f);
            float shimmer = rng.nextSigned() * 0.12f * shimmerEnv;

            buf[startIdx + j] += (sum * 0.42f + shimmer) * hit.gain * attack;
        }
    }

    // Soft fade-out on the last 30ms
    const size_t tailFade = 660;
    for (size_t i = 0; i < tailFade && i < totalSamples; ++i) {
        float k = static_cast<float>(i) / static_cast<float>(tailFade);
        buf[totalSamples - 1 - i] *= k;
    }

    bellsPcm_.resize(totalSamples);
    for (size_t i = 0; i < totalSamples; ++i) {
        bellsPcm_[i] = floatToPcm16(buf[i]);
    }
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

void SoundEngine::stopBells() {
    if (bellsOut_) {
        waveOutReset(bellsOut_);
        if (bellsPrepared_) {
            waveOutUnprepareHeader(bellsOut_, &bellsHdr_, sizeof(WAVEHDR));
            bellsPrepared_ = false;
        }
        waveOutClose(bellsOut_);
        bellsOut_ = nullptr;
    }
    std::memset(&bellsHdr_, 0, sizeof(bellsHdr_));
}

void SoundEngine::update(bool fireplaceEnabled, bool paused, int volumePercent) {
    int clampedVol = std::clamp(volumePercent, 0, 100);
    if (paused || clampedVol == 0) {
        stopBells();
    } else if (bellsOut_) {
        waveOutSetVolume(bellsOut_, toWaveOutVolume(clampedVol));
    }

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

void SoundEngine::playSleighBells(int volumePercent) {
    int clampedVol = std::clamp(volumePercent, 0, 100);
    if (clampedVol <= 0) return;

    stopBells();
    ensureBellsSynthesized();
    if (bellsPcm_.empty()) return;

    WAVEFORMATEX wfx = makePcmFormat();
    if (waveOutOpen(&bellsOut_, WAVE_MAPPER, &wfx, 0, 0, CALLBACK_NULL) != MMSYSERR_NOERROR) {
        bellsOut_ = nullptr;
        return;
    }

    std::memset(&bellsHdr_, 0, sizeof(bellsHdr_));
    bellsHdr_.lpData = reinterpret_cast<LPSTR>(bellsPcm_.data());
    bellsHdr_.dwBufferLength = static_cast<DWORD>(bellsPcm_.size() * sizeof(int16_t));

    if (waveOutPrepareHeader(bellsOut_, &bellsHdr_, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) {
        stopBells();
        return;
    }
    bellsPrepared_ = true;

    waveOutSetVolume(bellsOut_, toWaveOutVolume(clampedVol));

    if (waveOutWrite(bellsOut_, &bellsHdr_, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) {
        stopBells();
        return;
    }
}

void SoundEngine::poll() {
    if (bellsOut_ && bellsPrepared_ && (bellsHdr_.dwFlags & WHDR_DONE) != 0) {
        stopBells();
    }
}

void SoundEngine::shutdown() {
    stopFireplace();
    stopBells();
}

} // namespace nyv
